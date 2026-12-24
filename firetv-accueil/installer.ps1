# installer.ps1 - installe Accueil sur une Fire TV Stick ou une box Android, par le Wi-Fi (adb).
# Usage :  .\installer.ps1 -Ip 192.168.1.XXX   (autre port adb : -Port 6060)
param([Parameter(Mandatory)][string]$Ip, [int]$Port = 5555)
$adb = if ($env:ADB) { $env:ADB } else { 'adb' }   # adb doit être installé (Android platform-tools)
$c = "${Ip}:$Port"
Write-Host "1) Connexion à la clé $Ip ... (sur la télé, réponds « Autoriser » si elle le demande)"
& $adb connect $c
Start-Sleep 3
$etat = (& $adb -s $c get-state 2>$null)
if ($etat -ne 'device') {
  Write-Host "La clé ne répond pas encore. Sur la télé : coche « Toujours autoriser » puis « OK », et relance cette commande." -ForegroundColor Yellow
  exit 1
}
Write-Host "2) Installation de l'appli Accueil ..."
& $adb -s $c install -r "$PSScriptRoot\accueil.apk"
if ($LASTEXITCODE -ne 0) { Write-Host "Installation refusée : lisez le message ci-dessus." -ForegroundColor Yellow; exit 1 }
Write-Host "3) Bouton Home -> Accueil ..."
& $adb -s $c shell pm grant io.github.izakbo.accueil android.permission.READ_LOGS
Write-Host "4) Ouverture de l'Accueil ..."
& $adb -s $c shell am start -n io.github.izakbo.accueil/.MainActivity
Write-Host "C'est fini : la clé $Ip a le launcher Accueil." -ForegroundColor Green
