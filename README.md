<div align="center">

<img src="docs/icon.png" width="128" alt="Accueil">

# Accueil

**A home screen with large tiles for the Amazon Fire TV Stick.**
8 interfaces to choose from, apps dock, 4K wallpapers, weather, a phone remote and optional Home Assistant control. No account.

**English** · [Français](README.fr.md) · [العربية](README.ar.md)

![Fire TV](https://img.shields.io/badge/Fire%20TV-Fire%20OS%206%2B-ff9900)
![Android](https://img.shields.io/badge/Android-5.1%2B-3ddc84)
![Home Assistant](https://img.shields.io/badge/Home%20Assistant-optional-18bcf2)
![Languages](https://img.shields.io/badge/UI-FR%20%C2%B7%20EN%20%C2%B7%20AR-8e8e93)
![License](https://img.shields.io/badge/license-MIT-555)

[Interfaces](#interfaces) · [Features](#features) · [Quick start](#quick-start) · [Configuration](#configuration) · [Phone remote](#phone-remote) · [Security](#security)

<img src="docs/ecran.jpg" width="900" alt="Accueil on the TV">

</div>

> This is a personal project made for one home. It is meant for people who are comfortable editing files: there is no ready-made APK, and the Home Assistant devices are examples to replace with yours.

## Interfaces
Pick one of 8 in Settings › *More settings* › **Interface**: Classic, Glass, Neon, Minimal, Studio, Pebble, Pure and Relief.

<img src="docs/interfaces.jpg" width="900" alt="8 interfaces">

## Features
- **Home screen**: glass dock, large app tiles, 4K wallpapers with automatic mode, the dock tints with the wallpaper.
- **Continue** card: reopens the last app you used.
- **Weather** and clock.
- **Optional: Quran and prayers** (off by default, Settings › *More settings* › *Quran and prayers*): next prayer, Hijri date, verse of the day, a Quran reader with 7 reciters, call to prayer and Ramadan mode. When you turn it on, the screen wakes up at 4 prayers a day (never at Fajr). To stop that, set *Adhan* to off. The times are calculated (18° and 17°, one seventh of the night when the sun does not go low enough): check them with your local mosque.
- **Sleep timer**, quick **search**, hidden apps, menu styles.
- **3 languages** on the TV: Français · English · العربية (Settings › Language). Some texts stay in French, and so does the phone page.
- **Home button** brings Accueil back (Fire OS keeps trying to open its own home).

## Quick start
Windows, no Android Studio needed.

1. Tools: Java 8+, Python 3, adb (and Node.js for the optional relay), and a folder with Android build-tools 30, `android.jar` (API 25) and `ecj.jar`. Default folder: `C:\android-tools` (`build-tools\`, `platform\`, `ecj.jar`), or set `ANDROID_OUTILS`.
2. Build:
   ```powershell
   cd firetv-accueil
   powershell -ExecutionPolicy Bypass -File .\build.ps1          # -> accueil.apk
   ```
   A signing key `debug.keystore` is created the first time. **Keep it**: updates need the same key.
3. On the Fire TV: *Settings › My Fire TV › Developer options › ADB debugging = On*, note its IP.
4. Install:
   ```powershell
   powershell -ExecutionPolicy Bypass -File .\installer.ps1 -Ip 192.168.1.50
   ```
   It also grants `READ_LOGS`, which the Home button needs.

## Configuration
Search and replace these placeholders:

| Placeholder | What |
|---|---|
| `VILLE` in `13-accueil-appletv.html` | your city, for the weather and prayer times (example: Paris) |
| `IP_DU_PC` | computer running the optional relay |
| `IP_HOME_ASSISTANT` | Home Assistant (and go2rtc on port 1984 for cameras) |
| `ADRESSE_SECRETE_WEBHOOK` | id of your Home Assistant webhook (`MainActivity.java`) |
| `IP_DE_LA_CLE` | the Fire TV Stick |
| `IP_DE_LA_TELE`, `BROADCAST_DU_RESEAU`, `AA:BB:CC:DD:EE:0x` | TV wake-on-LAN |

**Home Assistant is a starting point, not plug and play.** On the TV, a device button calls your webhook with the device in the address (`?a=toggle&id=light.kitchen`…). You have to write the Home Assistant automation that answers it; it is not included. Make it accept only the devices you list, never a lock.

| Webhook call | Sent by |
|---|---|
| `a=toggle&id=light.kitchen` | a device button |
| `a=scene&n=gaming` / `cinema` | a scene button |
| `a=toutallume` / `a=toutoff` | *Turn on* / *Turn everything off* |
| `a=vol&d=up` / `down` / `mute` | TV volume, from the phone |
| `a=nav&k=up` / `down` / `left` / `right` / `ok` / `back` / `home` / `menu` | arrows from the phone inside another app |
| `a=dodo` | end of the sleep timer (turn the TV off) |
| `a=etat` | asks for the current states |
| `a=aspi&c=…` | the vacuum panel |

A box that is not a Fire TV sends `guestallume`, `guestoff`, `guestbri&id=…&v=1-100` and `guestcol&id=…&c=…` instead, for its own room.

To show the real states on the TV, your automation answers through adb: `am broadcast -a io.github.izakbo.accueil.ETAT --es all 'light.kitchen=on,cover.living_room=open'` (volume: `--es id volume.tv --es s 23`).

**The relay is optional.** `node relais.mjs` (in `firetv-accueil/relais`) wakes the stick when Home Assistant sees the TV turn on, and gives the lamp states to a box that is not a Fire TV (add its IP to `cles.txt`). Choose a long random key first: the same one in the environment variable `RELAIS_CLE` of the relay and in `RELAIS_CLE` of `13-accueil-appletv.html`. On a Fire TV, all buttons use the webhook, not the relay.

**Box that is not a Fire TV:** the app switches to a simpler mode with the lamps of one room. For the arrows, it uses ADB on port 5555 of the box; change `PORT` in `AdbLocal.java` if yours is different.

Home Assistant entity ids (`light.…`, `cover.…`, `media_player.…`) are examples: replace them with yours in the page, `relais.mjs` and `MainActivity.java`.

**Not included** (rights): photos, adhan audio, video. The features that need them stay silent.

## Phone remote
Settings › *Phone* shows a QR code. Scan it on the same Wi-Fi.

- **Works alone:** play/pause, opening an app, arrows inside Accueil, sleep timer, sending a message or photos to the TV, and a QR code of your guest Wi-Fi.
- **Needs your Home Assistant automation:** TV on/off, volume, scenes, and arrows inside another app.

The page is protected by a random key created by the stick itself. The key does not change; to cancel it, clear the app's data on the stick.

## Security
Made for a trusted home network. Never open its ports to the Internet.

- The Home Assistant token **never** goes into the APK: it stays on the computer (`HA_TOKEN` or `%USERPROFILE%\.ha\jeton.txt`), used by `relais/relais.mjs`.
- The webhook address **is** inside the APK: treat your APK and your edited `MainActivity.java` as secrets, and set the webhook to local network only.
- The relay checks the IP address of the stick (`STICK_IP`, `relais/cles.txt`) and your key (`RELAIS_CLE`), over plain HTTP. It only controls the devices it lists: do not list a lock or a door.
- The Home button works by reading the system log (`READ_LOGS`, granted by the install script).
- ADB debugging stays open on your network while it is on. Turn it off after installing if you use neither the relay nor Home Assistant to reach the stick.
- On a box that is not a Fire TV, the app asks for ADB access to the box itself, and keeps that key.
- Cameras are read from go2rtc on the local network, without a password. The phone remote uses plain HTTP: if you type the guest Wi-Fi password there, it travels unencrypted on your network and stays stored on the stick.
- Never commit `debug.keystore`, APKs or tokens (see `.gitignore`).

Online services used: [Open-Meteo.com](https://open-meteo.com/) (weather data, CC BY 4.0, free for non-commercial use), and only if you use them, alquran.cloud and its audio server cdn.islamic.network (Quran), and Cloudflare (speed test).

## Project layout
```
firetv-accueil/   Android app (Java, manifest, res), build.ps1, install scripts
  relais/         optional Node.js program on a computer
tele-styles/      the launcher itself: 13-accueil-appletv.html + assets
outils/           fonds.py, draws the wallpapers (Python, Pillow, NumPy)
licences/         licenses of the icons and fonts
```

## License
MIT. Icons and fonts keep their own licenses, see [THIRD-PARTY.md](THIRD-PARTY.md). Not affiliated with Amazon or the brands shown on the tiles. Built with the help of Claude Code.
