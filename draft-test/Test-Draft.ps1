#requires -Version 7.4
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '..\scripts\Tools.ps1')
Assert-Tools @('javac', 'java', 'android', 'json')
$apiMode = $RepoRoot
$stage = New-StageDir 'draft-test'
$jdk = Join-Path $env:JAVA_HOME 'bin'
$android = $AndroidJar
$json = $JsonJar
try {
    $sources = @((Join-Path $apiMode 'src/Apk2Draft.java'), (Join-Path $apiMode 'src/local/apk2/apimode/Conversation.java'),
        (Join-Path $apiMode 'src/local/apk2/apimode/Pricing.java'), (Join-Path $apiMode 'src/local/apk2/apimode/DeepSeekClient.java'),
        (Join-Path $PSScriptRoot 'android/net/Uri.java'), (Join-Path $PSScriptRoot 'Apk2DraftTest.java'))
    & (Join-Path $jdk 'javac.exe') --release 8 -Xlint:-options -encoding UTF-8 -cp "$json;$android" -d $stage @sources
    if ($LASTEXITCODE -ne 0) { throw 'Draft test compilation failed' }
    & (Join-Path $jdk 'java.exe') -cp "$stage;$json;$android" Apk2DraftTest
    if ($LASTEXITCODE -ne 0) { throw 'Draft test failed' }
} finally {
    Remove-StageDir $stage
}
