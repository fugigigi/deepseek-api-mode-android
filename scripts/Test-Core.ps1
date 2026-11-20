#requires -Version 7.4
<#
.SYNOPSIS
Runs the tests that do not need the DeepSeek APK: the portable module classes, the draft helper,
the SQLite schema checks and the host-reference checker. Needs only the tools from Setup-Tools.ps1.
#>
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Tools.ps1')
Assert-Tools @('java', 'javac', 'android', 'json')

# Plain-JVM classes: no android.* or host references. Keep in sync with the list in Test-ApiMode.ps1.
$portableNames = @('Conversation.java', 'DeepSeekClient.java', 'HostSnapshot.java', 'Pricing.java', 'SendPlan.java', 'SendState.java')
$portable = @(Get-ChildItem -LiteralPath (Join-Path $RepoRoot 'src') -Recurse -Filter '*.java' |
    Where-Object { $_.Name -in $portableNames } | Select-Object -ExpandProperty FullName)
$testSources = @(Get-ChildItem -LiteralPath (Join-Path $RepoRoot 'test') -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName)

$stage = New-StageDir 'core-test'
try {
    & $Javac -encoding UTF-8 -cp $JsonJar -d $stage @($portable + $testSources)
    if ($LASTEXITCODE -ne 0) { throw 'Core test compilation failed' }
    foreach ($test in 'local.apk2.apimode.CoreTest', 'local.apk2.apimode.SendStateTest', 'local.apk2.apimode.PricingTest', 'HostSnapshotTest') {
        & $Java -cp "$stage;$JsonJar" $test
        if ($LASTEXITCODE -ne 0) { throw "$test failed" }
    }
} finally {
    Remove-StageDir $stage
}

& (Join-Path $RepoRoot 'draft-test\Test-Draft.ps1')
& $Python -B (Join-Path $RepoRoot 'test\test_local_store_deletion.py')
if ($LASTEXITCODE -ne 0) { throw 'LocalStore SQLite regression failed' }
& $Python -B (Join-Path $RepoRoot 'test\Test-HostRefs.py')
if ($LASTEXITCODE -ne 0) { throw 'Host reference checker tests failed' }
Write-Output 'PASS: core tests'
