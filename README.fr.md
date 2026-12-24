<div align="center">

<img src="docs/icon.png" width="128" alt="Accueil">

# Accueil

**Un écran d'accueil à grandes tuiles pour la Fire TV Stick d'Amazon.**
8 interfaces au choix, dock d'applis, fonds 4K, météo, télécommande sur le téléphone et Home Assistant en option. Sans compte.

[English](README.md) · **Français** · [العربية](README.ar.md)

<img src="docs/ecran.jpg" width="900" alt="Accueil sur la télé">

</div>

> Projet personnel fait pour une maison. Il s'adresse à ceux qui savent modifier des fichiers : pas d'APK prête, et les appareils Home Assistant sont des exemples à remplacer par les vôtres.

## Interfaces
8 au choix dans Réglages › *Plus de réglages* › **Interface** : Classique, Verre, Néon, Minimal, Studio, Galet, Épure et Relief.

<img src="docs/interfaces.jpg" width="900" alt="8 interfaces">

## Ce qu'il fait
- Accueil : dock en verre, grandes tuiles, fonds 4K (mode automatique).
- Carte **Reprendre** : la dernière appli ouverte.
- **Météo**, heure, **minuteur de sommeil**, recherche.
- **En option : Coran et prières** (désactivé au départ, Réglages › *Plus de réglages* › *Coran et prières*) : prochaine prière, date de l'hégire, verset du jour, Coran avec 7 récitateurs, appel à la prière, mode Ramadan. Une fois activé, l'écran se réveille à 4 prières par jour (jamais au Fajr). Pour l'éviter, mettez *Adhan* sur Désactivé. Les heures sont calculées (18° et 17°, un septième de la nuit quand le soleil ne descend pas assez) : comparez avec votre mosquée.
- **3 langues** sur la télé : Français · English · العربية (Réglages › Langue). Quelques textes restent en français, comme la page du téléphone.
- Le bouton **Home** ramène l'Accueil.

