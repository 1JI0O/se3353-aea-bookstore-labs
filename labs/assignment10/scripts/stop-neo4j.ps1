$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"
$AssignmentRoot = Split-Path $PSScriptRoot -Parent
Push-Location $AssignmentRoot
try {
    & docker compose down
    if ($LASTEXITCODE -ne 0) { throw 'Neo4j 停止失败。' }
    Write-Host 'Neo4j 容器已停止（命名卷 neo4j-data 已保留）。'
} finally { Pop-Location }
