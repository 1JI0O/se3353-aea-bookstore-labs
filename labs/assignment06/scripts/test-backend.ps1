. "$PSScriptRoot/common.ps1"
foreach ($Module in @('bookstore-backend', 'inventory-service')) {
    & mvn -f "$AssignmentRoot/$Module/pom.xml" test
    if ($LASTEXITCODE -ne 0) { throw "$Module 测试失败。" }
}
