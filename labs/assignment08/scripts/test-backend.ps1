param([switch]$WithRedis)
. "$PSScriptRoot/common.ps1"
if ($WithRedis) { $env:RUN_REDIS_TESTS = 'true' }
foreach ($Module in @('bookstore-backend', 'inventory-service')) {
    & mvn -f "$AssignmentRoot/$Module/pom.xml" test
    if ($LASTEXITCODE -ne 0) { throw "$Module 测试失败。" }
}
