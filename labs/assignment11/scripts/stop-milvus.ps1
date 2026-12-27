$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"
$AssignmentRoot = Split-Path $PSScriptRoot -Parent

Push-Location $AssignmentRoot
try {
    & docker compose down
    if ($LASTEXITCODE -ne 0) { throw '停止 Milvus 容器失败。' }
    Write-Host '已停止 Milvus、Attu 与 Ollama 容器（数据卷保留）。'
} finally { Pop-Location }