## Installer
1. Outils : Java 8+, Python 3, adb (et Node.js pour le relais facultatif), et un dossier avec Android build-tools 30, `android.jar` (API 25) et `ecj.jar`. Dossier par défaut : `C:\android-tools` (`build-tools\`, `platform\`, `ecj.jar`), ou réglez `ANDROID_OUTILS`.
2. Dans `firetv-accueil` : `powershell -ExecutionPolicy Bypass -File .\build.ps1` → `accueil.apk`. Gardez `debug.keystore` : sans lui, pas de mise à jour.
3. Sur la clé : Options pour les développeurs › **Débogage ADB**, notez l'IP.
4. `powershell -ExecutionPolicy Bypass -File .\installer.ps1 -Ip <IP>` (donne aussi `READ_LOGS`, nécessaire au bouton Home)

## Réglages
Remplacez les repères par les vôtres : `VILLE` (météo et heures de prière, exemple : Paris) dans `13-accueil-appletv.html`, `IP_DU_PC`, `IP_HOME_ASSISTANT`, `ADRESSE_SECRETE_WEBHOOK` (dans `MainActivity.java`), `IP_DE_LA_CLE`, `IP_DE_LA_TELE`, `BROADCAST_DU_RESEAU`, `AA:BB:CC:DD:EE:0x`, et les entités Home Assistant.

**Home Assistant : un point de départ, pas prêt à l'emploi.** Sur la télé, un bouton appelle votre webhook avec l'appareil dans l'adresse (`?a=toggle&id=light.kitchen`…). C'est à vous d'écrire l'automatisation qui y répond ; elle n'est pas fournie. N'y acceptez que les appareils de votre liste, jamais une serrure.

| Appel du webhook | Envoyé par |
|---|---|
| `a=toggle&id=light.kitchen` | un bouton d'appareil |
| `a=scene&n=gaming` / `cinema` | un bouton de scène |
| `a=toutallume` / `a=toutoff` | *Allumer* / *Tout éteindre* |
| `a=vol&d=up` / `down` / `mute` | le volume, depuis le téléphone |
| `a=nav&k=up` / `down` / `left` / `right` / `ok` / `back` / `home` / `menu` | les flèches du téléphone dans une autre appli |
| `a=dodo` | la fin du minuteur (éteindre la télé) |
| `a=etat` | la demande des états |
| `a=aspi&c=…` | le panneau aspirateur |

Une box qui n'est pas une Fire TV envoie à la place `guestallume`, `guestoff`, `guestbri&id=…&v=1-100` et `guestcol&id=…&c=…`, pour sa propre chambre.

Pour afficher les vrais états, votre automatisation répond par adb : `am broadcast -a io.github.izakbo.accueil.ETAT --es all 'light.kitchen=on,cover.living_room=open'` (volume : `--es id volume.tv --es s 23`).

**Le relais est facultatif.** `node relais.mjs` (dans `firetv-accueil/relais`) réveille la clé quand Home Assistant voit la télé s'allumer, et donne l'état des lampes à une box qui n'est pas une Fire TV (ajoutez son IP dans `cles.txt`). Choisissez d'abord une longue clé au hasard : la même dans la variable `RELAIS_CLE` du relais et dans `RELAIS_CLE` de `13-accueil-appletv.html`. Sur une Fire TV, tous les boutons passent par le webhook, pas par le relais.

**Box qui n'est pas une Fire TV :** l'appli passe dans un mode plus simple, avec les lampes d'une seule chambre. Pour les flèches, elle utilise l'ADB de la box sur le port 5555 ; changez `PORT` dans `AdbLocal.java` si le vôtre est différent.

**Non fournis** (droits) : photos, adhan, vidéo. Les fonctions qui en ont besoin restent muettes.

## Télécommande sur le téléphone
Réglages › *Téléphone* affiche un QR code, à scanner sur le même Wi-Fi.

- **Marche tout seul :** lecture/pause, ouvrir une appli, flèches dans l'Accueil, minuteur de sommeil, envoyer un message ou des photos à la télé, QR code du Wi-Fi invités.
- **Demande votre automatisation Home Assistant :** allumer/éteindre la télé, volume, scènes, flèches dans une autre appli.

La page est protégée par une clé créée par la clé TV. Cette clé ne change pas ; pour l'annuler, effacez les données de l'appli.

## Sécurité
Fait pour un réseau de maison de confiance. N'ouvrez jamais ses ports sur Internet.

- Le jeton Home Assistant ne va **jamais** dans l'appli : il reste sur l'ordinateur, utilisé par `relais/relais.mjs`.
- L'adresse du webhook, elle, **est** dans l'APK : ne partagez ni votre APK ni votre `MainActivity.java` modifié, et limitez le webhook au réseau local.
- Le relais vérifie l'adresse IP de la clé TV et votre clé `RELAIS_CLE`, en HTTP simple. Il ne commande que les appareils de sa liste : n'y mettez ni serrure ni porte.
- Le bouton Home marche en lisant le journal du système (`READ_LOGS`, donné par le script d'installation).
- Le débogage ADB reste ouvert sur le réseau tant qu'il est activé. Désactivez-le après l'installation si ni le relais ni Home Assistant ne doivent joindre la clé.
- Sur une box qui n'est pas une Fire TV, l'appli demande l'accès ADB à la box elle-même et garde cette clé.
- Les caméras sont lues par go2rtc sur le réseau local, sans mot de passe. La télécommande du téléphone utilise HTTP simple : si vous y tapez le mot de passe du Wi-Fi invités, il circule sans chiffrement sur votre réseau et reste enregistré sur la clé.
- Ne publiez jamais `debug.keystore`, les APK ni les jetons.

Services en ligne : [Open-Meteo.com](https://open-meteo.com/) (météo, CC BY 4.0, gratuit pour un usage non commercial) et, seulement si vous les utilisez, alquran.cloud et son serveur audio cdn.islamic.network (Coran), et Cloudflare (test de débit).

## Licence
MIT. Les icônes et les polices gardent leur licence, voir [THIRD-PARTY.md](THIRD-PARTY.md). Sans lien avec Amazon ni les marques affichées sur les tuiles. Fait avec l'aide de Claude Code.
