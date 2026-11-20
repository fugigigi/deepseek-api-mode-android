#requires -Version 7.4
<#
.SYNOPSIS
Builds the patched, signed APK from the official DeepSeek 2.8.0 APK at input\deepseek-2.8.0.apk.

.DESCRIPTION
Signing key: set APK_KEYSTORE (PKCS#12 file), APK_KEYSTORE_PASS and APK_KEY_ALIAS. Without them the build
creates and reuses build\debug.p12 with a random password stored next to it. Keep whichever key you use:
Android only installs an update signed with the same key.
Output: dist\deepseek-api-mode-<version>.apk and dist\SHA256SUMS.txt.
#>
[CmdletBinding()]
# -KeepStage keeps the ~320 MB decoded/rebuilt staging folder under build\ for inspection.
param([switch]$KeepStage, [string]$Version = '1.0.0')

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Tools.ps1')
Assert-Tools @('java', 'javac', 'jar', 'keytool', 'apktool', 'd8', 'zipalign', 'apksigner', 'android', 'json')
if (-not (Test-Path -LiteralPath $HostApk)) { throw "Put the official DeepSeek 2.8.0 (versionCode 297) APK at $HostApk" }
if ((Get-FileHash -LiteralPath $HostApk -Algorithm SHA256).Hash -ne $HostApkSha256) { throw 'Unsupported original APK hash; only DeepSeek 2.8.0 (297) is supported' }

$stage = New-StageDir 'pack'
$decoded = Join-Path $stage 'decoded'
# Compile the glue and patch the host from the same verified input.
$inputApk = Join-Path $stage 'host.apk'
Copy-Item -LiteralPath $HostApk -Destination $inputApk
if ((Get-FileHash -LiteralPath $inputApk -Algorithm SHA256).Hash -ne $HostApkSha256) { throw 'Staged APK hash mismatch' }
Invoke-Apktool d -o $decoded $inputApk
if ($LASTEXITCODE -ne 0) { throw 'Decoding the verified original APK failed' }
$verification = & (Join-Path $PSScriptRoot 'Test-ApiMode.ps1') -SmaliRoot $decoded
$verification | Write-Output
$dex = ($verification | Where-Object { $_ -like 'DEX: *' } | Select-Object -Last 1).Substring(5)

$hooks = 'LApk2Hooks;'
$utf8 = [Text.UTF8Encoding]::new($false)
$nl = "`n"

# Replaces exactly one regex match inside one method (or the whole file when $method is empty).
function Patch([string]$relative, [string]$method, [string]$pattern, [string]$replacement) {
    $file = Join-Path $decoded $relative
    $text = [IO.File]::ReadAllText($file)
    $start = 0; $length = $text.Length
    if ($method) {
        $m = [regex]::Match($text, '(?ms)^\.method ' + [regex]::Escape($method) + '\r?\n.*?^\.end method')
        if (!$m.Success) { throw "Method not found: $relative $method" }
        $start = $m.Index; $length = $m.Length
    }
    $scope = $text.Substring($start, $length)
    $matches = [regex]::Matches($scope, $pattern)
    if ($matches.Count -ne 1) { throw "Expected one anchor in $relative $method, found $($matches.Count)" }
    $patched = [regex]::Replace($scope, $pattern, $replacement.Replace("`n", [Environment]::NewLine).Replace("`r`r", "`r"), 1)
    [IO.File]::WriteAllText($file, $text.Remove($start, $length).Insert($start, $patched), $utf8)
}

# Calls a boolean hook at method entry and returns early when it consumed the call.
function Guard([string]$relative, [string]$method, [string]$locals, [string]$call) {
    $body = "`${1}$nl    $call$nl    move-result v0$nl    if-eqz v0, :apk2_official$nl    return-void$nl    :apk2_official$nl"
    Patch $relative $method "(?m)^(\s*\.locals $locals)\r?\n" $body
}

# Chat events, citations, composer input and UI actions (wk2 = chat screen state).
Guard 'smali\wk2.smali' 'public final V(Lck2;)V' '28' "invoke-static/range {p0 .. p1}, $hooks->event(Ljava/lang/Object;Ljava/lang/Object;)Z"
Guard 'smali\wk2.smali' 'public final W(Ldk2;)V' '6' "invoke-static {p0, p1}, $hooks->citation(Ljava/lang/Object;Ljava/lang/Object;)Z"
Guard 'smali\wk2.smali' 'public final c(Lb82;)V' '6' "invoke-static {p0, p1}, $hooks->input(Ljava/lang/Object;Ljava/lang/Object;)Z"
Guard 'smali\wk2.smali' 'public final k(Lsc2;)V' '18' "invoke-static/range {p0 .. p1}, $hooks->ui(Ljava/lang/Object;Ljava/lang/Object;)Z"

# Both real Compose controls read the API draft (or the original flow when inactive).
foreach ($slot in @(@('y','composerFlow'), @('F','editFlow'))) {
    $name, $getter = $slot
    Patch 'smali\wk2.smali' "public final ${name}()Luga;" '(?m)^    \.locals 0\r?\n' `
        "    .locals 1$nl    invoke-static {p0}, $hooks->${getter}(Ljava/lang/Object;)Ljava/lang/Object;$nl    move-result-object v0$nl    if-eqz v0, :apk2_original_flow$nl    check-cast v0, Luga;$nl    return-object v0$nl    :apk2_original_flow$nl"
}
Guard 'smali\wk2.smali' 'public final P(Ljava/lang/String;)V' '8' "invoke-static {p0}, $hooks->cancelEdit(Ljava/lang/Object;)Z"

# Invalidate the outgoing screen before the host reads or reuses its composer.
Patch 'smali\bf2.smali' 'public final A(Lat;)V' '(?m)^(\s*iget-object v2, v2, Lwk2;->a:Lac2;)' `
    ("    invoke-static {v2}, $hooks->hostLeft(Ljava/lang/Object;)V$nl" + '${1}')
Patch 'smali\wk2.smali' 'public final S()V' '(?m)^(\s*\.locals 3)\r?\n' `
    "`${1}$nl    invoke-static {p0}, $hooks->hostLeft(Ljava/lang/Object;)V$nl"

# Top bar "new chat" (bf2.n with gd2), before the host's "already in a new chat" check. v2 = wk2, v3 is
# overwritten by Y() right after. In API mode the hook starts a fresh API chat and returns early.
Patch 'smali\bf2.smali' 'public final n(Lae2;)V' '(?m)^(    check-cast v2, Lwk2;)(?=(?:\s*\.line \d+)*\s*invoke-virtual \{v2\}, Lwk2;->Y\(\)Lat;(?:\s*\.line \d+)*\s*move-result-object v3(?:\s*\.line \d+)*\s*invoke-static \{v3\}, Lquc;->O\(Lat;\)Z)' `
    "`${1}$nl    invoke-static {v2}, $hooks->newChat(Ljava/lang/Object;)Z$nl    move-result v3$nl    if-eqz v3, :apk2_new_chat_official$nl    return-void$nl    :apk2_new_chat_official"

# Camera and pasted images: keep them local instead of uploading to the official service.
$attach = "invoke-static {p0, p1, p2}, $hooks->attach(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;"
Patch 'smali\wk2.smali' 'public final t(Li73;Ljava/lang/String;Z)Ly12;' '(?m)^\s*\.locals 0\r?\n' `
    "    .locals 1$nl    $attach$nl    move-result-object v0$nl    if-eqz v0, :apk2_official$nl    check-cast v0, Ly12;$nl    return-object v0$nl    :apk2_official$nl"
Patch 'smali\wk2.smali' 'public final h(Li73;Ljava/lang/String;Lhh1;)Ljava/lang/Object;' '(?m)^\s*\.locals 0\r?\n' `
    "    .locals 1$nl    $attach$nl    move-result-object v0$nl    if-eqz v0, :apk2_official$nl    return-object v0$nl    :apk2_official$nl"

# ChatSessionContent: show the local session in the original message list.
Patch 'smali_classes3\oy5.smali' 'public static final i(Lg72;Lbf2;Lm98;ZLem7;Lh25;I)V' '(?m)^(\s*:goto_9)\r?\n' `
    ("`${1}$nl    invoke-static {v0, v5}, $hooks->sessionAt(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;$nl" +
     "    move-result-object v5$nl    check-cast v5, Lat;$nl" +
     "    invoke-static {v0, v6}, $hooks->sessionShown(Ljava/lang/Object;Z)Z$nl    move-result v6$nl")

# Composer action bar: send/stop state follows the local session.
Patch 'smali\wz1.smali' '' '(invoke-interface \{v1\}, Lg72;->e\(\)Luga;\s*(?:\.line \d+\s*)*move-result-object v0)\r?\n' `
    "`${1}$nl    invoke-static {v1, v0}, $hooks->flow(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;$nl    move-result-object v0$nl    check-cast v0, Luga;$nl"

# The host debounces its own streaming state. Resolve the final visible button from
# the local operation as well, before choosing between the send, stop and voice slots.
Patch 'smali\wz1.smali' 'public static final a(Lg72;ZLky1;Lxy4;Lvy4;ZLem7;Lanb;Luu5;Lh25;I)V' `
    '(?m)^(    check-cast v0, Lz22;)\r?\n' `
    "`${1}$nl    invoke-static {v1, v0}, $hooks->sendAction(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;$nl    move-result-object v0$nl    check-cast v0, Lz22;$nl"

# Message footer: no feedback or read-aloud buttons on local rows.
Guard 'smali\s8b.smali' 'public static final n(Lzr;ZZLby1;Lxy4;Lvy4;Lh25;I)V' '25' "invoke-static/range {p0 .. p0}, $hooks->localRow(Ljava/lang/Object;)Z"
Guard (Resolve-Path -Relative -RelativeBasePath $decoded (Get-ChildItem -Path $decoded -Recurse -Filter rz6.smali | Select-Object -First 1).FullName).TrimStart('.\') `
    'public static final e(Lzr;Lr98;Lgw;Lld7;Lxy4;Lem7;Lh25;I)V' '16' "invoke-static/range {p0 .. p0}, $hooks->localRow(Ljava/lang/Object;)Z"

# Composer tool row: register the API chip first, before either optional host item.
Patch 'smali\f32.smali' 'public final j(Ljava/lang/Object;)Ljava/lang/Object;' '(?m)^(    check-cast p1, Llm6;)\r?\n' `
    "`${1}$nl    invoke-static {p1}, $hooks->chip(Ljava/lang/Object;)V$nl"

# Settings list row and API mode page route.
# SettingsPageContent, inside the first clipped group, immediately before its first native row.
# v3 is the original p2 navigation action (e6); v8 is the live composer.
Patch 'smali\sz6.smali' 'public static final l(Lxy4;ZLvy4;Lvy4;Lvy4;Lvy4;Lvy4;Lvy4;Lvy4;Lvy4;Lvy4;Lvy4;ZLvy4;Lyob;ZZLm98;Lem7;Lh25;II)V' `
    '(?m)^(    sget-object v22, Lnl9;->f:Lf43;)' `
    ("    invoke-static {v3, v8}, $hooks->settings(Ljava/lang/Object;Ljava/lang/Object;)V$nl" + '${1}')
Patch 'smali\c0.smali' 'public final j(Ljava/lang/Object;)Ljava/lang/Object;' `
    '(const-class v2, Laz9;\s*(?:\.line \d+\s*)*invoke-virtual \{v10, v2\}, Lc69;->b\(Ljava/lang/Class;\)Lia6;\s*(?:\.line \d+\s*)*move-result-object v2\s*(?:\.line \d+\s*)*invoke-static \{v1, v2, v7, v0, v4\}, Lt27;->p\(Lws7;Lia6;Lxy4;Lxy4;Lf43;\)V)\r?\n' `
    "`${1}$nl    invoke-static {v1, v15, v7, v0}, $hooks->route(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V$nl"

. (Join-Path $PSScriptRoot 'Patch-LocalActions.ps1')
. (Join-Path $PSScriptRoot 'Patch-Drawer.ps1')

# Every host class, method and field referenced by the module must exist in this host build.
$modZip = Join-Path $stage 'module-dex.zip'
$modArchive = [IO.Compression.ZipFile]::Open($modZip, [IO.Compression.ZipArchiveMode]::Create)
try { [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($modArchive, $dex, 'classes.dex') | Out-Null } finally { $modArchive.Dispose() }
$modSmali = Join-Path $stage 'module-smali'
Invoke-Apktool d -f --no-res -o $modSmali $modZip | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Module disassembly failed' }
& $Python (Join-Path $PSScriptRoot 'Check-HostRefs.py') (Join-Path $modSmali 'smali') $decoded
if ($LASTEXITCODE -ne 0) { throw 'Module references host members that do not exist' }

$unsigned = Join-Path $stage 'unsigned.apk'
$aligned = Join-Path $stage 'aligned.apk'
$signed = Join-Path $stage 'signed.apk'
Invoke-Apktool b $decoded -o $unsigned
if ($LASTEXITCODE -ne 0) { throw 'Patched APK rebuild failed' }

$archive = [IO.Compression.ZipFile]::Open($unsigned, [IO.Compression.ZipArchiveMode]::Update)
try {
    # Original ART profiles contain checksums for the unpatched DEX. Android can
    # collect a fresh runtime profile for the test build after installation.
    foreach ($entryName in @('assets/dexopt/baseline.prof', 'assets/dexopt/baseline.profm')) {
        $profileEntry = $archive.GetEntry($entryName)
        if ($null -ne $profileEntry) { $profileEntry.Delete() }
    }
    if ($archive.GetEntry('classes4.dex')) { throw 'APK already contains classes4.dex' }
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $dex, 'classes4.dex', [IO.Compression.CompressionLevel]::NoCompression) | Out-Null
} finally { $archive.Dispose() }

# Signing key from the environment, or a local debug key created on first use. Passwords never live in the repo.
if ($env:APK_KEYSTORE) {
    $key = $env:APK_KEYSTORE; $alias = $env:APK_KEY_ALIAS; $pass = $env:APK_KEYSTORE_PASS
    if (!$alias -or !$pass) { throw 'Set APK_KEY_ALIAS and APK_KEYSTORE_PASS together with APK_KEYSTORE' }
} else {
    $key = Join-Path $BuildDir 'debug.p12'; $alias = 'debug'; $passFile = Join-Path $BuildDir 'debug.p12.pass'
    if (!(Test-Path -LiteralPath $key)) {
        $pass = -join ((1..24) | ForEach-Object { [char[]]'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789' | Get-Random })
        & $Keytool -genkeypair -keystore $key -storetype PKCS12 -alias $alias -keyalg RSA -keysize 3072 -validity 10000 `
            -dname 'CN=deepseek-api-mode local debug' -storepass $pass -keypass $pass | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Could not create the local debug key' }
        [IO.File]::WriteAllText($passFile, $pass)
        Write-Warning "Created a local signing key at $key. Keep it: updates must be signed with the same key."
    }
    $pass = [IO.File]::ReadAllText($passFile).Trim()
}
$env:APIMODE_SIGN_PASS = $pass
try {
    & $Zipalign -P 16 -f 4 $unsigned $aligned
    if ($LASTEXITCODE -ne 0) { throw 'Alignment failed' }
    & $Apksigner sign --ks $key --ks-key-alias $alias --ks-pass env:APIMODE_SIGN_PASS --key-pass env:APIMODE_SIGN_PASS --v4-signing-enabled false --out $signed $aligned
    if ($LASTEXITCODE -ne 0) { throw 'Signing failed' }
} finally { Remove-Item Env:APIMODE_SIGN_PASS -ErrorAction SilentlyContinue }
& $Apksigner verify --verbose --print-certs $signed
if ($LASTEXITCODE -ne 0) { throw 'Signature verification failed' }
& $Zipalign -c -P 16 4 $signed
if ($LASTEXITCODE -ne 0) { throw 'Alignment verification failed' }

New-Item -ItemType Directory -Force -Path $DistDir | Out-Null
$name = "deepseek-api-mode-$Version.apk"
$destination = Join-Path $DistDir $name
Copy-Item -LiteralPath $signed -Destination $destination -Force
$hash = (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash.ToLowerInvariant()
[IO.File]::WriteAllText((Join-Path $DistDir 'SHA256SUMS.txt'), "$hash  $name`n")
Get-FileHash -LiteralPath $destination -Algorithm SHA256 | Format-List Hash,Path

if (!$KeepStage) {
    Remove-StageDir $stage
    Remove-StageDir (Split-Path -Parent (Split-Path -Parent $dex))
}
