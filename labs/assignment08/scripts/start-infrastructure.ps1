param([switch]$WithDockerSeata)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    if ($WithDockerSeata) { & docker compose up -d kafka redis seata }
    else { & docker compose up -d kafka redis }
    if ($LASTEXITCODE -ne 0) { throw '基础服务启动失败。' }
    & docker compose ps
    Write-Host '请等 Kafka healthy、Seata 显示 service listen port: 8093，再启动两个 Java 服务。'
} finally { Pop-Location }
