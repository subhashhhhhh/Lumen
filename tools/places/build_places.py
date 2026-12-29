"""Trim GeoNames cities to: lat, lon, name, region index, country code, and for a suburb the row of
the city it belongs to. Regions deduped into a header table."""
import math, sys, unicodedata


# Where long vowels are part of the everyday spelling: Rīga, Taupō. Elsewhere they're a scholar's:
# people write Patiala and Osaka, not Patiāla and Ōsaka.
MACRONS = {'LV', 'LT', 'NZ'}


def everyday(name, cc):
    if cc in MACRONS: return name
    plain = ''.join(c for c in unicodedata.normalize('NFD', name) if c not in '\u0304\u0331')
    return unicodedata.normalize('NFC', plain)


def cities(places):
    """For each (lat, lon, region, population, is district), the row of the city around it, or None.

    A bigger city reaches further (Paris takes in Versailles). Only within one region, only places
    much smaller than the city, and never a big city of its own (Thane beside Mumbai stays Thane).
    A district GeoNames lists as part of a city always joins the nearest one that reaches it.
    """
    def reach(pop): return 30 if pop >= 1_000_000 else 18 if pop >= 300_000 else 10 if pop >= 100_000 else 0
    cells, city = {}, [None] * len(places)
    order = sorted(range(len(places)), key=lambda i: (places[i][4], -places[i][3]))
    for i in order:
        lat, lon, region, pop, district = places[i]
        best = None
        for a in (-1, 0, 1):
            for b in (-1, 0, 1):
                for j in cells.get((math.floor(lat * 2) + a, math.floor(lon) + b), ()):
                    la, lo, r, p, _ = places[j]
                    if r != region or not (district or pop * 4 < p): continue
                    km = 111.2 * math.hypot(la - lat, (lo - lon) * math.cos(math.radians(lat)))
                    # A town of some size joins only right beside the centre: Secunderabad is
                    # Hyderabad, but Noida isn't Ghaziabad nor Haarlem Amsterdam.
                    if not district and pop >= (500_000 if km <= reach(p) / 3 else 100_000): continue
                    # The city whose reach covers it best, not simply the biggest one around.
                    if km <= reach(p) and (best is None or km / reach(p) < best[0]): best = (km / reach(p), j)
        if best: city[i] = best[1]
        elif reach(pop) and not district: cells.setdefault((math.floor(lat * 2), math.floor(lon)), []).append(i)
    return city


if __name__ == '__main__':
    src, out = sys.argv[1], sys.argv[2]
    adm = {}
    for l in open('admin1CodesASCII.txt', encoding='utf-8'):
        c = l.rstrip('\n').split('\t'); adm[c[0]] = c[1]
    regions, region_idx, rows, places = [], {}, [], []
    for l in open(src, encoding='utf-8'):
        c = l.rstrip('\n').split('\t')
        lat, lon, cc, a1 = float(c[4]), float(c[5]), c[8], c[10]
        name = everyday(c[1], cc)
        region = everyday(adm.get(f"{cc}.{a1}", ''), cc)
        if region not in region_idx:
            region_idx[region] = len(regions); regions.append(region)
        rows.append(f"{lat:.4f}\t{lon:.4f}\t{name}\t{region_idx[region]}\t{cc}")
        places.append((lat, lon, (cc, a1), int(c[14] or 0), c[7] == 'PPLX'))
    rows = [r if c is None else f"{r}\t{c}" for r, c in zip(rows, cities(places))]
    with open(out, 'w', encoding='utf-8') as f:
        f.write(f"{len(regions)}\t{len(rows)}\n")
        f.write('\n'.join(regions) + '\n')
        f.write('\n'.join(rows) + '\n')
