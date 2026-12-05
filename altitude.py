# Altitude ao longo de cada trecho (a cada ~20 m) e do carrinho, pelo Open-Meteo
import json, math, time, urllib.request
d = json.load(open("setores_iniciais.json"))
def dist(a, b):
    k = math.cos(math.radians(a[0])) * 111320
    return math.hypot((b[1]-a[1])*k, (b[0]-a[0])*110540)
pontos = []
for s in d["setores"]:
    pontos.append(s["carrinho"])
    for t in s["trechos"]:
        p = t["pts"]
        for a, b in zip(p, p[1:]):
            n = max(1, int(dist(a, b) / 20))
            for i in range(n):
                pontos.append([a[0] + (b[0]-a[0])*i/n, a[1] + (b[1]-a[1])*i/n])
        pontos.append(p[-1])
alt = []
for i in range(0, len(pontos), 100):
    lote = pontos[i:i+100]
    url = "https://api.open-meteo.com/v1/elevation?latitude=" + ",".join("%.6f" % p[0] for p in lote) + "&longitude=" + ",".join("%.6f" % p[1] for p in lote)
    for tent in range(5):
        try:
            alt += json.load(urllib.request.urlopen(url, timeout=60))["elevation"]; break
        except Exception as e:
            print("erro", e); time.sleep(5)
    time.sleep(1)
json.dump({"pontos": pontos, "altitude": alt}, open("altitudes.json", "w"))
print(len(pontos), len(alt))
