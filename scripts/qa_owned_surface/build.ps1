param(
    [Parameter(Mandatory)][string]$Sdk,
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Output,
    [string]$Python = 'python'
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path "$PSScriptRoot/../..").Path
$b = Join-Path $Sdk 'build-tools/35.0.0'
$api = Join-Path $Sdk 'platforms/android-35/android.jar'
$ui = Join-Path $repo 'scripts/qa_ui_fixture.py'
$t = [IO.Path]::GetFullPath($Output)
if (Test-Path -LiteralPath "$t/base.apk") { throw 'Use a new output directory' }
New-Item -ItemType Directory -Force "$t/classes","$t/dex","$t/assets" | Out-Null
$env:JAVA_HOME = $Jdk
function Check { if ($LASTEXITCODE -ne 0) { throw "Build tool exited with $LASTEXITCODE" } }

& $Python $ui "$t/assets"; Check
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -classpath $api -d "$t/classes" "$PSScriptRoot/OwnedSurfaceActivity.java"; Check
& "$Jdk/bin/jar.exe" --create --file "$t/classes.jar" -C "$t/classes" .; Check
& "$b/d8.bat" --lib $api --min-api 26 --output "$t/dex" "$t/classes.jar"; Check
& "$b/aapt2.exe" link -o "$t/base.apk" -I $api --manifest "$PSScriptRoot/AndroidManifest.xml" -A "$t/assets"; Check
& $Python -c 'import pathlib,sys,zipfile; p=pathlib.Path(sys.argv[1]); z=zipfile.ZipFile(p/"base.apk","a"); z.write(p/"dex/classes.dex","classes.dex"); z.close()' $t; Check
& "$b/zipalign.exe" -f 4 "$t/base.apk" "$t/aligned.apk"; Check
# Disposable QA package signing only, not a release key. Nothing is installed here.
& "$Jdk/bin/keytool.exe" -genkeypair -keystore "$t/qa-temp.keystore" -storepass originalqa -keypass originalqa -alias qa -dname 'CN=BYBUS Owned QA' -keyalg RSA -validity 365 -keysize 2048; Check
& "$b/apksigner.bat" sign --ks "$t/qa-temp.keystore" --ks-pass pass:originalqa --out "$t/owned-qa.apk" "$t/aligned.apk"; Check
& "$b/apksigner.bat" verify --print-certs "$t/owned-qa.apk"; Check
