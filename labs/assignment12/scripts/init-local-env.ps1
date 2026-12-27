$ErrorActionPreference = 'Stop'
$TaskLabRoot = Split-Path -Parent $PSScriptRoot
$TaskEnvPath = Join-Path $TaskLabRoot '.env'

function New-LocalRandomValue {
    $TaskBytes = New-Object byte[] 32
    $TaskRng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $TaskRng.GetBytes($TaskBytes) } finally { $TaskRng.Dispose() }
    return [Convert]::ToBase64String($TaskBytes)
}

$TaskEnvText = @(
    '# Generated locally. Keep this file private.'
    "MYSQL_ROOT_PASSWORD=$(New-LocalRandomValue)"
    'MYSQL_DATABASE=bookstore_assignment12'
    'MYSQL_USER=bookstore'
    "MYSQL_PASSWORD=$(New-LocalRandomValue)"
    'MYSQL_HOST_PORT=3312'
    'REDIS_HOST_PORT=6392'
    'REDIS_PASSWORD='
    'API_HOST_PORT=8092'
    'BOOK_CACHE_TTL_SECONDS=120'
    "JWT_SECRET=$(New-LocalRandomValue)"
) -join "`n"

# CreateNew prevents accidental overwriting, including concurrent invocations.
$TaskStream = [System.IO.File]::Open($TaskEnvPath, [System.IO.FileMode]::CreateNew, [System.IO.FileAccess]::Write)
try {
    $TaskBuffer = [System.Text.UTF8Encoding]::new($false).GetBytes($TaskEnvText + "`n")
    $TaskStream.Write($TaskBuffer, 0, $TaskBuffer.Length)
} finally { $TaskStream.Dispose() }
Write-Host '已生成本机 .env，数据库密码和 JWT 密钥未回显。现在可以运行 docker compose up -d --build。'
