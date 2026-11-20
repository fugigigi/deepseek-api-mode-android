#requires -Version 7
<#
Generates compile-only Java stubs for obfuscated host classes from the decoded smali.
Members are copied with their exact descriptors, so a glue call that does not exist in the
host build fails at compile time. Stubs carry no supertypes; glue code casts through Object.
Stubs are never packaged into the APK.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$SmaliRoot,
    [Parameter(Mandatory)][string]$OutDir,
    [Parameter(Mandatory)][string[]]$Classes
)

$ErrorActionPreference = 'Stop'
# Functional interfaces implemented by glue code keep their abstract methods.
$functional = @('vy4', 'xy4', 'lz4', 'mz4', 'nz4')
$keywords = @('abstract','assert','boolean','break','byte','case','catch','char','class','const','continue','default','do',
    'double','else','enum','extends','final','finally','float','for','goto','if','implements','import','instanceof','int',
    'interface','long','native','new','package','private','protected','public','return','short','static','strictfp',
    'super','switch','synchronized','this','throw','throws','transient','try','void','volatile','while','true','false','null','_')
$set = [Collections.Generic.HashSet[string]]::new([string[]]$Classes)
$dirs = @(Get-ChildItem -LiteralPath $SmaliRoot -Directory -Filter 'smali*' | Select-Object -ExpandProperty FullName)

function Convert-Type([string]$d) {
    switch ($d[0]) {
        'V' { return 'void' } 'Z' { return 'boolean' } 'B' { return 'byte' } 'S' { return 'short' } 'C' { return 'char' }
        'I' { return 'int' } 'J' { return 'long' } 'F' { return 'float' } 'D' { return 'double' }
        '[' { $inner = Convert-Type $d.Substring(1); if ($null -eq $inner) { return $null }; return "$inner[]" }
        'L' {
            $name = $d.Substring(1, $d.Length - 2)
            if ($name -match '^(java|javax|android)/') { return $name.Replace('/', '.').Replace('$', '.') }
            if ($name -notmatch '/' -and $set.Contains($name)) { return $name }
            return $null
        }
    }
    return $null
}

function Split-Descriptors([string]$params) {
    $out = @(); $i = 0
    while ($i -lt $params.Length) {
        $start = $i
        while ($params[$i] -eq '[') { $i++ }
        if ($params[$i] -eq 'L') { $i = $params.IndexOf(';', $i) }
        $i++
        $out += $params.Substring($start, $i - $start)
    }
    return , $out
}

New-Item -ItemType Directory -Path $OutDir -Force | Out-Null
foreach ($cls in $Classes) {
    $file = $dirs | ForEach-Object { Join-Path $_ "$cls.smali" } | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
    if (!$file) { throw "Host class not found: $cls" }
    $lines = [IO.File]::ReadAllLines($file)
    $header = $lines | Where-Object { $_ -like '.class *' } | Select-Object -First 1
    $isInterface = $header -match '\binterface\b'
    $isAnnotation = $header -match '\bannotation\b'
    $body = [Text.StringBuilder]::new()
    $seen = [Collections.Generic.HashSet[string]]::new()
    foreach ($line in $lines) {
        if ($line -match '^\.field (?<mods>[^:]*?)(?<name>[\w$]+):(?<type>[^\s=]+)') {
            $fm = $Matches.Clone()
            if ($isInterface -or $fm.mods -notmatch '\bpublic\b') { continue }
            $name = $fm.name
            $type = Convert-Type $fm.type
            if ($null -eq $type -or $keywords -contains $name -or $name -match '\$') { continue }
            $static = if ($fm.mods -match '\bstatic\b') { 'static ' } else { '' }
            [void]$body.AppendLine("    public $static$type $name;")
        } elseif ($line -match '^\.method (?<mods>.*?)(?<name>[\w$<>]+)\((?<params>[^)]*)\)(?<ret>\S+)$') {
            $mm = $Matches.Clone()
            $mods = $mm.mods; $name = $mm.name
            if ($mods -notmatch '\bpublic\b' -or $mods -match '\bbridge\b' -or $name -eq '<clinit>') { continue }
            if ($name -ne '<init>' -and ($keywords -contains $name -or $name -match '\$')) { continue }
            $paramTypes = @(); $ok = $true
            foreach ($p in (Split-Descriptors $mm.params)) {
                $t = Convert-Type $p
                if ($null -eq $t) { $ok = $false; break }
                $paramTypes += $t
            }
            $ret = Convert-Type $mm.ret
            if (!$ok -or $null -eq $ret) { continue }
            $key = "$name(" + ($paramTypes -join ',') + ')'
            if (!$seen.Add($key)) { continue }
            $args = for ($k = 0; $k -lt $paramTypes.Count; $k++) { "$($paramTypes[$k]) a$k" }
            $argList = $args -join ', '
            if ($isInterface) {
                if ($mods -match '\bstatic\b') { continue }
                if ($functional -contains $cls -and $mods -match '\babstract\b') { [void]$body.AppendLine("    $ret $name($argList);") }
            } elseif ($name -eq '<init>') {
                [void]$body.AppendLine("    public $cls($argList) { throw new RuntimeException(); }")
            } else {
                $static = if ($mods -match '\bstatic\b') { 'static ' } else { '' }
                [void]$body.AppendLine("    public $static$ret $name($argList) { throw new RuntimeException(); }")
            }
        }
    }
    # Keep in-set supertypes so host subtypes can be passed where the host expects the supertype.
    $super = ($lines | Where-Object { $_ -like '.super *' } | Select-Object -First 1) -replace '^\.super L(.*);$', '$1'
    $ifaces = @($lines | Where-Object { $_ -like '.implements *' } | ForEach-Object { $_ -replace '^\.implements L(.*);$', '$1' } |
        Where-Object { $_ -notmatch '/' -and $set.Contains($_) -and $functional -notcontains $_ })
    $inherit = ''
    if ($isInterface) {
        if ($ifaces.Count) { $inherit = ' extends ' + ($ifaces -join ', ') }
    } else {
        if ($super -notmatch '/' -and $set.Contains($super)) { $inherit = " extends $super" }
        if ($ifaces.Count) { $inherit += ' implements ' + ($ifaces -join ', ') }
        if (-not $seen.Contains('<init>()')) { [void]$body.AppendLine("    protected $cls() {}") }
    }
    $kind = if ($isAnnotation) { '@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface' }
            elseif ($isInterface) { 'public interface' } else { 'public class' }
    if ($isAnnotation) { $body.Clear() | Out-Null }
    $source = "// Generated from host smali; compile-only stub.`n$kind $cls$inherit {`n$($body.ToString())}`n"
    [IO.File]::WriteAllText((Join-Path $OutDir "$cls.java"), $source, [Text.UTF8Encoding]::new($false))
}
