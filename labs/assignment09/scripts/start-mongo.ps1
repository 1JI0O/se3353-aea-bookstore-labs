$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"
# Single-node MongoDB 8.0 on 127.0.0.1:27019 (container bookstore-assignment9-mongo); waits for the health check.
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    & docker compose up -d --wait
    if ($LASTEXITCODE -ne 0) { throw 'MongoDB 启动失败，请确认 Docker Desktop 已运行。' }
    & docker exec bookstore-assignment9-mongo mongosh --quiet --eval "print('MongoDB ' + db.version() + ' ready on 127.0.0.1:27019')"
} finally { Pop-Location }
