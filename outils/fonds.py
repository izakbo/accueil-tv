"""fonds.py <dossier assets> : dessine les 8 paysages et les 3 fonds sombres du launcher (aucune photo). Besoin : Pillow, numpy."""
import sys, pathlib, numpy as np
from PIL import Image, ImageFilter
W, H = 3840, 2160
def hexa(c): return np.array([int(c[i:i+2], 16) for i in (1, 3, 5)], float)
def degrade(cs, h):   # couleurs du haut vers le bas
    p = np.linspace(0, len(cs)-1, h); C = np.array([hexa(c) for c in cs]); i = np.minimum(p.astype(int), len(cs)-2); f = (p-i)[:, None]; f = f*f*(3-2*f); return C[i]*(1-f)+C[i+1]*f
def crete(g, base, amp, rude, doux):   # ligne de crête : bruit à plusieurs échelles
    x = np.linspace(0, 1, W); y = np.zeros(W); a, n = 1., 3
    while n < 700 and a > .002: k = g.uniform(-1, 1, n+2); y += a*np.interp(x*n, np.arange(n+2), k) if not doux else a*lisse(x*n, k); a *= rude; n *= 2
    return base-amp*(y-y.min())/(np.ptp(y)+1e-9)
def lisse(p, k): i = p.astype(int); f = p-i; f = f*f*(3-2*f); return k[i]*(1-f)+k[i+1]*f
# nom : graine, ciel, (x, y, rayon, couleur) de l'astre, couleur lointaine, couleur proche, rudesse, doux, eau, étoiles
F = {'aube': (4, ['#2b3a67', '#8d6a9f', '#f2a07b', '#ffd9a0'], (.68, .52, .035, '#fff3d6'), '#d79a8b', '#1d1b33', .52, 0, 0, 0), 'crete': (11, ['#1f4e8c', '#5d9bd1', '#cfe6f2'], (.25, .2, .03, '#ffffff'), '#a9c6da', '#17324a', .56, 0, 0, 0),
     'brume': (23, ['#6f8fa6', '#a9bfca', '#e4e3da'], None, '#c7d2d3', '#243b3a', .42, 1, 0, 0), 'lac': (31, ['#17325c', '#4f7fae', '#f0c9a4'], (.5, .43, .028, '#fff2dc'), '#9fb2c4', '#14243a', .53, 0, 1, 0),
     'dunes': (42, ['#4a2c5e', '#c8643c', '#f7b267'], (.3, .45, .045, '#fff0c9'), '#e0935a', '#4a1f1c', .3, 1, 0, 0), 'foret': (57, ['#3b6b7a', '#8fb8a8', '#e9ecc9'], (.75, .3, .03, '#fffbe0'), '#9dbfae', '#12302a', .48, 1, 0, 0),
     'nuit': (68, ['#050914', '#0f1c3f', '#2a3f73'], (.78, .22, .022, '#f4f1e2'), '#2f4474', '#060a18', .54, 0, 0, 1), 'cotes': (75, ['#22304f', '#59668f', '#d98f8a'], (.4, .47, .03, '#ffe6d5'), '#8d7f9c', '#141a30', .5, 0, 1, 1)}
def paysage(n):
    seed, ciel, astre, loin, pres, rude, doux, eau, etoiles = F[n]; g = np.random.default_rng(seed); im = np.repeat(degrade(ciel, H)[:, None, :], W, 1); Y = np.arange(H)[:, None]; X = np.arange(W)[None, :]
    if etoiles:
        for _ in range(900): x, y = g.integers(0, W-3), int(g.uniform(0, .55)**1.3*H); r = g.integers(1, 4); im[y:y+r, x:x+r] = im[y:y+r, x:x+r]*.3+255*.7*g.uniform(.4, 1)
    if astre:
        ax, ay, ar, ac = astre; d = np.hypot(X-ax*W, Y-ay*H)/H; c = hexa(ac)
        for r, f in ((.55, .28), (.2, .3)): im += (c-im)*(f*np.exp(-(d/r)**2))[..., None]
        im += (c-im)*np.clip((ar-d)*H/3, 0, 1)[..., None]
    A, B, N = hexa(loin), hexa(pres), 6; mer = .66*H
    for k in range(N):
        t = k/(N-1); base = (.6+(.08 if eau else .42)*t)*H; y = crete(g, base, (.2 if not doux else .13)*H*(1-.35*t), rude, doux); col = A*(1-t)+B*t; m = np.clip(Y-y[None, :], 0, 1)
        voile = np.clip((Y-y[None, :])/(.3*H), 0, 1)*(1-t)*.55; c = col[None, None, :]*(1-voile[..., None])+hexa(ciel[-1])*voile[..., None]; im = im*(1-m[..., None])+c*m[..., None]
        if eau and k == 2: break
    if eau:
        l = int(mer); h = H-l; r = im[l-1::-1][np.minimum((np.arange(h)*1.25).astype(int), l-1)]; o = (6*np.sin(np.arange(h)**.8*1.1)*np.linspace(.2, 3, h)).astype(int)
        for i in range(h): r[i] = np.roll(r[i], o[i], 0)
        s = np.linspace(.12, .62, h)[:, None, None]; im[l:] = r*(1-s)+hexa(pres)*s
    im += g.normal(0, 1.3, (H, W, 1)); return Image.fromarray(np.clip(im, 0, 255).astype('uint8'))
def enreg(i, p, taille, q=86): p.parent.mkdir(parents=True, exist_ok=True); (i if i.size == taille else i.resize(taille, Image.LANCZOS)).save(p, quality=q, optimize=True)
def un(n):
    A = pathlib.Path(sys.argv[1])
    if n in F:
        i = paysage(n); enreg(i, A/f'fond4k/{n}.jpg', (W, H)); enreg(i, A/f'fond1080/{n}.jpg', (1920, 1080)); enreg(i, A/f'fond4k/bord/{n}.jpg', (640, 360)); enreg(i.resize((960, 540), Image.LANCZOS).filter(ImageFilter.GaussianBlur(14)), A/f'fond4k/flou/{n}.jpg', (960, 540))
    else:
        cs = {'a': ['#0b1a33', '#132c52', '#0a1224'], 'b': ['#1b1230', '#33205a', '#100a1e'], 'c': ['#101214', '#24282d', '#0b0c0e']}[n]; im = np.repeat(degrade(cs, H)[:, None, :], W, 1)+np.random.default_rng(1).normal(0, 1.1, (H, W, 1)); i = Image.fromarray(np.clip(im, 0, 255).astype('uint8'))
        enreg(i, A/f'fondsombre/4k/{n}.jpg', (W, H), 80); enreg(i, A/f'fondsombre/{n}.jpg', (1920, 1080), 80); enreg(i.filter(ImageFilter.GaussianBlur(4)), A/f'fondsombre/{n}-flou.jpg', (960, 540), 80)
if __name__ == '__main__':
    from concurrent.futures import ProcessPoolExecutor
    with ProcessPoolExecutor(3) as ex: list(ex.map(un, sys.argv[2:] or [*F, 'a', 'b', 'c']))
