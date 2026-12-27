. "$PSScriptRoot/common.ps1"
if (-not $env:DB_PASSWORD -and -not $env:INVENTORY_DB_PASSWORD) { throw '请设置 DB_PASSWORD。' }
Push-Location (Join-Path $AssignmentRoot 'inventory-service')
try {
    & mvn spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw '库存服务启动失败。' }
} finally { Pop-Location }
