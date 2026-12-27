param([string]$SeataHome = $env:SEATA_HOME)
. "$PSScriptRoot/common.ps1"
if (-not $SeataHome) { $SeataHome = Join-Path $WorkspaceRoot '.work/seata-server' }
if (-not (Test-Path (Join-Path $SeataHome 'target/seata-server.jar'))) {
    throw '请先运行 python scripts/prepare-seata.py，或设置 SEATA_HOME。'
}
$SeataHome = (Resolve-Path $SeataHome).Path
$env:SEATA_IP = '127.0.0.1'
Push-Location $SeataHome
try {
    & java '-Xms128m' '-Xmx512m' "-Dloader.path=$SeataHome/lib" `
        "-Dspring.config.location=$AssignmentRoot/config/seata-server.yml" `
        "-Dlogging.config=$SeataHome/conf/logback-spring.xml" `
        -jar "$SeataHome/target/seata-server.jar"
    if ($LASTEXITCODE -ne 0) { throw 'Seata 启动失败。' }
} finally { Pop-Location }
