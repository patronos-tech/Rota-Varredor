# Ruas (de carro) num raio de 2,5 km em volta dos setores 0033 e 0091, para testar a leitura da folha
import json, time, urllib.request, urllib.parse
UA = {"User-Agent": "RotaVarredor/2.0 (github.com/patronos-tech/Rota-Varredor)"}
def overpass(q):
    for u in ["https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter", "https://maps.mail.ru/osm/tools/overpass/api/interpreter", "https://overpass.kumi.systems/api/interpreter"]:
        try:
            d = urllib.parse.urlencode({"data": q}).encode()
            return json.load(urllib.request.urlopen(urllib.request.Request(u, data=d, headers=UA), timeout=180))
        except Exception as e:
            print("overpass falhou", u, e)
    return {"elements": []}
for k, (lat, lon) in {"0033": (-23.562802, -46.496546), "0091": (-23.537867, -46.468845)}.items():
    q = f'[out:json][timeout:170];way(around:2500,{lat},{lon})[highway~"^(primary|secondary|tertiary|residential|unclassified|living_street|trunk|primary_link|secondary_link|tertiary_link)$"];out tags geom;'
    r = {"elements": []}
    for t in range(6):
        r = overpass(q)
        if r.get("elements"): break
        time.sleep(30)
    print(k, len(r.get("elements", [])))
    json.dump({"centro": [lat, lon], "ways": [{"id": w["id"], "nome": w["tags"].get("name"), "tipo": w["tags"].get("highway"), "geom": [[n["lat"], n["lon"]] for n in w.get("geometry", [])]} for w in r.get("elements", [])]}, open(f"grande_{k}.json", "w"), ensure_ascii=False)
