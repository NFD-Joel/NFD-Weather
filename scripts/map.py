"""Macht aus den freien Karten von Natural Earth (gemeinfrei) die kleine Datei app/src/main/assets/map.bin.
Aufruf: python3 scripts/map.py <Ordner geojson von github.com/nvkelso/natural-earth-vector>
Aufbau: je Ebene die Zahl der Linien, je Linie die Zahl der Punkte und die Punkte als Abstände (Schritte von 0,002 Grad). Danach die Orte."""
import json, sys
src = sys.argv[1] + '/ne_10m_'
STEP, NEAR = 0.002, 0.006
out = bytearray(b'NFDM1')

def num(n):
    while n > 127: out.append(n & 127 | 128); n >>= 7
    out.append(n)
def signed(n): num(n * 2 if n >= 0 else -n * 2 - 1)

def thin(p):
    """Lässt Punkte weg, die man auf der Karte nicht sieht (Douglas-Peucker)."""
    keep = [False] * len(p); keep[0] = keep[-1] = True; todo = [(0, len(p) - 1)]
    while todo:
        a, b = todo.pop(); (ax, ay), (bx, by) = p[a], p[b]; dx, dy = bx - ax, by - ay; l = dx * dx + dy * dy; best, at = 0, None
        for i in range(a + 1, b):
            x, y = p[i]; t = max(0, min(1, ((x - ax) * dx + (y - ay) * dy) / l)) if l else 0
            d = (x - ax - t * dx) ** 2 + (y - ay - t * dy) ** 2
            if d > best: best, at = d, i
        if best > NEAR ** 2: keep[at] = True; todo += [(a, at), (at, b)]
    return [q for q, k in zip(p, keep) if k]

def layer(name, ok=lambda p: True):
    lines = []
    for f in json.load(open(src + name + '.geojson'))['features']:
        g = f['geometry']
        if not g or not ok(f['properties']): continue
        for l in [g['coordinates']] if g['type'] == 'LineString' else g['coordinates']:
            p = thin([(q[0], q[1]) for q in l if abs(q[1]) < 84])if len(l) > 1 else []
            # Kurze Stücke, damit nur gezeichnet wird, was man sieht
            for i in range(0, len(p) - 1, 120): lines.append([(round(x / STEP), round(y / STEP)) for x, y in p[i:i + 121]])
    lines = [l for l in lines if len(l) > 1 and len(set(l)) > 1]
    num(len(lines))
    for l in lines:
        num(len(l)); px = py = 0
        for x, y in l: signed(x - px); signed(y - py); px, py = x, y
    print(name, len(lines), sum(map(len, lines)), len(out))

layer('coastline'); layer('admin_0_boundary_lines_land'); layer('admin_1_states_provinces_lines'); layer('rivers_lake_centerlines', lambda p: (p.get('scalerank') or 9) <= 7)
towns = sorted((f for f in json.load(open(src + 'populated_places_simple.geojson'))['features'] if abs(f['geometry']['coordinates'][1]) < 84), key=lambda f: (f['properties']['scalerank'], -f['properties']['pop_max']))
num(len(towns))
for f in towns:
    x, y = f['geometry']['coordinates']; n = f['properties']['name'].encode()
    signed(round(x / STEP)); signed(round(y / STEP)); num(f['properties']['scalerank']); num(len(n)); out += n
open('app/src/main/assets/map.bin', 'wb').write(out); print(len(towns), 'Orte,', len(out), 'Bytes')
