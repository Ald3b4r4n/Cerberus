"""Gera o emblema vetorial e todos os ícones do Cerberus a partir de art/fonte/emblema.png.

Dependências: pip install pillow numpy scipy potracer
Uso (na raiz do projeto): python art/gerar_icones.py
"""
from pathlib import Path

import numpy as np
import potrace
from PIL import Image, ImageDraw
from scipy import ndimage as nd

ROOT = Path(__file__).resolve().parent.parent
ART = ROOT / "art"
SCALE = 4          # ampliação antes de vetorizar, para curvas limpas
VERNIZ = (20, 16, 14)
TERRACOTA = (224, 112, 58)
CREME = (243, 227, 204)
AMBAR = (255, 196, 92)


def load_mask():
    img = Image.open(ART / "fonte" / "emblema.png").convert("RGB")
    img = img.resize((img.width * SCALE, img.height * SCALE), Image.LANCZOS)
    red = np.asarray(img)[..., 0].astype(float)
    red = nd.gaussian_filter(red, SCALE * 0.45)
    # Simetria exata: média entre a imagem e o próprio espelho.
    red = (red + red[:, ::-1]) / 2
    return red > 118


def trace(mask):
    """Vetoriza a máscara (o potracer traça o que é falso); devolve uma lista de curvas (segmentos C/L)."""
    path = potrace.Bitmap(~mask).trace(turdsize=60, alphamax=1.0, opttolerance=0.5)
    curves = []
    for c in path:
        segs, start = [], (c.start_point.x, c.start_point.y)
        for s in c.segments:
            if s.is_corner:
                segs.append(("L", (s.c.x, s.c.y)))
                segs.append(("L", (s.end_point.x, s.end_point.y)))
            else:
                segs.append(("C", (s.c1.x, s.c1.y), (s.c2.x, s.c2.y), (s.end_point.x, s.end_point.y)))
        curves.append((start, segs))
    return curves


def split_parts(mask):
    """Separa o emblema em cabeças, corpo e olhos pelas regiões conexas."""
    h, w = mask.shape
    parts = {k: np.zeros_like(mask) for k in ("left", "center", "right", "body", "eyesLeft", "eyesCenter", "eyesRight")}
    lab, _ = nd.label(mask)
    for i, s in enumerate(nd.find_objects(lab), 1):
        region = lab[s] == i
        if region.sum() < 120 * SCALE:
            continue
        cx = (s[1].start + s[1].stop) / 2 / w
        top, bottom = s[0].start / h, s[0].stop / h
        if bottom > 0.7:
            key = "body"
        elif cx < 0.4:
            key = "left"
        elif cx > 0.6:
            key = "right"
        else:
            key = "center"
        parts[key][s] |= region
    lab, _ = nd.label(~mask)
    for i, s in enumerate(nd.find_objects(lab), 1):
        region = lab[s] == i
        cx, cy = (s[1].start + s[1].stop) / 2 / w, (s[0].start + s[0].stop) / 2 / h
        if region.sum() > 0.01 * h * w or region.sum() < 120 * SCALE or cy > 0.42:
            continue  # fundo, ruído ou focinho
        key = "eyesLeft" if cx < 0.38 else "eyesRight" if cx > 0.62 else "eyesCenter"
        parts[key][s] |= region
    return parts


def path_data(curves, tf):
    out = []
    for start, segs in curves:
        out.append("M%s" % fmt(tf(start)))
        for seg in segs:
            out.append(seg[0] + " ".join(fmt(tf(p)) for p in seg[1:]))
        out.append("Z")
    return "".join(out)


def fmt(p):
    return "%s,%s" % tuple(("%.1f" % v).rstrip("0").rstrip(".") for v in p)


def flatten(curves, tf, steps=14):
    polys = []
    for start, segs in curves:
        pts, cur = [tf(start)], start
        for seg in segs:
            if seg[0] == "L":
                pts.append(tf(seg[1]))
            else:
                _, a, b, c = seg
                for k in range(1, steps + 1):
                    t = k / steps
                    u = 1 - t
                    pts.append(tf(tuple(u**3 * cur[d] + 3 * u * u * t * a[d] + 3 * u * t * t * b[d] + t**3 * c[d] for d in (0, 1))))
            cur = seg[-1]
        polys.append(pts)
    return polys


