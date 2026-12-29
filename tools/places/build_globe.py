"""World outlines for the globe Places draws itself: Natural Earth 1:110m countries (public domain),
from the world-atlas TopoJSON (https://unpkg.com/world-atlas@2/countries-110m.json).

Output, big-endian shorts: how many outlines, then for each its point count and lon, lat pairs in
hundredths of a degree."""
import json, struct, sys

world = json.load(open(sys.argv[1]))
sx, sy = world['transform']['scale']
tx, ty = world['transform']['translate']
arcs = []
for arc in world['arcs']:
    x = y = 0
    points = []
    for dx, dy in arc:
        x += dx; y += dy
        points.append((round((x * sx + tx) * 100), round((y * sy + ty) * 100)))
    arcs.append(points)


def ring(indices):
    out = []
    for i in indices:
        part = arcs[i] if i >= 0 else arcs[~i][::-1]
        out += part if not out else part[1:]
    return out


rings = []
for country in world['objects']['countries']['geometries']:
    if country.get('type') == 'Polygon': rings.append(ring(country['arcs'][0]))
    elif country.get('type') == 'MultiPolygon': rings += [ring(p[0]) for p in country['arcs']]
with open(sys.argv[2], 'wb') as f:
    f.write(struct.pack('>h', len(rings)))
    for r in rings:
        f.write(struct.pack('>h', len(r)))
        for p in r: f.write(struct.pack('>hh', *p))
