# Setor IQ20303VJ0066: acha a região pelos nomes de rua da folha e baixa as ruas do OpenStreetMap
import json, time, urllib.request, urllib.parse
UA = {"User-Agent": "RotaVarredor/2.0 (github.com/patronos-tech/Rota-Varredor)"}
def get(url):
    return json.load(urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=90))
def nominatim(q):
    time.sleep(1.3)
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
nomes = ["Rua Jardim Tamoio", "Rua Silvianópolis", "Rua São João Marcos", "Rua Agrimensor Sugaya", "Rua Luz do Sol",
         "Rua Casa no Campo", "Rua Águas de Março", "Rua Verbos do Amor", "Rua Sal da Terra", "Rua Farah Maluf",
         "Rua Professor Leôncio Gurgel", "Rua Cristóvão de Salamanca", "Rua Pilar do Sul", "Rua Jaraguá do Sul"]
geo = {n: nominatim(n + ", São Paulo, SP") for n in nomes}
json.dump(geo, open("geocode66.json", "w"), ensure_ascii=False, indent=1)
pts = [r[0] for r in geo.values() if r and "lat" in r[0] and -23.7 < r[0]["lat"] < -23.45 and -46.6 < r[0]["lon"] < -46.35]
print(len(pts), "achados")
pts.sort(key=lambda p: p["lat"]); lat = pts[len(pts)//2]["lat"]
pts.sort(key=lambda p: p["lon"]); lon = pts[len(pts)//2]["lon"]
q = f'[out:json][timeout:170];way(around:2200,{lat},{lon})[highway~"^(primary|secondary|tertiary|residential|unclassified|living_street|pedestrian|service|footway|path|steps|trunk)$"];out tags geom;'
r = {"elements": []}
for tentativa in range(6):
    r = overpass(q)
    if r.get("elements"): break
    time.sleep(30)
print(lat, lon, len(r.get("elements", [])))
json.dump({"centro": [lat, lon], "ways": [{"id": w["id"], "nome": w["tags"].get("name"), "tipo": w["tags"].get("highway"), "geom": [[n["lat"], n["lon"]] for n in w.get("geometry", [])]} for w in r.get("elements", [])]}, open("ruas_0066.json", "w"), ensure_ascii=False)
