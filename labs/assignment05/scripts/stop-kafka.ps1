# Stops the broker but keeps its data volume; add -v to the docker command to also delete queued messages.
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"
& docker compose -f (Join-Path (Split-Path $PSScriptRoot -Parent) 'docker-compose.yml') down
