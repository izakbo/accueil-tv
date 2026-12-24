// Relais Home Assistant pour le launcher Fire TV.
// Le jeton reste ICI (fichier %USERPROFILE%\.ha\jeton.txt), jamais dans l'APK.
// Le stick ne peut voir et commander QUE les appareils de la liste ci-dessous.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import dgram from 'node:dgram';
import { execFile, spawn } from 'node:child_process';

const HA = process.env.HA_URL || 'http://IP_HOME_ASSISTANT:8123';
const PORT = +(process.env.RELAIS_PORT || 8765);
const CLE = process.env.RELAIS_CLE || 'CHANGEZ_MOI';   // un long mot au hasard, le même que RELAIS_CLE dans 13-accueil-appletv.html
if (CLE === 'CHANGEZ_MOI') { console.error('Choisissez d’abord une clé : variable RELAIS_CLE.'); process.exit(1); }
const STICK = process.env.STICK_IP || 'IP_DE_LA_CLE';          // clé de la première télé (sa télé, ses lampes)
// autres clés  : une IP par ligne dans cles.txt, à côté de ce fichier. Elles ont les lumières de la maison,
// les flèches et le minuteur pour ELLES-MÊMES, mais pas la télé ni les lampes de la première télé.
const AUTRES = () => { try { return fs.readFileSync(new URL('./cles.txt', import.meta.url), 'utf8').split(/\s+/).filter(Boolean); } catch { return []; } };
const jeton = () => (process.env.HA_TOKEN || fs.readFileSync(path.join(process.env.USERPROFILE, '.ha', 'jeton.txt'), 'utf8')).trim();

// id Home Assistant -> nom affiché (lumières et volets seulement : ne mettez ici ni serrure ni porte)
const APPAREILS = {   // EXEMPLES à remplacer
  'light.kitchen': 'Cuisine', 'light.living_room': 'Salon', 'light.bedroom': 'Chambre', 'light.hallway': 'Couloir',
  'cover.living_room': 'Volet salon', 'cover.bedroom': 'Volet chambre',
};
const LUMIERES = Object.keys(APPAREILS).filter(i => i.startsWith('light.'));
// box de la chambre d'amis (cles.txt) : elle ne voit et ne bascule QUE les lampes de sa chambre
const GUEST = { 'light.guest_room': 'Plafonnier', 'light.guest_lamps': 'Lampes', 'light.guest_lamp': 'Lampe 1',
  'light.guest_lamp_2': 'Lampe 2', 'light.guest_lamp_3': 'Lampe 3', 'light.guest_floor_lamp': 'Abat-jour' };
const dans = (liste, k) => Object.hasOwn(liste, k || '');

// Scènes : EXEMPLES à remplacer
const PLAFOND = ['light.ceiling'];
const GAMING = ['light.tv_backlight', 'light.floor_lamp', 'light.led_strip'];
// boutons « Tout éteindre » / « Tout allumer » : uniquement ces lampes + la télé
const BOUTON = ['light.tv_backlight', 'light.floor_lamp'];
const SCENES = {
  gaming: { on: GAMING, onSw: ['switch.lamp'], off: PLAFOND, offSw: [] },
  cinema: { on: ['light.tv_backlight'], onSw: [], off: ['light.floor_lamp', 'light.led_strip'].concat(PLAFOND), offSw: ['switch.lamp'] },
};

const TELE = 'media_player.tv';   // la télé
// réveil de la télé par le réseau (Wake-on-LAN) : adresses MAC de la télé (Wi-Fi et câble), IP IP_DE_LA_TELE
const TELE_MAC = ['AA:BB:CC:DD:EE:01', 'AA:BB:CC:DD:EE:02'];
function reveilTele() {
  const s = dgram.createSocket('udp4');
  s.bind(() => {
    s.setBroadcast(true);
    let n = 0;
    for (const mac of TELE_MAC) {
      const m = Buffer.from(mac.split(':').map(h => parseInt(h, 16)));
      const p = Buffer.concat([Buffer.alloc(6, 0xff), ...Array(16).fill(m)]);
      for (const ip of ['BROADCAST_DU_RESEAU', 'IP_DE_LA_TELE', '255.255.255.255']) for (const port of [9, 7]) { n++; s.send(p, port, ip, () => { if (--n === 0) s.close(); }); }
    }
  });
}
const NAV = { up: 19, down: 20, left: 21, right: 22, ok: 23, back: 4, home: 3, menu: 82 };
// une seule session « adb shell » gardée ouverte : chaque touche part en quelques millisecondes
const coques = {};   // une session par clé
function nav(code, cle = STICK) {
  const adb = process.env.ADB || 'adb', cible = cle + ':5555';
  let coque = coques[cle];
  if (!coque || coque.exitCode !== null) {
    coque = coques[cle] = spawn(adb, ['-s', cible, 'shell'], { stdio: ['pipe', 'ignore', 'ignore'] });
    coque.on('error', () => { delete coques[cle]; }); coque.stdin.on('error', () => { });   // adb absent ou coupé : le relais continue
    coque.on('exit', () => { delete coques[cle]; execFile(adb, ['connect', cible], () => {}); });
  }
  try { coque.stdin.write('input keyevent ' + code + '\n'); return true; } catch { delete coques[cle]; return false; }
}

