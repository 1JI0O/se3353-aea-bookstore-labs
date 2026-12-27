. "$PSScriptRoot/common.ps1"
Push-Location (Join-Path $AssignmentRoot 'bookstore-backend')
try {
    & mvn test
    if ($LASTEXITCODE -ne 0) { throw '后端测试失败。' }
} finally { Pop-Location }
