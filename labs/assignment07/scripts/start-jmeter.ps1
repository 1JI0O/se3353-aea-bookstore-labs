param(
    [string]$JMeterHome = $env:JMETER_HOME,
    [ValidateRange(1, 2147483647)][int]$BookId = 1,
    [ValidateRange(1, 65535)][int]$Port = 8088
)

# Open the configured test plan for manual use; leave the GUI open after each run.
. "$PSScriptRoot/common.ps1"
if (-not $JMeterHome) {
    $JMeterHome = Join-Path $WorkspaceRoot '.work/apache-jmeter-5.6.3'
    if (-not (Test-Path -LiteralPath (Join-Path $JMeterHome 'bin/ApacheJMeter.jar'))) {
        & python "$PSScriptRoot/prepare-jmeter.py"
        if ($LASTEXITCODE -ne 0) { throw 'JMeter 准备失败，请检查下载日志。' }
    }
}
$JMeterJar = Join-Path $JMeterHome 'bin/ApacheJMeter.jar'
if (-not (Test-Path -LiteralPath $JMeterJar -PathType Leaf)) {
    throw "未找到 $JMeterJar，请检查 JMETER_HOME 或 -JMeterHome。"
}
$LogDirectory = Join-Path $WorkspaceRoot '.work'
New-Item -ItemType Directory -Path $LogDirectory -Force | Out-Null

Write-Host "打开 JMeter：后端 http://127.0.0.1:$Port，图书 ID $BookId。请先启动作业7服务。"
Write-Host '已配置自动登录、20 线程并发、5 轮请求和限流恢复验证。'
Write-Host '点击绿色开始按钮运行；在 View Results Tree 中选中 429 请求查看响应，Summary Report 查看汇总。'
Write-Host '窗口将保持打开，由你手动关闭。'

$Arguments = @(
    '-jar', $JMeterJar, '-t', "$PSScriptRoot/jmeter/book-detail.jmx",
    "-JbookId=$BookId", "-Jport=$Port", '-Jlanguage=en',
    '-j', (Join-Path $LogDirectory 'jmeter-manual-gui.log')
)
& java @Arguments
if ($LASTEXITCODE -ne 0) {
    throw "JMeter 执行失败，请检查 $LogDirectory/jmeter-manual-gui.log。"
}
