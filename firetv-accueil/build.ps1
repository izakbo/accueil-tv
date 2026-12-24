# build.ps1 - fabrique accueil.apk (launcher Fire TV) sans Android Studio.
# Outils attendus dans $env:ANDROID_OUTILS (ou C:\android-tools) :
#   build-tools\  (build-tools 30.0.3 : aapt2, zipalign, d8.jar, apksigner.jar)
#   platform\     (android-25 : android.jar)
#   ecj.jar       (compilateur Java d'Eclipse, tourne avec Java 8)
$ErrorActionPreference = 'Stop'
$ici   = $PSScriptRoot
$tele  = Join-Path (Split-Path $ici) 'tele-styles'
$out   = Join-Path $ici 'build'
$T     = if ($env:ANDROID_OUTILS) { $env:ANDROID_OUTILS } else { 'C:\android-tools' }
$java  = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin\java.exe" } else { 'java' }
$keytool = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin\keytool.exe" } else { 'keytool' }
$py    = if ($env:PYTHON) { $env:PYTHON } else { 'python' }

$bt  = (Get-ChildItem "$T\build-tools" -Recurse -Filter aapt2.exe | Select-Object -First 1).DirectoryName
$jar = (Get-ChildItem "$T\platform" -Recurse -Filter android.jar | Select-Object -First 1).FullName
if (-not $bt -or -not $jar -or -not (Test-Path "$T\ecj.jar")) { throw "Outils manquants dans $T" }

$ErrorActionPreference = 'Continue'   # les outils écrivent des avertissements : on juge par le code de sortie
Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$out\assets", "$out\gen", "$out\classes", "$out\dex" | Out-Null

# 1) la page + seulement les fichiers dont elle a besoin
$html = [IO.File]::ReadAllText("$tele\13-accueil-appletv.html")
[IO.File]::WriteAllText("$out\assets\index.html", $html, (New-Object Text.UTF8Encoding $false))
$dossiers = 'assets\icones', 'assets\logos', 'assets\fonts', 'assets\fond4k', 'assets\fond1080', 'assets\veille', 'assets\fondsombre', 'assets\tuiles'
foreach ($d in $dossiers) { if (Test-Path "$tele\$d") { New-Item -ItemType Directory -Force "$out\assets\$d" | Out-Null; Copy-Item "$tele\$d\*" "$out\assets\$d" -Recurse -Force } }
foreach ($fi in 'assets\mosquee-drone.jpg', 'assets\mosquee-jour.jpg', 'assets\mosquee-nuit.jpg', 'assets\mosquee.jpg', 'assets\candidats\c6.jpg', 'assets\qr.js', 'assets\coran-tuile.jpg', 'assets\telephone.html', 'assets\guest-lampes.html', 'assets\icone.png', 'assets\adhan.mp3', 'assets\mecque.mp4') {
  New-Item -ItemType Directory -Force (Split-Path "$out\assets\$fi") | Out-Null; if (Test-Path "$tele\$fi") { Copy-Item "$tele\$fi" "$out\assets\$fi" } }

Copy-Item "$(Split-Path $ici)\licences" "$out\assets\licences" -Recurse; Copy-Item "$(Split-Path $ici)\THIRD-PARTY.md" "$out\assets\licences"   # les licences voyagent avec l'appli

# 2) ressources + manifeste
& "$bt\aapt2.exe" compile --dir "$ici\res" -o "$out\res.zip"; if ($LASTEXITCODE) { throw 'aapt2 compile' }
& "$bt\aapt2.exe" link -o "$out\base.apk" -I $jar --manifest "$ici\AndroidManifest.xml" -A "$out\assets" --java "$out\gen" --min-sdk-version 22 --target-sdk-version 25 --no-compress-regex '\.(jpg|png|woff2|mp3|mp4)$' "$out\res.zip"
if ($LASTEXITCODE) { throw 'aapt2 link' }

# 3) Java -> classes -> dex
& $java -jar "$T\ecj.jar" -1.8 -nowarn -encoding UTF-8 -cp $jar -d "$out\classes" "$ici\src" "$out\gen"; if ($LASTEXITCODE) { throw 'ecj' }
$classes = Get-ChildItem "$out\classes" -Recurse -Filter *.class | ForEach-Object FullName
& $java -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --release --min-api 22 --lib $jar --output "$out\dex" $classes; if ($LASTEXITCODE) { throw 'd8' }

# 4) ajoute classes.dex, aligne, signe
& $py -I -c "import zipfile,sys; z=zipfile.ZipFile(sys.argv[1],'a'); z.write(sys.argv[2],'classes.dex'); z.close()" "$out\base.apk" "$out\dex\classes.dex"
if (-not $? -or $LASTEXITCODE) { throw "Python n'a pas pu ajouter classes.dex (variable PYTHON)" }
& "$bt\zipalign.exe" -f 4 "$out\base.apk" "$out\aligned.apk"; if ($LASTEXITCODE) { throw 'zipalign' }
$ks = "$ici\debug.keystore"   # clé de test locale (mot de passe « android » standard des clés de debug)
if (-not (Test-Path $ks)) { & $keytool -genkeypair -keystore $ks -storepass android -keypass android -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Accueil" | Out-Null }
& $java -jar "$bt\lib\apksigner.jar" sign --ks $ks --ks-pass pass:android --key-pass pass:android --out "$ici\accueil.apk" "$out\aligned.apk"; if ($LASTEXITCODE) { throw 'apksigner' }
"OK : $ici\accueil.apk ($([int]((Get-Item "$ici\accueil.apk").Length/1KB)) Ko)"
