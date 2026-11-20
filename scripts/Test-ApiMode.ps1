#requires -Version 7.4
<#
.SYNOPSIS
Compiles the module against stubs generated from the decoded host APK, builds classes.dex, and runs
the core tests plus the host-dependent patch checks. Prints "DEX: <path>" for Build-ApiMode.ps1.
#>
[CmdletBinding()]
param([string]$SmaliRoot)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Tools.ps1')
Assert-Tools @('java', 'javac', 'jar', 'd8', 'android', 'json')
if (!$SmaliRoot) { $SmaliRoot = Get-HostDecoded }

$root = New-StageDir 'verify'
$stubs = Join-Path $root 'host-stubs'
$stubClasses = Join-Path $root 'stub-classes'
$classes = Join-Path $root 'android-classes'
$dex = Join-Path $root 'dex'
New-Item -ItemType Directory -Path $stubClasses,$classes,$dex | Out-Null

# Host classes referenced by the glue code. Stubs are compile-only and never packaged.
$hostClasses = @(
    'al5','yk5','vn2','u4a','pn2','c87','rz6','wk2','y22','p82','xm2','kda','q1','anb','at','zr','jy','ly','ry1','wga','uga','rs','ss','os','ns','ms','xw','k54','m54','gia','zha',
    'wha','ty1','rq6','ls','hy1','kx2','gi4','ji4','y12','pd3','v12','t12','db7','eb7','fb7','d82','ck2','pj2','vj2','kj2','yj2','ak2',
    'sj2','jj2','tj2','bk2','nl2','qj2','rj2','nj2','b82','v72','a82','w72','z72','x72','i73','s72','y72','q72','u72','t72','sc2',
    'jc2','dk2','g72','lm6','hfc','f43','hz4','mz4','lz4','nz4','vy4','xy4','t27','kr1','pac','s37','ll5','r47','ra8','s9a','bm7','em7',
    'h25','rc3','x4b','g27','lz9','njb','q1c','mza','vf0','vs4','rva','s0b','g1b','ija','ew8','so3','po3','zs7','t10','b69','c69',
    'e6','py9','sz6','oy5','qgc','qo3','iqa','jp7','s8b','gn6','k00','go0','rk4','ef','r98','cd3','xd9','h1a','yd9','ia6','ws7','yc6','vb4','ju9','gz9','n27','vb8','z5','m98','fe','cv9','td7','sv','ix2','dgb','qjb',
    # Settings page and session list: inline layouts, dialog, context menu, switch and text styles.
    'es7','hp6','ms7','qo6','f63','h00','nl9','qg8','thb','zi6','px5','f57','zrc','t43','u13','v13','ne9','oe9','kr0','h67',
    'zw7','d00','e00','g00','io0','ho0','fa','ga','oj6','jm7','cm7','i00','qc','j00','h37','d41','pr0','ss9','yf0','z7c','sx5',
    'gw8','t04','tmc','lw','nw7','a13','oqc','f02','g9','iac','ul4','ox5','nc3','y94','dc8','da','u9','ay3','qq','cx2','kp7',
    'es5','is5','k73','ee','f11','gw','l47','c6b','sq0','mo8','no8','vl9','xhb','yhb','s17','ts4','e35','xwa',
    'zp6','ul8')
& (Join-Path $PSScriptRoot 'New-HostStubs.ps1') -SmaliRoot $SmaliRoot -OutDir $stubs -Classes $hostClasses
$stubSources = @(Get-ChildItem -LiteralPath $stubs -Filter '*.java' | Select-Object -ExpandProperty FullName)
& $Javac --release 8 -nowarn -Xlint:-options -encoding UTF-8 -cp $AndroidJar -d $stubClasses @stubSources
if ($LASTEXITCODE -ne 0) { throw 'Host stub compilation failed' }

$allSources = @(Get-ChildItem -LiteralPath (Join-Path $RepoRoot 'src') -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName)
& $Javac --release 8 -Xlint:-options -encoding UTF-8 -cp "$AndroidJar;$stubClasses" -d $classes @allSources
if ($LASTEXITCODE -ne 0) { throw 'Android module compilation failed' }
$moduleJar = Join-Path $root 'api-mode.jar'
& $Jar --create --file $moduleJar -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'Module JAR build failed' }
$stubJar = Join-Path $root 'host-stubs.jar'
& $Jar --create --file $stubJar -C $stubClasses .
if ($LASTEXITCODE -ne 0) { throw 'Stub JAR build failed' }
& $D8 --release --min-api 24 --lib $AndroidJar --classpath $stubJar --output $dex $moduleJar
if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath (Join-Path $dex 'classes.dex'))) { throw 'DEX compilation failed' }

& (Join-Path $PSScriptRoot 'Test-Core.ps1')
& (Join-Path $PSScriptRoot 'Test-LocalActions.ps1') -SmaliRoot $SmaliRoot
# The stage folder (with the DEX) is left for Build-ApiMode.ps1, which removes it after packaging.
Write-Output "DEX: $(Join-Path $dex 'classes.dex')"