// télé allumée → on réveille la clé (elle ouvre alors l'Accueil toute seule) ; l'entrée HDMI est choisie par
// l'automatisation Home Assistant « Télé allumée → Fire TV (Accueil) »
let teleAvant = null;
setInterval(async () => {
  try {
    const s = (await ha('/api/states/' + TELE)).state;
    if (teleAvant === 'off' && s === 'on') {
      const adb = process.env.ADB || 'adb', cible = STICK + ':5555';
      execFile(adb, ['connect', cible], () => execFile(adb, ['-s', cible, 'shell', 'input keyevent KEYCODE_WAKEUP; am start -n io.github.izakbo.accueil/.MainActivity'], () => {}));
      console.log(new Date().toLocaleTimeString(), 'télé allumée : réveil de la clé');
    }
    teleAvant = s;
  } catch { }
}, 3000);

async function ha(chemin, opts = {}) {
  const r = await fetch(HA + chemin, { ...opts, headers: { Authorization: 'Bearer ' + jeton(), 'Content-Type': 'application/json' }, signal: AbortSignal.timeout(8000) });
  if (!r.ok) throw new Error('HA ' + r.status);
  return r.json();
}
const entetes = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Methods': 'GET,POST,OPTIONS', 'Access-Control-Allow-Headers': 'X-Cle', 'Access-Control-Max-Age': '600', 'Content-Type': 'application/json; charset=utf-8' };