def fill(img, curves, tf, color):
    """Preenche com regra par-ímpar (os furos continuam furos)."""
    acc = np.zeros((img.height, img.width), bool)
    for poly in flatten(curves, tf):
        layer = Image.new("1", img.size)
        ImageDraw.Draw(layer).polygon(poly, fill=1)
        acc ^= np.asarray(layer)
    img.paste(color, (0, 0), Image.fromarray((acc * 255).astype("uint8")))


class Emblem:
    def __init__(self):
        mask = load_mask()
        self.parts = {k: trace(v) for k, v in split_parts(mask).items()}
        ys, xs = np.where(mask)
        self.x0, self.x1, self.y0, self.y1 = xs.min(), xs.max(), ys.min(), ys.max()
        self.w, self.h = self.x1 - self.x0, self.y1 - self.y0

    def fit(self, size, coverage, dy=0.0):
        """Transforma para um quadro size×size, com o emblema ocupando `coverage` da largura."""
        k = size * coverage / self.w
        ox = (size - self.w * k) / 2
        oy = (size - self.h * k) / 2 + dy * size
        return lambda p: ((p[0] - self.x0) * k + ox, (p[1] - self.y0) * k + oy)

    def draw(self, img, coverage, body, eyes, dy=0.0):
        tf = self.fit(img.width, coverage, dy)
        for k in ("body", "left", "right", "center"):
            fill(img, self.parts[k], tf, body)
        if eyes:
            for k in ("eyesLeft", "eyesCenter", "eyesRight"):
                fill(img, self.parts[k], tf, eyes)


def tile(emblem, size, bg, body, eyes, coverage, radius=0.225, dy=0.0):
    ss = 4 if size >= 128 else 8
    big = Image.new("RGBA", (size * ss, size * ss), (0, 0, 0, 0))
    if bg:
        ImageDraw.Draw(big).rounded_rectangle((0, 0, size * ss - 1, size * ss - 1), radius * size * ss, fill=bg + (255,))
    emblem.draw(big, coverage, body + (255,), eyes + (255,) if eyes else None, dy)
    return big.resize((size, size), Image.LANCZOS)


def small_tile(emblem, size, bg, body, eyes, radius=0.225):
    """16 a 24 px: só a cabeça central, para continuar legível."""
    ss = 8
    big = Image.new("RGBA", (size * ss, size * ss), (0, 0, 0, 0))
    if bg:
        ImageDraw.Draw(big).rounded_rectangle((0, 0, size * ss - 1, size * ss - 1), radius * size * ss, fill=bg + (255,))
    tf0 = lambda p: p
    pts = [p for poly in flatten(emblem.parts["center"], tf0) for p in poly]
    x0, x1 = min(p[0] for p in pts), max(p[0] for p in pts)
    y0, y1 = min(p[1] for p in pts), max(p[1] for p in pts)
    k = size * ss * 0.86 / (y1 - y0)
    ox, oy = (size * ss - (x1 - x0) * k) / 2, (size * ss - (y1 - y0) * k) / 2
    tf = lambda p: ((p[0] - x0) * k + ox, (p[1] - y0) * k + oy)
    fill(big, emblem.parts["center"], tf, body + (255,))
    fill(big, emblem.parts["eyesCenter"], tf, eyes + (255,))
    return big.resize((size, size), Image.LANCZOS)


def hexa(c):
    return "#%02X%02X%02X" % c


