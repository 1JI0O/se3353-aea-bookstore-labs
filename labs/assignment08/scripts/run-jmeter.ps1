param([string]$JMeterHome = $env:JMETER_HOME, [int]$BookId = 1, [int]$Port = 8098, [switch]$Gui)
# Default: non-GUI run (results.csv + responses.xml). -Gui: run the same plan in the JMeter GUI and
# save screenshots of its View Results Tree / Summary Report to docs/screenshots.
. "$PSScriptRoot/common.ps1"
if (-not $JMeterHome) { $JMeterHome = Join-Path $WorkspaceRoot '.work/apache-jmeter-5.6.3' }
$JMeterJar = Join-Path $JMeterHome 'bin/ApacheJMeter.jar'
if (-not (Test-Path -LiteralPath $JMeterJar)) { throw '先运行 python scripts/prepare-jmeter.py 或设置 JMETER_HOME。' }
$RunDirectory = Join-Path $AssignmentRoot ('docs/evidence/jmeter-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
New-Item -ItemType Directory -Path $RunDirectory | Out-Null
$LogDirectory = Join-Path $WorkspaceRoot '.work'
New-Item -ItemType Directory -Path $LogDirectory -Force | Out-Null

$Arguments = @('-jar', $JMeterJar, '-t', "$PSScriptRoot/jmeter/book-detail.jmx",
    "-JrawResult=$RunDirectory/responses.xml", "-JbookId=$BookId", "-Jport=$Port", '-Jlanguage=en')
if ($Gui) {
    $Arguments += @("-Jjsr223.init.file=$PSScriptRoot/jmeter/gui-screenshots.groovy",
        "-Ja7.screenshotDir=$AssignmentRoot/docs/screenshots", '-j', "$LogDirectory/jmeter-gui.log")
} else {
    $Arguments += @('-n', '-l', "$RunDirectory/results.csv", '-j', "$LogDirectory/jmeter.log")
}
& java @Arguments
if ($LASTEXITCODE -ne 0) { throw "JMeter 执行失败，请检查 $LogDirectory 下的 jmeter 日志。" }
& python "$PSScriptRoot/summarize-jmeter.py" $RunDirectory
if ($LASTEXITCODE -ne 0) { throw '压测结果没有满足 200/429/恢复验证要求。' }
Write-Output "JMeter evidence: $RunDirectory"
