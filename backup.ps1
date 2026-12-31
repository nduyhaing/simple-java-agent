# Saves the database (accounts, agents, chats, documents) to a file. The app keeps running.
param([string] $Folder = "$PSScriptRoot\backups")
$ErrorActionPreference = 'Stop'
$Folder = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Folder)
Set-Location $PSScriptRoot

function Invoke-Compose {
    docker compose @args
    if ($LASTEXITCODE -ne 0) { throw "This did not work: docker compose $args" }
}

$inside = '/tmp/backup.dump'
$file = Join-Path $Folder "agent-$(Get-Date -Format 'yyyy-MM-dd-HHmmss').dump"
New-Item -ItemType Directory -Force $Folder | Out-Null

Invoke-Compose up --detach --wait db
try {
    # Written inside the container first, because PowerShell damages binary output.
    Invoke-Compose exec -T db pg_dump --username agent --format custom --file $inside agent
    Invoke-Compose cp "db:$inside" "$file.part"
    Move-Item "$file.part" $file
} finally {
    docker compose exec -T db rm -f $inside
    if (Test-Path "$file.part") { Remove-Item "$file.part" }
}

Write-Host "Saved $file ($([math]::Ceiling((Get-Item $file).Length / 1KB)) KB)"
Write-Host 'Keep a copy of it and of .env in another safe place. Without APP_SECRET from .env, stored API keys are lost.'
