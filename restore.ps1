# Replaces the database with one that backup.ps1 saved. The current one is saved first.
param(
    [Parameter(Mandatory)] [string] $File,
    [switch] $Force, # Does not ask.
    [switch] $SkipBackup # For a database that is too damaged to be saved.
)
$ErrorActionPreference = 'Stop'
$File = (Resolve-Path -LiteralPath $File).ProviderPath
Set-Location $PSScriptRoot

function Invoke-Compose {
    docker compose @args
    if ($LASTEXITCODE -ne 0) { throw "This did not work: docker compose $args" }
}

if (-not $Force) {
    Write-Host "This replaces all accounts, chats and documents with those in $File."
    if ((Read-Host 'Type yes to go on') -ne 'yes') { Write-Host 'Nothing was changed.'; return }
}
if (-not $SkipBackup) { & "$PSScriptRoot\backup.ps1" }

$inside = '/tmp/restore.dump'
Invoke-Compose up --detach --wait db
try {
    # Into a new database, so that the current one stays as it is when the file turns out to be damaged.
    Invoke-Compose cp $File "db:$inside"
    Invoke-Compose exec -T db dropdb --username agent --if-exists --force agent_new
    Invoke-Compose exec -T db createdb --username agent --template template0 agent_new
    Invoke-Compose exec -T db pg_restore --username agent --dbname agent_new --exit-on-error $inside
    $null = docker compose exec -T db psql --username agent --dbname agent_new -At -c 'SELECT count(*) FROM account, flyway_schema_history'
    if ($LASTEXITCODE -ne 0) { throw 'This is not a backup of this app' }

    Invoke-Compose stop app
    Invoke-Compose exec -T db dropdb --username agent --if-exists --force agent_old
    Invoke-Compose exec -T db psql --username agent --dbname postgres --quiet -o /dev/null -v ON_ERROR_STOP=1 -c "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = 'agent'"
    Invoke-Compose exec -T db psql --username agent --dbname postgres --quiet -v ON_ERROR_STOP=1 --single-transaction -c 'ALTER DATABASE agent RENAME TO agent_old' -c 'ALTER DATABASE agent_new RENAME TO agent'
    docker compose exec -T db dropdb --username agent --force agent_old # The next restore tries again.
} catch {
    Write-Host 'The restore did not work. The database is as it was before.'
    throw
} finally {
    docker compose exec -T db rm -f $inside
    docker compose exec -T db dropdb --username agent --if-exists --force agent_new
    docker compose up --detach --wait
}
if ($LASTEXITCODE -ne 0) { throw 'The app did not start. See: docker compose logs app' }
Write-Host "Restored $File"
