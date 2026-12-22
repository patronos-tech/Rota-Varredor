import json, time, urllib.request, urllib.parse
UA = {"User-Agent": "RotaVarredor/2.0 (github.com/patronos-tech/Rota-Varredor)"}
def get(url):
    return json.load(urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=90))
out = {}
for q in ["Rua Luís Mateus, 900, São Paulo", "Rua Luis Mateus 900, José Bonifácio, São Paulo", "Rua Luís Mateus, São Paulo"]:
    time.sleep(1.5)
    try:
        r = get("https://nominatim.openstreetmap.org/search?format=json&addressdetails=1&limit=5&countrycodes=br&q=" + urllib.parse.quote(q))
        out[q] = [{"lat": float(x["lat"]), "lon": float(x["lon"]), "nome": x.get("display_name"), "tipo": x.get("type")} for x in r]
    except Exception as e:
        out[q] = [{"erro": str(e)}]
json.dump(out, open("geocode_carrinho66.json", "w"), ensure_ascii=False, indent=1)
print(json.dumps(out, ensure_ascii=False, indent=1))
