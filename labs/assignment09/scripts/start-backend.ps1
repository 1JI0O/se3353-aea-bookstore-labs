. "$PSScriptRoot/common.ps1"
if (-not $env:DB_PASSWORD) { throw '请通过 DB_PASSWORD 或交付目录外的 passwd 文件提供 MySQL 密码。' }
Push-Location (Join-Path $AssignmentRoot 'bookstore-backend')
try {
    & mvn spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw '后端启动失败，请检查日志。' }
} finally { Pop-Location }
