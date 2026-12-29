"""The globe Places draws itself, offline.

globe.bin, globe-detail.bin: the world from Natural Earth (public domain), 1:110m for the whole globe
and 1:50m for up close, from the world-atlas TopoJSON. Ready to draw: land as triangles, cut into
squares of a few degrees so they follow the ball's curve and those out of view can be skipped; borders
and coasts as short lines, each once. Big-endian shorts, positions in hundredths of a degree:
  squares: how many; each its point count, lon, lat pairs, index count, triangles' indices
  lines:   how many; each its point count, lon, lat pairs

globe-names.tsv: what to write on it, the most important first. Countries (C, ISO code, lat, lon,
size: the app writes the name in the phone's language) and big cities (T, name, lat, lon,
population), from GeoNames (CC BY 4.0).

Run in a folder with countries-110m.json, countries-50m.json, countryInfo.txt and cities5000.txt.
Needs shapely 2.1 or later."""
import json, math, struct, sys
import shapely
import shapely.affinity
from shapely.geometry import Polygon, box
from shapely.ops import unary_union
from build_places import everyday

out = sys.argv[1]


def outlines(path):
    """Every country's outer rings, [(ISO number, points)], and every border and coast once."""
    world = json.load(open(path))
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
        points = []
        for i in indices:
            part = arcs[i] if i >= 0 else arcs[~i][::-1]
            points += part if not points else part[1:]
        # Points that fall together at a hundredth of a degree.
        return [p for i, p in enumerate(points) if i == 0 or p != points[i - 1]]

    rings = []
    for country in world['objects']['countries']['geometries']:
        parts = {'Polygon': [country.get('arcs')], 'MultiPolygon': country.get('arcs')}.get(country.get('type'), [])
        # The first ring is the outside; only Antarctica's coast may be another, the first its line at the pole.
        rings += [(country.get('id'), ring(r)) for p in parts for r in (p if country.get('id') == '010' else p[:1])]
    return [(c, r) for c, r in rings if len(r) > 3], arcs


def shape(ring):
    """A ring as a flat shape between -180 and 180. One across the date line (Russia, Fiji) is followed
    past it, then cut there; one around a pole (Antarctica) is closed along it."""
    points, turn = [], 0
    for x, y in ring:
        x, y = x / 100, y / 100
        # Along the pole itself is the flat map's bottom edge, not a step over the date line.
        if points and not (abs(y) > 89.9 and abs(points[-1][1]) > 89.9):
            if x + turn - points[-1][0] > 180: turn -= 360
            elif x + turn - points[-1][0] < -180: turn += 360
        points.append((x + turn, y))
    if abs(points[-1][0] - points[0][0]) > 180:
        pole = math.copysign(90, points[0][1])
        points += [(points[-1][0], pole), (points[0][0], pole)]
    whole = shapely.make_valid(Polygon(points))
    parts = [shapely.affinity.translate(whole.intersection(box(-180 + t, -90, 180 + t, 90)), -t) for t in (-360, 0, 360)]
    return unary_union([p for p in parts if not p.is_empty])


def triangles(rings, square):
    """All land, borders gone, as [(points, indices)], one for each [square] degrees with land in it."""
    land = unary_union([shape(r) for _, r in rings])
    cells = []
    for lon in range(-180, 180, square):
        # A strip of the world first: cutting all of it for every square takes minutes.
        strip = shapely.make_valid(shapely.clip_by_rect(land, lon, -90, lon + square, 90))
        for lat in range(-90, 90, square):
            here = box(lon, lat, lon + square, lat + square)
            if not strip.intersects(here): continue
            points, at, indices = [], {}, []
            for part in shapely.get_parts(shapely.constrained_delaunay_triangles(strip.intersection(here))):
                if part.geom_type != 'Polygon': continue
                corners = []
                for x, y in part.exterior.coords[:3]:
                    p = (round(x * 100), round(y * 100))
                    if p not in at: at[p] = len(points); points.append(p)
                    corners.append(at[p])
                if len(set(corners)) == 3: indices += corners
            if indices: cells.append((points, indices))
    return cells


