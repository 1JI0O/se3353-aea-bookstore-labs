# Starts the single-node Kafka broker (KRaft mode) defined in ../docker-compose.yml and waits until it is healthy.
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"
$AssignmentRoot = Split-Path $PSScriptRoot -Parent
& docker compose -f (Join-Path $AssignmentRoot 'docker-compose.yml') up -d --wait
if ($LASTEXITCODE -ne 0) { throw 'Kafka 启动失败，请确认 Docker Desktop 已运行。' }
& docker exec bookstore-assignment5-kafka /opt/kafka/bin/kafka-broker-api-versions.sh --bootstrap-server localhost:9092 | Select-Object -First 1
Write-Host 'Kafka 已就绪：localhost:9092（topic order-events 由后端启动时创建）'
