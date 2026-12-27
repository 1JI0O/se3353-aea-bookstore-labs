$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/utf8.ps1"

$AssignmentRoot = Split-Path $PSScriptRoot -Parent
$WorkspaceRoot = Split-Path $AssignmentRoot -Parent

if (-not $env:JWT_SECRET) {
    # Store a random shared key OUTSIDE the source/submission directory.
    $SecretDirectory = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'BookstoreAssignment6'
    $SecretFile = Join-Path $SecretDirectory 'jwt-secret.txt'
    if (-not (Test-Path -LiteralPath $SecretFile)) {
        New-Item -ItemType Directory -Path $SecretDirectory -Force | Out-Null
        $SecretBytes = New-Object byte[] 32
        $Generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
        try { $Generator.GetBytes($SecretBytes) } finally { $Generator.Dispose() }
        [IO.File]::WriteAllText($SecretFile, [Convert]::ToBase64String($SecretBytes), [Text.UTF8Encoding]::new($false))
    }
    $env:JWT_SECRET = (Get-Content -LiteralPath $SecretFile -Raw -Encoding utf8).Trim()
}

if (-not $env:INTERNAL_TOKEN) {
    $TokenDirectory = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'BookstoreAssignment6'
    $TokenFile = Join-Path $TokenDirectory 'internal-token.txt'
    if (-not (Test-Path -LiteralPath $TokenFile)) {
        New-Item -ItemType Directory -Path $TokenDirectory -Force | Out-Null
        [IO.File]::WriteAllText($TokenFile, [Guid]::NewGuid().ToString('N'), [Text.UTF8Encoding]::new($false))
    }
    $env:INTERNAL_TOKEN = (Get-Content -LiteralPath $TokenFile -Raw -Encoding utf8).Trim()
}

# A new terminal may default to Java 25 even though JDK 21 is already installed.
# Prefer JAVA_HOME, then PATH and common install roots.
$JdkCandidates = @()
if ($env:JAVA_HOME) { $JdkCandidates += $env:JAVA_HOME }
$JavaCommand = Get-Command java.exe -ErrorAction SilentlyContinue
if ($JavaCommand) {
    $JdkCandidates += Split-Path (Split-Path $JavaCommand.Source -Parent) -Parent
}
$HomeworkRoot = Split-Path $WorkspaceRoot -Parent
$JdkSearchRoots = @(
    (Join-Path $env:ProgramFiles 'Microsoft'),
    (Join-Path $env:ProgramFiles 'Java'),
    (Join-Path $env:ProgramFiles 'Eclipse Adoptium'),
    (Join-Path $env:ProgramFiles 'Amazon Corretto'),
    (Join-Path $env:USERPROFILE '.jdks')
)
foreach ($JdkRoot in $JdkSearchRoots) {
    if (Test-Path -LiteralPath $JdkRoot -PathType Container) {
        $JdkCandidates += @(Get-ChildItem -LiteralPath $JdkRoot -Directory | ForEach-Object { $_.FullName })
    }
}
$SelectedJdk = $null
foreach ($JdkCandidate in ($JdkCandidates | Select-Object -Unique)) {
    $JavaExecutable = Join-Path $JdkCandidate 'bin/java.exe'
    if (-not (Test-Path -LiteralPath $JavaExecutable -PathType Leaf) -or
        -not (Test-Path -LiteralPath (Join-Path $JdkCandidate 'bin/javac.exe') -PathType Leaf)) { continue }
    # --version writes to stdout, including on Windows PowerShell 5.1.
    $JavaVersion = & { $ErrorActionPreference = 'Continue'; & $JavaExecutable --version 2>&1 | Out-String }
    if ($LASTEXITCODE -eq 0 -and $JavaVersion -match '(?m)^(?:openjdk|java) 21[.\s]') {
        $SelectedJdk = $JdkCandidate
        break
    }
}
if (-not $SelectedJdk) { throw '未找到可用的 JDK 21。请将 JAVA_HOME 指向已安装的 JDK 21 目录（包含 bin/java.exe 和 bin/javac.exe）。' }
$env:JAVA_HOME = $SelectedJdk
$env:Path = "$(Join-Path $SelectedJdk 'bin');$env:Path"
Write-Host "使用 JDK 21：$env:JAVA_HOME"
