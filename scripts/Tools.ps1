#requires -Version 7.4
# Shared tool and path resolution. Dot-source from the other scripts: . (Join-Path $PSScriptRoot 'Tools.ps1')
# Every path can be overridden with an environment variable; defaults point into the repo's tools/ folder,
# which scripts/Setup-Tools.ps1 fills with pinned, checksum-verified downloads.

$RepoRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$ToolsDir = if ($env:APIMODE_TOOLS) { $env:APIMODE_TOOLS } else { Join-Path $RepoRoot 'tools' }
$BuildDir = Join-Path $RepoRoot 'build'
$DistDir = Join-Path $RepoRoot 'dist'

# The single host build this module targets: DeepSeek Android 2.8.0, versionCode 297.
$HostApk = if ($env:APIMODE_HOST_APK) { $env:APIMODE_HOST_APK } else { Join-Path $RepoRoot 'input\deepseek-2.8.0.apk' }
$HostApkSha256 = '489FF75C6DEBFCE94FCB247595969B71314522C736B11548EB27C845A5F4DCE4'
$HostDecoded = if ($env:APIMODE_HOST_DECODED) { $env:APIMODE_HOST_DECODED } else { Join-Path $BuildDir 'host-decoded' }

$env:JAVA_HOME = if ($env:APIMODE_JAVA_HOME) { $env:APIMODE_JAVA_HOME } else { Join-Path $ToolsDir 'jdk' }
$Java = Join-Path $env:JAVA_HOME 'bin\java.exe'
$Javac = Join-Path $env:JAVA_HOME 'bin\javac.exe'
$Jar = Join-Path $env:JAVA_HOME 'bin\jar.exe'
$Keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
$ApktoolJar = if ($env:APIMODE_APKTOOL) { $env:APIMODE_APKTOOL } else { Join-Path $ToolsDir 'apktool.jar' }
$BuildTools = if ($env:APIMODE_BUILD_TOOLS) { $env:APIMODE_BUILD_TOOLS } else { Join-Path $ToolsDir 'build-tools' }
$D8 = Join-Path $BuildTools 'd8.bat'
$Zipalign = Join-Path $BuildTools 'zipalign.exe'
$Apksigner = Join-Path $BuildTools 'apksigner.bat'
$AndroidJar = if ($env:APIMODE_ANDROID_JAR) { $env:APIMODE_ANDROID_JAR } else { Join-Path $ToolsDir 'platform\android.jar' }
$JsonJar = if ($env:APIMODE_JSON_JAR) { $env:APIMODE_JSON_JAR } else { Join-Path $ToolsDir 'json-20250517.jar' }
$Python = if ($env:APIMODE_PYTHON) { $env:APIMODE_PYTHON } else { 'python' }

function Assert-Tools([string[]]$names) {
    $paths = @{ java = $Java; javac = $Javac; jar = $Jar; keytool = $Keytool; apktool = $ApktoolJar; d8 = $D8
        zipalign = $Zipalign; apksigner = $Apksigner; android = $AndroidJar; json = $JsonJar }
    $missing = @($names | Where-Object { -not (Test-Path -LiteralPath $paths[$_]) } | ForEach-Object { "$_ ($($paths[$_]))" })
    if ($missing) { throw "Missing tools: $($missing -join ', '). Run scripts\Setup-Tools.ps1 first." }
}

function Invoke-Apktool {
    & $Java -Xmx2G '-Dfile.encoding=UTF-8' -jar $ApktoolJar @args
}

# Creates a per-run folder under build/ and removes it only if it is still that folder.
function New-StageDir([string]$prefix) {
    New-Item -ItemType Directory -Force -Path $BuildDir | Out-Null
    $dir = Join-Path $BuildDir ($prefix + '-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
    New-Item -ItemType Directory -Path $dir | Out-Null
    return $dir
}

function Remove-StageDir([string]$dir) {
    if (-not $dir -or -not (Test-Path -LiteralPath $dir)) { return }
    $resolved = (Resolve-Path -LiteralPath $dir).Path
    if ((Split-Path -Parent $resolved) -ne $BuildDir -or (Split-Path -Leaf $resolved) -notmatch '^[a-z-]+-[a-f0-9]{8}$') {
        throw "Refusing to delete unexpected path $resolved"
    }
    Remove-Item -LiteralPath $resolved -Recurse -Force
}

# Decodes the user's host APK once into build/host-decoded after verifying its checksum.
function Get-HostDecoded {
    if (Test-Path -LiteralPath (Join-Path $HostDecoded 'apktool.yml')) { return $HostDecoded }
    if (-not (Test-Path -LiteralPath $HostApk)) {
        throw "Put the official DeepSeek 2.8.0 (versionCode 297) APK at $HostApk. See README for how to obtain it."
    }
    $hash = (Get-FileHash -LiteralPath $HostApk -Algorithm SHA256).Hash
    if ($hash -ne $HostApkSha256) { throw "Unexpected host APK $hash; this module only supports DeepSeek 2.8.0 (297)." }
    Assert-Tools @('java', 'apktool')
    Invoke-Apktool d -f -o $HostDecoded $HostApk | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'apktool could not decode the host APK' }
    return $HostDecoded
}
