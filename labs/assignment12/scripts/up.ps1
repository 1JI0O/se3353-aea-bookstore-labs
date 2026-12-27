# One-click build and start of MySQL + Redis + Bookstore Java Microservice
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $PSScriptRoot
Push-Location $Root
try {
    docker compose up -d --build --wait
    docker compose ps
} finally {
    Pop-Location
}
