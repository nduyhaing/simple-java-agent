# Creates .env on the first run, then builds and starts the app.
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

function New-Secret {
    $bytes = New-Object byte[] 24
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    -join ($bytes | ForEach-Object { $_.ToString('x2') })
}

if (-not (Test-Path .env)) {
    $settings = [IO.File]::ReadAllText("$PSScriptRoot\.env.example")
    $settings = $settings -replace '(?m)^POSTGRES_PASSWORD=$', "POSTGRES_PASSWORD=$(New-Secret)"
    $settings = $settings -replace '(?m)^APP_SECRET=$', "APP_SECRET=$(New-Secret)"
    [IO.File]::WriteAllText("$PSScriptRoot\.env", $settings)
    Write-Host 'Created .env with new secrets.'
}

docker compose up --build --detach --wait
if ($LASTEXITCODE -ne 0) { throw 'The app did not start. See: docker compose logs app' }

$port = (docker compose port app 8080).Split(':')[-1]
Write-Host "Open http://localhost:$port"
$services = docker compose config --services
if ($services -contains 'backup') {
    Write-Host 'The database is saved once a day. To see when: docker compose logs backup'
}
if ($services -contains 'grafana') {
    $grafana = (docker compose port grafana 3000).Split(':')[-1]
    Write-Host "See how the app is doing at http://localhost:$grafana"
}
if ($services -contains 'https') {
    Write-Host 'Other computers can use the app too, at the HTTPS_HOST set in .env.'
}
