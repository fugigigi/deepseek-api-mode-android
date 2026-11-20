#requires -Version 7.4
# Offline regression check. Use the real build helpers, without running Build or signing.
[CmdletBinding()]
param([string]$SmaliRoot)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Tools.ps1')
$orig = if ($SmaliRoot) { $SmaliRoot } else { Get-HostDecoded }
$stage = New-StageDir 'local-actions'
$decoded = Join-Path $stage 'decoded'
$utf8 = [Text.UTF8Encoding]::new($false)
$hooks = 'LApk2Hooks;'
$nl = "`n"
$build = [Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot 'Build-ApiMode.ps1'), [ref]$null, [ref]$null)
foreach ($name in 'Patch','Guard') {
    $definition = $build.Find({param($n) $n -is [Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -ceq $name}, $false)
    if (!$definition) { throw "Missing build helper: $name" }
    . ([scriptblock]::Create($definition.Extent.Text))
}

# Preserve the baseline instruction stream; verify the relative order of the new
# decisions and the original side effects, excluding debug directives and blank lines.
function Instructions($path) {
    @(Get-Content -LiteralPath $path | ForEach-Object { $_.Trim() } | Where-Object { $_ -and !$_.StartsWith('.line ') })
}
function Ordered($lines, [string[]]$needles) {
    $index = 0
    foreach ($line in $lines) {
        if ($line -ceq $needles[$index]) { if (++$index -eq $needles.Count) { return } }
    }
    throw "Instruction missing or out of order: $($needles[$index])"
}

try {
    $smali = (New-Item -ItemType Directory -Path (Join-Path $decoded 'smali') -Force).FullName
    $files = 's62','m4','by1','a50','mk','ay1','c6','q7','j40','c40'
    foreach ($file in $files) { Copy-Item -LiteralPath (Join-Path $orig "smali/$file.smali") -Destination $smali }
    Copy-Item -LiteralPath (Join-Path $orig 'apktool.yml') -Destination $decoded
    . (Join-Path $PSScriptRoot 'Patch-LocalActions.ps1')
    foreach ($file in $files) {
        $before = Instructions (Join-Path $orig "smali/$file.smali")
        $after = Instructions (Join-Path $smali "$file.smali")
        Ordered $after $before
    }
    $lookup = 'LApk2Hooks;->localRow(Ljava/lang/Object;)Z'
    $screen = 'LApk2Hooks;->localActionScreen(Ljava/lang/Object;)Z'
    Ordered (Instructions "$smali/s62.smali") @('check-cast p0, Lg72;',"invoke-static {p0}, $screen",'if-eqz v1, :apk2_title_official','return-object v1',':apk2_title_official','const-string v2, "session_reload_click"','invoke-virtual {p0, v0}, Lwk2;->V(Lck2;)V')
    Ordered (Instructions "$smali/m4.smali") @('check-cast v2, Lg72;',"invoke-static {v2}, $screen",'if-eqz v3, :apk2_retry_official','return-object v3',':apk2_retry_official','invoke-virtual {v1, p0}, Lbf2;->t(Lbu7;)V','const-string v1, "session_reload_click"','invoke-virtual {p0, v0}, Lwk2;->V(Lck2;)V')
    Ordered (Instructions "$smali/by1.smali") @('.method public final f(Lzr;Ljava/lang/String;)V',"invoke-static {p1}, $lookup",'if-eqz v0, :apk2_official','return-void',':apk2_official','invoke-virtual {p0}, Lby1;->b()Ljava/lang/String;','const-string v5, "copy_message_click"')
    Ordered (Instructions "$smali/a50.smali") @('check-cast v17, Lzr;','check-cast v16, Lby1;',"invoke-static/range {v17 .. v17}, $lookup",'if-eqz v0, :apk2_copy_text','const/16 v16, 0x0',':apk2_copy_text','invoke-virtual/range {v17 .. v17}, Lzr;->j()Ljava/lang/String;')
    Ordered (Instructions "$smali/mk.smali") @('invoke-static {v1, v0}, Landroid/content/ClipData;->newPlainText(Ljava/lang/CharSequence;Ljava/lang/CharSequence;)Landroid/content/ClipData;','invoke-interface {v1, v2, v5}, Luy2;->a(Lsy2;Lspa;)Ljava/lang/Object;',':goto_3c','if-eqz v0, :goto_3d','invoke-virtual {v0, v9, v1}, Lby1;->f(Lzr;Ljava/lang/String;)V',':goto_3d','return-object v3')
    Ordered (Instructions "$smali/c40.smali") @('invoke-virtual {v6, v0, v1}, Lc87;->d(J)Z','iget-boolean v0, v0, Lc40;->apk2LocalMenu:Z','if-nez v0, :cond_7','invoke-virtual {v5, v3, v0}, Lby1;->h(ILjava/lang/String;)V',':cond_7','return-object v2')

    $apk = Join-Path $stage 'actions.apk'
    Invoke-Apktool b $decoded -o $apk
    if ($LASTEXITCODE) { throw 'Subset DEX assembly failed' }
    $archive = [IO.Compression.ZipFile]::OpenRead($apk)
    try {
        if ($archive.GetEntry('classes.dex').Length -le 0) { throw 'Missing assembled DEX' }
    } finally { $archive.Dispose() }
    'PASS: local actions, original instruction order, and DEX assembly (10 host classes)'
} finally {
    Remove-StageDir $stage
}
