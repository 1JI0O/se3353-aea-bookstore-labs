# Run backend unit & integration tests (Maven)
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$Backend = Join-Path (Split-Path -Parent $PSScriptRoot) "bookstore-backend"
Push-Location $Backend
try {
    mvn -B test
} finally {
    Pop-Location
}
