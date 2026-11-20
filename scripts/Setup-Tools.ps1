#requires -Version 7.4
<#
.SYNOPSIS
Downloads the pinned build toolchain into tools/ and verifies every file's SHA-256.

.DESCRIPTION
Windows x64 only. Already-present tools are skipped. Use -Force to download again.
The Android SDK packages come from Google's repository (dl.google.com); by downloading them you
accept the Android SDK License (https://developer.android.com/studio/terms).
#>
[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Tools.ps1')

$downloads = @(
    @{ Name = 'Temurin JDK 21.0.12.1'; Target = 'jdk'; Kind = 'zip'
       Url = 'https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.12.1%2B1/OpenJDK21U-jdk_x64_windows_hotspot_21.0.12.1_1.zip'
       Sha256 = 'f9d6e191ab098c0d416e7d588a24420a8621cd2f4720dab2459b8b7b2d2d8b4e' }
    @{ Name = 'apktool 3.0.3'; Target = 'apktool.jar'; Kind = 'file'
       Url = 'https://github.com/iBotPeaches/Apktool/releases/download/v3.0.3/apktool_3.0.3.jar'
       Sha256 = 'dbf930b076c6b9be08d57c449cacefc3bdd6b71ebd59b3066fc0e1f5b14f9423' }
    @{ Name = 'Android build-tools 36.0.0'; Target = 'build-tools'; Kind = 'zip'
       Url = 'https://dl.google.com/android/repository/build-tools_r36_windows.zip'
       Sha256 = 'aa1095cb14d83e483818a748a2c06faaeb8e601561b06a356a119a1b2ca280d3' }
    @{ Name = 'Android platform 36 (ext 19)'; Target = 'platform'; Kind = 'zip'
       Url = 'https://dl.google.com/android/repository/platform-36-ext19_r01.zip'
       Sha256 = '55bd3620999428ff13097c982c9f0d40de566d846f0bed153bf8d4e1491b90ff' }
    @{ Name = 'org.json 20250517'; Target = 'json-20250517.jar'; Kind = 'file'
       Url = 'https://repo1.maven.org/maven2/org/json/json/20250517/json-20250517.jar'
       Sha256 = '3ea61b2a06e31edf1c91134fe9106b0ebb16628be169f3db75bc7a2b06b45796' }
)

New-Item -ItemType Directory -Force -Path $ToolsDir | Out-Null
$cache = Join-Path $ToolsDir '.downloads'
New-Item -ItemType Directory -Force -Path $cache | Out-Null

foreach ($d in $downloads) {
    $target = Join-Path $ToolsDir $d.Target
    if ((Test-Path -LiteralPath $target) -and -not $Force) { Write-Host "ok    $($d.Name)"; continue }
    $file = Join-Path $cache ([IO.Path]::GetFileName(([uri]$d.Url).AbsolutePath))
    if (-not (Test-Path -LiteralPath $file) -or (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $d.Sha256) {
        Write-Host "fetch $($d.Name)"
        Invoke-WebRequest -Uri $d.Url -OutFile $file -UseBasicParsing
    }
    $hash = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash
    if ($hash -ne $d.Sha256) { Remove-Item -LiteralPath $file; throw "Checksum mismatch for $($d.Name): $hash" }

    if (Test-Path -LiteralPath $target) { Remove-Item -LiteralPath $target -Recurse -Force }
    if ($d.Kind -eq 'file') {
        Copy-Item -LiteralPath $file -Destination $target
    } else {
        # Each archive has a single top-level folder; unpack and rename it to the target name.
        $unpack = Join-Path $cache ('unpack-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
        Expand-Archive -LiteralPath $file -DestinationPath $unpack
        $inner = @(Get-ChildItem -LiteralPath $unpack -Directory)
        if ($inner.Count -ne 1) { throw "Unexpected layout in $file" }
        Move-Item -LiteralPath $inner[0].FullName -Destination $target
        Remove-Item -LiteralPath $unpack -Recurse -Force
    }
    Write-Host "done  $($d.Name)"
}

Assert-Tools @('java', 'javac', 'jar', 'keytool', 'apktool', 'd8', 'zipalign', 'apksigner', 'android', 'json')
Write-Host "Tools ready in $ToolsDir"