http.createServer(async (req, res) => {
  const ip = (req.socket.remoteAddress || '').replace('::ffff:', '');
  const ok = (code, obj) => { res.writeHead(code, entetes); res.end(JSON.stringify(obj)); };
  const autre = ip !== STICK && AUTRES().includes(ip);
  if (ip !== STICK && !autre) return ok(403, { erreur: 'refusé' });
  const o = req.headers.origin;   // un site web ouvert dans un navigateur n'a rien à faire ici ; la page de la télé est un fichier local
  if (o && o !== 'null' && !o.startsWith('file://')) return ok(403, { erreur: 'refusé' });
  if (req.method === 'OPTIONS') return ok(204, {});
  if (req.headers['x-cle'] !== CLE) return ok(403, { erreur: 'clé' });   // une page web ne connaît pas la clé, même ouverte sur la télé
  let u; try { u = new URL(req.url, 'http://x'); } catch { return ok(400, { erreur: 'adresse' }); }
  const cle = autre ? ip : STICK;   // la clé qui demande
  if (autre && ['/toutoff', '/toutallume', '/vol', '/scene'].includes(u.pathname)) return ok(403, { erreur: 'réservé à la première télé' });
  try {
    if (u.pathname === '/etat') {
      const tous = await ha('/api/states');
      const etat = {};
      const liste = autre ? GUEST : APPAREILS;
      for (const e of tous) if (dans(liste, e.entity_id)) etat[e.entity_id] = { n: liste[e.entity_id], s: e.state };
      return ok(200, etat);
    }
    if (u.pathname === '/appareils') return ok(200, autre ? GUEST : APPAREILS);
    if (u.pathname === '/toggle') {
      const id = u.searchParams.get('id');
      if (!dans(autre ? GUEST : APPAREILS, id)) return ok(404, { erreur: 'appareil inconnu' });
      await ha('/api/services/' + id.split('.')[0] + '/toggle', { method: 'POST', body: JSON.stringify({ entity_id: id }) });
      return ok(200, { ok: true });
    }
    if (u.pathname === '/scene') {   // « Je pars » / « Bonne nuit » : éteint les lumières de la liste
      const n = u.searchParams.get('n');
      const S = dans(SCENES, n) && SCENES[n];
      if (S) {
        const appel = (dom, svc, ids) => ids.length ? ha('/api/services/' + dom + '/' + svc, { method: 'POST', body: JSON.stringify({ entity_id: ids }) }) : null;
        await Promise.all([appel('light', 'turn_off', S.off), appel('switch', 'turn_off', S.offSw)]);
        await Promise.all([appel('light', 'turn_on', S.on), appel('switch', 'turn_on', S.onSw)]);
        return ok(200, { ok: true });
      }
      if (n !== 'nuit' && n !== 'depart') return ok(404, { erreur: 'scène inconnue' });
      await ha('/api/services/light/turn_off', { method: 'POST', body: JSON.stringify({ entity_id: LUMIERES }) });
      return ok(200, { ok: true });
    }
    if (u.pathname === '/dodo') {    // minuteur de sommeil : endort la clé (et la télé par HDMI-CEC)
      const adb = process.env.ADB || 'adb', cible = cle + ':5555';
      const run = a => new Promise(r => execFile(adb, a, { timeout: 8000 }, e => r(!e)));
      await run(['connect', cible]);
      const fait = await run(['-s', cible, 'shell', 'input', 'keyevent', 'KEYCODE_SLEEP']);
      return ok(fait ? 200 : 502, { ok: fait });
    }
    if (u.pathname === '/toutoff') { // « Tout éteindre » : les lampes de la liste BOUTON, puis la télé
      // photo de l'état des lampes allumées (effet, couleur) pour les rallumer pareil
      const tous = await ha('/api/states');
      const allumees = tous.filter(e => BOUTON.includes(e.entity_id) && e.state === 'on').map(e => e.entity_id);
      if (allumees.length) await ha('/api/services/scene/create', { method: 'POST', body: JSON.stringify({ scene_id: 'gaming_avant', snapshot_entities: allumees }) }).catch(() => {});
      await ha('/api/services/light/turn_off', { method: 'POST', body: JSON.stringify({ entity_id: BOUTON }) });
      await ha('/api/services/media_player/turn_off', { method: 'POST', body: JSON.stringify({ entity_id: TELE }) });
      return ok(200, { ok: true, lumieres: BOUTON.length });
    }
    if (u.pathname === '/toutallume') { // « Tout allumer » : la télé (Wake-on-LAN envoyé par ce PC, celui de HA n'arrive pas) + les lampes comme avant
      reveilTele();
      setTimeout(reveilTele, 1500);
      const photo = await ha('/api/states/scene.gaming_avant').catch(() => null);
      if (photo) await ha('/api/services/scene/turn_on', { method: 'POST', body: JSON.stringify({ entity_id: 'scene.gaming_avant' }) });
      else await ha('/api/services/light/turn_on', { method: 'POST', body: JSON.stringify({ entity_id: BOUTON.filter(i => i !== 'light.tv_backlight'), effect: 'Rainbow' }) });
      return ok(200, { ok: true, photo: !!photo });
    }
    if (u.pathname === '/vol') {     // volume de la télé (par Home Assistant)
      const d = u.searchParams.get('d');
      const svc = d === 'up' ? 'volume_up' : d === 'down' ? 'volume_down' : null;
      if (svc) await ha('/api/services/media_player/' + svc, { method: 'POST', body: JSON.stringify({ entity_id: TELE }) });
      else if (d === 'mute') {
        const e = await ha('/api/states/' + TELE);
        await ha('/api/services/media_player/volume_mute', { method: 'POST', body: JSON.stringify({ entity_id: TELE, is_volume_muted: !e.attributes.is_volume_muted }) });
      } else return ok(404, { erreur: 'inconnu' });
      const e = await ha('/api/states/' + TELE);
      return ok(200, { v: Math.round((e.attributes.volume_level || 0) * 100), m: !!e.attributes.is_volume_muted });
    }
    if (u.pathname === '/nav') {     // flèches / OK / retour sur la clé, quelle que soit l'appli
      const k = dans(NAV, u.searchParams.get('k')) && NAV[u.searchParams.get('k')];
      if (!k) return ok(404, { erreur: 'touche inconnue' });
      return ok(nav(k, cle) ? 200 : 502, { ok: true });
    }
    ok(404, { erreur: 'inconnu' });
  } catch (e) { ok(502, { erreur: 'Home Assistant injoignable' }); }
}).listen(PORT, '0.0.0.0', () => console.log('Relais prêt sur le port ' + PORT));
