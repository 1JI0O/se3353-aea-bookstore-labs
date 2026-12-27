$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"
$AssignmentRoot = Split-Path $PSScriptRoot -Parent
$EmbeddingModel = if ($env:EMBEDDING_MODEL) { $env:EMBEDDING_MODEL } else { 'bge-m3' }

Push-Location $AssignmentRoot
try {
    Write-Host '正在启动 Milvus Standalone、Attu 与 Ollama 容器...'
    & docker compose up -d --wait
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose 启动失败，请确认 Docker Desktop 正在运行。' }

    Write-Host "正在检查 Ollama Embedding 模型 ($EmbeddingModel)..."
    & python (Join-Path $PSScriptRoot 'pull-ollama-model.py') --model $EmbeddingModel
    if ($LASTEXITCODE -ne 0) { throw "准备 Ollama 模型 $EmbeddingModel 失败。" }

    Write-Host '正在检查 Attu 宿主机访问地址 http://127.0.0.1:8000 ...'
    $AttuReady = $false
    for ($Attempt = 0; $Attempt -lt 15; $Attempt++) {
        try {
            $AttuResponse = Invoke-WebRequest -Uri 'http://127.0.0.1:8000' -UseBasicParsing -TimeoutSec 3
            if ($AttuResponse.StatusCode -eq 200) {
                $AttuReady = $true
                break
            }
        } catch {
            # A running container may still be starting or lack its host port mapping.
        }
        if ($Attempt -lt 14) { Start-Sleep -Seconds 1 }
    }
    if (-not $AttuReady) {
        throw 'Attu 的 http://127.0.0.1:8000 无法访问。请运行 docker compose up -d --no-deps --force-recreate attu 修复端口映射，再重新运行本脚本。'
    }

    Write-Host 'Milvus 就绪：gRPC/REST 127.0.0.1:19530 | Healthz http://127.0.0.1:9091/healthz'
    Write-Host 'Attu 可视化界面就绪：http://127.0.0.1:8000 (Milvus 地址: milvus:19530)'
    Write-Host "Ollama Embedding API 就绪：http://127.0.0.1:11434/api/embed (模型: $EmbeddingModel)"
} finally { Pop-Location }
