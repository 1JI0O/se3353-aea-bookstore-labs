param([switch]$WithAi)
$ErrorActionPreference = 'Stop'

function Read-PrivateValue([string]$Prompt) {
    $SecureValue = Read-Host -Prompt $Prompt -AsSecureString
    return [System.Net.NetworkCredential]::new('', $SecureValue).Password
}

if (-not $env:DB_PASSWORD) {
    $env:DB_PASSWORD = Read-PrivateValue '本机教学数据库密码（输入不会回显）'
}
if (-not $env:JWT_SECRET) {
    $TaskSecretBytes = New-Object byte[] 32
    $TaskGenerator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $TaskGenerator.GetBytes($TaskSecretBytes) } finally { $TaskGenerator.Dispose() }
    $env:JWT_SECRET = [Convert]::ToBase64String($TaskSecretBytes)
}
if ($WithAi -and -not $env:DEEPSEEK_API_KEY -and -not $env:DEEPSEEK_API_KEY_FILE) {
    $env:DEEPSEEK_API_KEY = Read-PrivateValue '自己的 DeepSeek API Key（输入不会回显）'
}
Write-Host '当前终端的环境变量已准备好；未写入凭据文件。'
