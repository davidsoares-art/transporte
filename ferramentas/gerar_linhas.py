#!/usr/bin/env python3
"""Gera app/src/main/assets/linhas.json: as linhas da região, com os seus sentidos e paragens.

Serve para procurar uma linha pelo nome, o que a API do Transitous não faz. Os horários não vão
aqui: a app pede-os sempre ao Transitous. Voltar a correr quando os operadores mudarem a rede:

    python3 ferramentas/gerar_linhas.py
"""
import collections
import datetime
import json
import pathlib
import urllib.parse
import urllib.request

API = "https://api.transitous.org/api/experimental/map"
CONTACT = "https://github.com/davidsoares-art/transporte"
# O serviço recusa zonas com demasiados percursos, por isso a região de Region.kt vai às fatias.
SOUTH, WEST, NORTH, EAST = 38.35, -9.55, 39.10, -8.60
LATS = [SOUTH, 38.60, 38.72, 38.80, NORTH]
LONS = [WEST, -9.20, EAST]
# Iguais a Region.kt e a transitModeOf() em Models.kt.
FEEDS = {
    "pt-Carris", "pt-Carris-Metropolitana", "pt-Metro-Lisboa", "pt-Comboios-de-Portugal(CP)",
    "pt-Fergatus", "pt-Fertagus", "pt-Metro-Transportes-do-Sul", "pt-Transtejo-Soflusa",
}
MODES = {
    "BUS": "BUS", "TRAM": "TRAM", "FUNICULAR": "TRAM", "CABLE_CAR": "TRAM", "SUBWAY": "SUBWAY",
    "METRO": "SUBWAY", "FERRY": "FERRY", "RAIL": "RAIL", "SUBURBAN": "RAIL", "REGIONAL_RAIL": "RAIL",
}
OUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/linhas.json"


def fetch(path, **query):
    request = urllib.request.Request(f"{API}/{path}?{urllib.parse.urlencode(query)}", headers={"User-Agent": f"TransportesLisboa ({CONTACT})"})
    with urllib.request.urlopen(request, timeout=120) as response:
        return json.load(response)


def join(pieces):
    """Junta os bocados de um percurso que cada fatia do mapa devolveu; nulo se não encaixarem."""
    pieces = [list(p) for p in pieces]
    while len(pieces) > 1:
        fit = [(a, b) for a in pieces for b in pieces if a is not b and a[-1] == b[0]]
        if not fit:
            return None
        a, b = fit[0]
        pieces = [p for p in pieces if p is not a and p is not b] + [a + b[1:]]
    return pieces[0]


def in_order(short, long):
    """Que parte de [short] aparece em [long] pela mesma ordem."""
    row = [0] * (len(long) + 1)
    for a in short:
        previous = 0
        for i, b in enumerate(long, 1):
            previous, row[i] = row[i], previous + 1 if a == b else max(row[i], row[i - 1])
    return row[-1] / len(short)


def remember(data, route, stops, segments):
    """Regista as paragens e os troços de [route] e devolve o percurso tal como veio."""
    path = []
    for segment in route["segments"]:
        edge = []
        for i in (segment["from"], segment["to"]):
            s = data["stops"][i]
            stops[s["stopId"]] = [s["name"], round(s["lat"], 5), round(s["lon"], 5), s.get("parentId")]
            edge.append(s["stopId"])
        segments[route["routeIdx"]][tuple(edge)] = None
        path += edge if not path else edge[1:]
    return path


def main():
    routes, segments, stops = {}, collections.defaultdict(dict), {}
    for south, north in zip(LATS, LATS[1:]):
        for west, east in zip(LONS, LONS[1:]):
            data = fetch("routes", min=f"{south},{west}", max=f"{north},{east}", zoom=14)
            for route in data["routes"]:
                if route["mode"] in MODES and route["segments"]:
                    routes[route["routeIdx"]] = route
                    remember(data, route, stops, segments)

    patterns = collections.defaultdict(collections.Counter)
    info, asked = {}, 0
    for idx, route in routes.items():
        feed = collections.Counter(s.split("_")[0] for edge in segments[idx] for s in edge).most_common(1)[0][0]
        if feed not in FEEDS:
            continue
        path = join(segments[idx])
        if path is None or len(path) != route["numStops"]:
            # Faltam paragens fora das fatias, ou o percurso passa duas vezes no mesmo sítio.
            data, asked = fetch("route-details", routeIdx=idx), asked + 1
            route = data["routes"][0]
            path = remember(data, route, stops, collections.defaultdict(dict))
        mode = MODES[route["mode"]]
        ends = (stops[path[0]][0], stops[path[-1]][0])
        for line in route["transitRoutes"]:
            # Igual a lineName() em TransitousApi.kt.
            long_name = line.get("longName", "")
            name = (long_name if mode == "SUBWAY" else "") or line.get("shortName") or long_name
            key = (feed, mode, name)
            if feed.startswith("pt-Comboios"):
                # Na CP o nome é só a categoria ("U", "R"): o que distingue as linhas são as pontas.
                long_name = " – ".join(sorted(ends))
                key += (long_name,)
            info.setdefault(key, (long_name, line.get("color")))
            patterns[key][tuple(path)] += 1
    print(len(routes), "percursos,", asked, "pedidos em separado")

    index, table, lines = {}, [], []

    def number(stop):
        if stop not in index:
            index[stop] = len(table)
            name, lat, lon, parent = stops[stop]
            table.append([stop, name, lat, lon] + ([parent] if parent and parent != stop else []))
        return index[stop]

    for key in sorted(patterns, key=lambda k: (k[0], len(k[2]), k[2:])):
        feed, mode, name = key[:3]
        kept = []
        # Do percurso mais completo para o mais curto; uma viagem parcial não é outro percurso.
        for path, count in sorted(patterns[key].items(), key=lambda p: (-len(p[0]), -p[1])):
            same = [stops[s][3] or s for s in path]
            if all(in_order(same, [stops[s][3] or s for s in other]) < 0.8 for other in kept):
                kept.append(path)
        long_name, color = info[key]
        lines.append({
            "feed": feed, "mode": mode, "name": name,
            **({"long": long_name} if long_name and long_name != name else {}),
            **({"color": color} if color else {}),
            "paths": [[number(s) for s in path] for path in kept],
        })

    OUT.parent.mkdir(exist_ok=True)
    OUT.write_text(json.dumps(
        {"date": datetime.date.today().isoformat(), "stops": table, "lines": lines},
        ensure_ascii=False, separators=(",", ":"),
    ))
    print(collections.Counter(l["feed"] for l in lines), len(table), "paragens", OUT.stat().st_size, "bytes")
    print("percursos por linha", sorted(collections.Counter(len(l["paths"]) for l in lines).items()))


if __name__ == "__main__":
    main()