def lines(arcs, longest):
    """Short enough each to be in view or not; none along the map's own edges, which nobody sees on a ball."""
    out = []
    for arc in arcs:
        run = []
        for p in arc:
            if run and p == run[-1]: continue
            edge = run and (abs(p[0]) == abs(run[-1][0]) == 18000 or p[1] <= -8990 and run[-1][1] <= -8990)
            if edge or len(run) == longest:
                if len(run) > 1: out.append(run)
                run = [] if edge else [run[-1]]
            run.append(p)
        if len(run) > 1: out.append(run)
    return out


def write(rings, arcs, square, name):
    cells, borders = triangles(rings, square), lines(arcs, 24)
    with open(f'{out}/{name}', 'wb') as f:
        f.write(struct.pack('>h', len(cells)))
        for points, indices in cells:
            f.write(struct.pack('>h', len(points)))
            for p in points: f.write(struct.pack('>hh', *p))
            f.write(struct.pack('>h', len(indices)))
            f.write(struct.pack(f'>{len(indices)}h', *indices))
        f.write(struct.pack('>h', len(borders)))
        for r in borders:
            f.write(struct.pack('>h', len(r)))
            for p in r: f.write(struct.pack('>hh', *p))
    print(name, len(cells), 'squares', sum(len(p) for p, _ in cells), 'points', sum(len(i) for _, i in cells) // 3, 'triangles', len(borders), 'lines', sum(map(len, borders)), 'points')


def middle(ring):
    """A ring's area (square degrees, evened out by latitude) and its centre."""
    area = x = y = 0
    for (x0, y0), (x1, y1) in zip(ring, ring[1:]):
        cross = x0 * y1 - x1 * y0
        area += cross; x += (x0 + x1) * cross; y += (y0 + y1) * cross
    if not area: return 0, 0, 0
    lon, lat = x / (3 * area) / 100, y / (3 * area) / 100
    return abs(area) / 2e4 * math.cos(math.radians(lat)), lat, lon


fine, arcs = outlines('countries-50m.json')
write(*outlines('countries-110m.json'), 6, 'globe.bin')
write(fine, arcs, 4, 'globe-detail.bin')

codes = {}
for line in open('countryInfo.txt', encoding='utf-8'):
    c = line.split('\t')
    if not line.startswith('#') and len(c) > 2: codes[c[2].zfill(3)] = c[0]
largest = {}
for number, r in fine:
    code = codes.get(str(number).zfill(3)) if number else None
    if code: largest[code] = max(largest.get(code, (0, 0, 0)), middle(r))
# Across the date line, or a middle that isn't where people would look for the name.
for code, (lat, lon) in {'RU': (62, 97), 'US': (39.5, -98.5), 'CA': (58, -106), 'FJ': (-17.8, 178), 'NZ': (-41.5, 172.8), 'NO': (62, 9.5)}.items():
    largest[code] = (largest[code][0], lat, lon)
with open(f'{out}/globe-names.tsv', 'w', encoding='utf-8') as f:
    for code, (size, lat, lon) in sorted(largest.items(), key=lambda c: -c[1][0]):
        f.write(f'C\t{code}\t{lat:.2f}\t{lon:.2f}\t{size:.2f}\n')
    cities = []
    for line in open('cities5000.txt', encoding='utf-8'):
        c = line.rstrip('\n').split('\t')
        # Not a city's own districts.
        if int(c[14] or 0) >= 150_000 and c[7] != 'PPLX': cities.append((int(c[14]), everyday(c[1], c[8]), float(c[4]), float(c[5])))
    for people, name, lat, lon in sorted(cities, reverse=True): f.write(f'T\t{name}\t{lat:.2f}\t{lon:.2f}\t{people}\n')
print(len(largest), 'countries,', len(cities), 'cities')
