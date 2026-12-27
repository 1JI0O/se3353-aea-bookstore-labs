# Shared UTF-8 setup; kept in each deliverable so it can run independently.
# Match Windows console decoding to Java, Node and Python output.
& chcp.com 65001 > $null
$Utf8Encoding = [System.Text.UTF8Encoding]::new($false)
[Console]::InputEncoding = $Utf8Encoding
[Console]::OutputEncoding = $Utf8Encoding
$OutputEncoding = $Utf8Encoding
$Utf8JavaOptions = '-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8'
if (-not $env:JAVA_TOOL_OPTIONS -or -not $env:JAVA_TOOL_OPTIONS.Contains($Utf8JavaOptions)) {
    $env:JAVA_TOOL_OPTIONS = "$env:JAVA_TOOL_OPTIONS $Utf8JavaOptions".Trim()
}
$env:LOGGING_CHARSET_CONSOLE = 'UTF-8'
$env:LOGGING_CHARSET_FILE = 'UTF-8'
$env:PYTHONUTF8 = '1'
$env:PYTHONIOENCODING = 'utf-8'
