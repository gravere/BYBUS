param(
    [Parameter(Mandatory=$true)][string]$Original,
    [Parameter(Mandatory=$true)][string]$Translation,
    [Parameter(Mandatory=$true)][string]$Report,
    [switch]$Live
)
$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
$classes=Join-Path $repoRoot 'app/build/tmp/kotlin-classes/debug'
if (!(Test-Path -LiteralPath $classes)) { throw 'Run :app:compileDebugKotlin before this audit.' }
$gradleCache=if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $env:USERPROFILE '.gradle' }
$modules=Join-Path $gradleCache 'caches/modules-2/files-2.1'
$dependencies=@(
    Get-ChildItem "$modules/org.jetbrains.kotlin/kotlin-stdlib/2.0.0/*/*.jar"
    Get-ChildItem "$modules/org.json/json/20240303/*/*.jar"
)
if ($dependencies.Count -ne 2) { throw 'Expected the project-pinned Kotlin and JSON runtime dependencies.' }
$javaBin=if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' } else { Split-Path (Get-Command java).Source }
$reportPath=[System.IO.Path]::GetFullPath($Report)
$driver=Join-Path $reportPath 'driver'
New-Item -ItemType Directory -Force -Path $driver | Out-Null
$classpath=(@($driver,$classes)+@($dependencies.FullName)) -join [System.IO.Path]::PathSeparator
& (Join-Path $javaBin 'javac') -encoding UTF-8 -cp $classpath -d $driver (Join-Path $PSScriptRoot 'translation-audit/CorpusAudit.java') (Join-Path $PSScriptRoot 'translation-audit/LiveCorpusAudit.java')
if ($LASTEXITCODE -ne 0) { throw 'Audit driver did not compile.' }
$timer=[System.Diagnostics.Stopwatch]::StartNew()
& (Join-Path $javaBin 'java') -Xmx3g '-Dfile.encoding=UTF-8' -cp $classpath CorpusAudit $Original $Translation $reportPath
if ($LASTEXITCODE -ne 0) { throw 'Corpus audit failed.' }
if ($Live) {
    $cache=Join-Path $reportPath 'live-cache'
    New-Item -ItemType Directory -Force -Path $cache | Out-Null
    $linked=Join-Path $cache 'patch-cache'
    $source=(Resolve-Path -LiteralPath $Translation).Path
    if (Test-Path -LiteralPath $linked) {
        $item=Get-Item -LiteralPath $linked
        if (!$item.LinkType -or [System.IO.Path]::GetFullPath(@($item.Target)[0]) -ne [System.IO.Path]::GetFullPath($source)) {
            throw 'Existing audit link does not point to the selected immutable translation.'
        }
    } else {
        $kind=if ([System.Environment]::OSVersion.Platform -eq 'Win32NT') { 'Junction' } else { 'SymbolicLink' }
        New-Item -ItemType $kind -Path $linked -Target $source | Out-Null
    }
    & (Join-Path $javaBin 'java') -Xmx3g '-Dfile.encoding=UTF-8' -cp $classpath LiveCorpusAudit $Original $Translation $reportPath
    if ($LASTEXITCODE -ne 0) { throw 'Live corpus audit failed.' }
}
$timer.Stop()
Write-Output ('Audit completed in {0:N1} seconds. Reports contain game text; keep them private.' -f $timer.Elapsed.TotalSeconds)
