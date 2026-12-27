$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"
Push-Location (Join-Path (Split-Path $PSScriptRoot -Parent) 'bookstore-frontend')
try {
    & npm ci --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { throw '前端依赖安装失败。' }
    & npm run dev
} finally { Pop-Location }
