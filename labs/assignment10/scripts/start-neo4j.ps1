$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"
$AssignmentRoot = Split-Path $PSScriptRoot -Parent
Push-Location $AssignmentRoot
try {
    & docker compose up -d --wait
    if ($LASTEXITCODE -ne 0) { throw 'Neo4j 启动失败，请检查 Docker Desktop 与容器日志。' }
    Write-Host 'Neo4j 已启动：Browser http://127.0.0.1:7474 ，Bolt bolt://127.0.0.1:7687'
} finally { Pop-Location }
