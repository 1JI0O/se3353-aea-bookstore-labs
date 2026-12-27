# Stop and remove Assignment 12 containers (pass -Volumes to also wipe persistent volumes)
param(
    [switch]$Volumes
)
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $PSScriptRoot
Push-Location $Root
try {
    if ($Volumes) {
        docker compose down -v
    } else {
        docker compose down
    }
} finally {
    Pop-Location
}