def write(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8", newline="\n")


def main():
    e = Emblem()
    body_keys, eye_keys = ("body", "left", "right", "center"), ("eyesLeft", "eyesCenter", "eyesRight")

    # SVG do ícone e do emblema solto
    tf = e.fit(1000, 0.80)
    svg = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1000 1000" role="img" aria-label="Cerberus">',
           '<rect width="1000" height="1000" rx="225" fill="%s"/>' % hexa(TERRACOTA)]
    svg += ['<path fill="%s" fill-rule="evenodd" d="%s"/>' % (hexa(VERNIZ), path_data(e.parts[k], tf)) for k in body_keys]
    svg += ['<path fill="%s" d="%s"/>' % (hexa(CREME), path_data(e.parts[k], tf)) for k in eye_keys]
    write(ART / "cerberus.svg", "\n".join(svg + ["</svg>", ""]))

    # PNG e ICO
    full = lambda s: tile(e, s, TERRACOTA, VERNIZ, CREME, 0.80 if s >= 48 else 0.90)
    full(1024).save(ART / "cerberus.png", optimize=True)
    sizes = [16, 20, 24, 32, 40, 48, 64, 128, 256]
    imgs = [small_tile(e, s, TERRACOTA, VERNIZ, CREME) if s <= 24 else full(s) for s in sizes]
    imgs[-1].save(ART / "cerberus.ico", append_images=imgs[:-1], sizes=[(s, s) for s in sizes])

    # Desktop: ícone da janela e da bandeja
    res = ROOT / "desktop/src/main/resources/icones"
    res.mkdir(parents=True, exist_ok=True)
    full(256).save(res / "janela.png", optimize=True)
    small_tile(e, 32, TERRACOTA, VERNIZ, CREME).save(res / "bandeja.png", optimize=True)

    # Android: ícone adaptativo (108 dp, área segura de 66 dp) e monocromático
    drawable = ROOT / "android/src/main/res/drawable"
    tf = e.fit(108, 0.575)
    head = '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp" android:height="108dp"\n    android:viewportWidth="108" android:viewportHeight="108">\n'
    p = lambda k, c: '    <path android:fillType="evenOdd" android:fillColor="%s"\n        android:pathData="%s" />\n' % (c, path_data(e.parts[k], lambda q: tuple(v for v in tf(q))))
    write(drawable / "ic_launcher_foreground.xml", head + "".join(p(k, hexa(VERNIZ)) for k in body_keys) + "".join(p(k, hexa(CREME)) for k in eye_keys) + "</vector>\n")
    write(drawable / "ic_launcher_monochrome.xml", head + "".join(p(k, "#FFFFFF") for k in body_keys) + "</vector>\n")
    # Notificação: só a cabeça central, branca, 24 dp
    pts = [q for poly in flatten(e.parts["center"], lambda q: q) for q in poly]
    x0, x1 = min(q[0] for q in pts), max(q[0] for q in pts)
    y0, y1 = min(q[1] for q in pts), max(q[1] for q in pts)
    k = 21 / (y1 - y0)
    tn = lambda q: ((q[0] - x0) * k + (24 - (x1 - x0) * k) / 2, (q[1] - y0) * k + 1.5)
    write(drawable / "ic_notificacao.xml", head.replace("108", "24") + '    <path android:fillType="evenOdd" android:fillColor="#FFFFFF"\n        android:pathData="%s" />\n</vector>\n' % path_data(e.parts["center"], tn))

    # Traçados para a interface (largura 1000)
    k = 1000 / e.w
    tu = lambda q: ((q[0] - e.x0) * k, (q[1] - e.y0) * k)
    names = dict(left="LEFT_HEAD", center="CENTER_HEAD", right="RIGHT_HEAD", body="BODY",
                 eyesLeft="LEFT_EYE", eyesCenter="CENTER_EYES", eyesRight="RIGHT_EYE")
    kt = ["package cerberus.ui.emblem", "", "/** Gerado por art/gerar_icones.py. Não editar à mão. */", "internal object EmblemPaths {",
          "    const val WIDTH = 1000f", "    const val HEIGHT = %.1ff" % (e.h * k), ""]
    kt += ['    const val %s = "%s"' % (names[n], path_data(e.parts[n], tu)) for n in names]
    write(ROOT / "ui/src/commonMain/kotlin/cerberus/ui/emblem/EmblemPaths.kt", "\n".join(kt + ["}", ""]))


if __name__ == "__main__":
    main()
