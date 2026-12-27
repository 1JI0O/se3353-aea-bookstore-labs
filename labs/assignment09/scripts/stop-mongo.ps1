$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"
# Stops MongoDB but keeps the data volume. `docker compose down -v` would also delete all reviews.
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    & docker compose down
} finally { Pop-Location }
