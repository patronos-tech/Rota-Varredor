# Baixa nomes e desenhos de ruas do OpenStreetMap perto dos setores (para montar os trechos)
import json, time, urllib.request, urllib.parse
UA = {"User-Agent": "RotaVarredor/2.0 (github.com/patronos-tech/Rota-Varredor)"}
def get(url):
    return json.load(urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=90))
def nominatim(q):
    time.sleep(1.2)
    try:
        r = get("https://nominatim.openstreetmap.org/search?format=json&limit=3&countrycodes=br&q=" + urllib.parse.quote(q))
        return [{"lat": float(x["lat"]), "lon": float(x["lon"]), "nome": x.get("display_name")} for x in r]
    except Exception as e:
        return [{"erro": str(e)}]
def overpass(q):
    for u in ["https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter", "https://maps.mail.ru/osm/tools/overpass/api/interpreter", "https://overpass.kumi.systems/api/interpreter"]:
        try:
            d = urllib.parse.urlencode({"data": q}).encode()
            return json.load(urllib.request.urlopen(urllib.request.Request(u, data=d, headers=UA), timeout=180))
        except Exception as e:
            print("overpass falhou", u, e)
    return {"elements": []}
buscas = {
 "0091": ["Rua Tucuxi, São Paulo", "Rua Calimum, São Paulo", "Rua Caraguatá, São Paulo", "Avenida Campanella, São Paulo", "Shopping Metrô Itaquera"],
 "0033": ["Rua Charles Manguin, São Paulo", "Rua Castelo de Paiva, São Paulo", "Rua Douro Litoral, São Paulo", "Rua Cláudio Basto, São Paulo", "Rua Pão de Açúcar, Jardim Marília, São Paulo"],
}
import os
geo = json.load(open("geocode.json"))
geo = {k: v for k, v in geo.items() if os.path.getsize(f"ruas_{k}.json") < 1000}
for k, qs in geo.items():
    pts = [r[0] for r in qs.values() if r and "lat" in r[0]]
    # centro = mediana para ignorar resultado errado
    pts.sort(key=lambda p: p["lat"]); lat = pts[len(pts)//2]["lat"]
    pts.sort(key=lambda p: p["lon"]); lon = pts[len(pts)//2]["lon"]
    q = f'[out:json][timeout:170];way(around:1100,{lat},{lon})[highway][name];out tags geom;'
    r = {"elements": []}
    for tentativa in range(6):
        r = overpass(q)
        if r.get("elements"): break
        time.sleep(30)
    print(k, lat, lon, len(r.get("elements", [])))
    json.dump({"centro": [lat, lon], "ways": [{"id": w["id"], "nome": w["tags"].get("name"), "tipo": w["tags"].get("highway"), "geom": [[n["lat"], n["lon"]] for n in w.get("geometry", [])]} for w in r.get("elements", [])]}, open(f"ruas_{k}.json", "w"), ensure_ascii=False)
