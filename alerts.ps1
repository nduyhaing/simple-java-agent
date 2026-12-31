# Shows a Windows notification when the app does not answer, reports errors, or has no recent daily backup.
#   .\alerts.ps1 -On     checks every 5 minutes from now on, as a scheduled task of Windows
#   .\alerts.ps1 -Off    stops that
#   .\alerts.ps1         checks once
param([switch] $On, [switch] $Off)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$task = 'Simple Java Agent alerts'
$stateFile = "$PSScriptRoot\.alerts.json"
$now = [DateTimeOffset]::Now

function Send-Alert($title, $text) {
    Write-Host "${title}: $text"
    [void] [Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime]
    [void] [Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom, ContentType = WindowsRuntime]
    $toast = New-Object Windows.Data.Xml.Dom.XmlDocument
    $toast.LoadXml('<toast duration="long"><visual><binding template="ToastGeneric"><text/><text/></binding></visual></toast>')
    $lines = $toast.GetElementsByTagName('text')
    [void] $lines.Item(0).AppendChild($toast.CreateTextNode($title))
    [void] $lines.Item(1).AppendChild($toast.CreateTextNode($text))
    # Windows shows notifications only of programs it knows, such as PowerShell.
    $sender = '{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\WindowsPowerShell\v1.0\powershell.exe'
    [Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier($sender).Show(
        (New-Object Windows.UI.Notifications.ToastNotification $toast))
}

if ($Off) {
    Get-ScheduledTask -TaskName $task -ErrorAction SilentlyContinue | Unregister-ScheduledTask -Confirm:$false
    if (Test-Path $stateFile) { Remove-Item $stateFile }
    Write-Host 'Alerts are off.'
    return
}
if ($On) {
    # conhost keeps a window from flashing up at every check.
    $action = New-ScheduledTaskAction -Execute 'conhost.exe' -WorkingDirectory $PSScriptRoot -Argument (
        "--headless powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File `"$PSCommandPath`"")
    $trigger = New-ScheduledTaskTrigger -Once -At (Get-Date) -RepetitionInterval (New-TimeSpan -Minutes 5)
    $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable `
        -MultipleInstances IgnoreNew -ExecutionTimeLimit (New-TimeSpan -Minutes 4)
    Register-ScheduledTask -TaskName $task -Action $action -Trigger $trigger -Settings $settings -Force | Out-Null
    Send-Alert 'Alerts are on' 'You will see a message like this when something is wrong with Simple Java Agent.'
    return
}

$state = @{ checked = $null; toldErrors = $null; problems = @{} }
if (Test-Path $stateFile) {
    $stored = [IO.File]::ReadAllText($stateFile) | ConvertFrom-Json
    $state.checked = $stored.checked
    $state.toldErrors = $stored.toldErrors
    foreach ($problem in $stored.problems.PSObject.Properties) {
        $state.problems[$problem.Name] = @{ since = $problem.Value.since; told = $problem.Value.told }
    }
}
function Get-Age($time) { if ($time) { $now - [DateTimeOffset]::Parse($time) } else { [TimeSpan]::MaxValue } }

# After a break, for example when the computer slept, everything gets time to start again.
$sinceLast = Get-Age $state.checked
if ($sinceLast.TotalMinutes -gt 15) {
    foreach ($problem in $state.problems.Values) { $problem.since = $now.ToString('o') }
}

# Tells about a problem once it has lasted for a while, then once a day, and when it is over.
function Update-Problem($name, $isWrong, $minutes, $title, $text) {
    $problem = $state.problems[$name]
    if (-not $isWrong) {
        if ($problem.told) { Send-Alert "$title - solved" 'All is well again.' }
        $state.problems.Remove($name)
        return
    }
    if (-not $problem) { $problem = $state.problems[$name] = @{ since = $now.ToString('o'); told = $null } }
    if ((Get-Age $problem.since).TotalMinutes -ge $minutes -and (Get-Age $problem.told).TotalHours -ge 24) {
        Send-Alert $title $text
        $problem.told = $now.ToString('o')
    } else {
        Write-Host "$title (since $($problem.since))"
    }
}

$services = (docker compose config --format json | ConvertFrom-Json).services # Works without Docker running, too.
$port = if ($services) { $services.app.ports[0].published } else { 5090 }
try {
    # Needs the database as well.
    [void] (Invoke-WebRequest "http://localhost:$port/api/session" -UseBasicParsing -TimeoutSec 20)
    $answers = $true
} catch {
    $answers = $false
}
Update-Problem 'app' (-not $answers) 4 'The app does not answer' (
    'Is Rancher Desktop or Docker running? If it is, run start.ps1, or see: docker compose logs app')

if ($answers) {
    $from = if ($sinceLast.TotalHours -lt 24) { $state.checked } else { $now.AddMinutes(-5).ToString('o') }
    $errors = @(docker compose logs app --no-log-prefix --since $from | Where-Object { $_ -match '^\S+ ERROR \d+ --- ' })
    if ($errors -and (Get-Age $state.toldErrors).TotalHours -ge 1) {
        Send-Alert 'The app reports errors' 'Something failed since the last check. To see what: docker compose logs app'
        $state.toldErrors = $now.ToString('o')
    }
}

# Docker off is told above; the backup catches up when it runs again.
if ($services.backup -and $answers) {
    $folder = ($services.backup.volumes | Where-Object target -eq '/backups').source
    $newest = Get-ChildItem $folder -Filter 'auto-*.dump' -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime | Select-Object -Last 1
    $isOld = -not $newest -or $newest.LastWriteTime -lt $now.LocalDateTime.AddHours(-25)
    $last = if ($newest) { "The last one is from $($newest.LastWriteTime.ToString('g'))." } else { 'There is none.' }
    Update-Problem 'backup' $isOld 20 'The daily backup is missing' "$last To see why: docker compose logs backup"
} elseif (-not $services.backup) {
    $state.problems.Remove('backup')
}

if ($answers -and -not $errors -and -not $state.problems.Count) { Write-Host 'All is well.' }
$state.checked = $now.ToString('o')
[IO.File]::WriteAllText($stateFile, ($state | ConvertTo-Json -Depth 4))
