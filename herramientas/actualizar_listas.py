#!/usr/bin/env python3
"""Genera app/src/main/assets/indicadores.json a partir de listas públicas.

Uso:  pip install pyyaml
      python3 herramientas/actualizar_listas.py [CARPETA]
CARPETA guarda los clones de las fuentes (por defecto, una temporal).
Ojo: si los clones ya existen, se sobrescriben con la versión de GitHub.
"""
import datetime, json, pathlib, re, subprocess, sys, tempfile

import yaml

FUENTES = ["AssoEchap/stalkerware-indicators", "mvt-project/mvt-indicators", "AmnestyTech/investigations"]
# Claves públicas de prueba de Android: las usan muchas apps legítimas caseras.
CLAVES_DE_PRUEBA = {
    "61ed377e85d386a8dfee6b864bd85b0bfaa5af81",
    "27196e386b875e76adf700e7ea84e4c6eee33dfa",
    "a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc",
    "c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8",
}
PAQUETE = re.compile(r"^[A-Za-z]\w*(\.[A-Za-z_]\w*)+$")
PATRON = re.compile(r"\[(app:id|app:cert\.sha256|file:hashes\.sha256)\s*=\s*'([^']+)'")

carpeta = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else tempfile.mkdtemp())
familias, indice = [], {}
paquetes, certificados, archivos, fechas = {}, {}, {}, {}


def familia(nombre, tipo):
    clave = (nombre, tipo)
    if clave not in indice:
        indice[clave] = len(familias)
        familias.append({"nombre": nombre, "tipo": tipo})
    return indice[clave]


def paquete(p, f):
    p = p.strip()
    if PAQUETE.match(p):
        paquetes.setdefault(p, f)
    else:
        print("aviso: nombre de paquete descartado:", p)


def huella(h, destino, f):
    h = h.strip().replace(":", "").lower()
    if h in CLAVES_DE_PRUEBA:
        return
    if re.fullmatch(r"[0-9a-f]{40}|[0-9a-f]{64}", h):
        destino.setdefault(h, f)
    else:
        print("aviso: huella descartada:", h)


for repo in FUENTES:
    ruta = carpeta / repo.replace("/", "_")
    if (ruta / ".git").exists():
        subprocess.run(["git", "-C", str(ruta), "fetch", "-q", "--depth", "1", "origin", "HEAD"], check=True)
        subprocess.run(["git", "-C", str(ruta), "reset", "-q", "--hard", "FETCH_HEAD"], check=True)
    else:
        subprocess.run(["git", "clone", "-q", "--depth", "1", f"https://github.com/{repo}", str(ruta)], check=True)
    fechas[repo] = (subprocess.run(["git", "-C", str(ruta), "log", "-1", "--format=%cs"], check=True, capture_output=True, text=True).stdout.strip())

echap = carpeta / FUENTES[0].replace("/", "_")
for archivo, tipo in (("ioc.yaml", "espia"), ("watchware.yaml", "control")):
    for e in yaml.safe_load((echap / archivo).read_text()):
        f = familia(e["name"], tipo)
        for p in e.get("packages") or []:
            paquete(p, f)
        for c in e.get("certificates") or []:
            huella(c, certificados, f)

for repo in FUENTES[1:]:
    base = carpeta / repo.replace("/", "_")
    for stix in sorted(base.rglob("*.stix2")):
        objetos = json.loads(stix.read_text())["objects"]
        nombre = next((o["name"] for o in objetos if o.get("type") == "malware" and o.get("name")), stix.stem)
        f = familia(nombre, "forense" if "cellebrite" in stix.stem.lower() else "espia")
        for o in objetos:
            for clase, valor in PATRON.findall(o.get("pattern", "")):
                if clase == "app:id":
                    paquete(valor, f)
                else:
                    huella(valor, certificados if "cert" in clase else archivos, f)

salida = {
    "fecha": datetime.date.today().isoformat(),  # cuándo se consultaron
    "fuentes": fechas,  # último cambio de cada una
    "familias": familias,
    "paquetes": dict(sorted(paquetes.items())),
    "certificados": dict(sorted(certificados.items())),
    "archivos": dict(sorted(archivos.items())),
}
destino = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/indicadores.json"
destino.write_text(json.dumps(salida, ensure_ascii=False, indent=1) + "\n")
print(f"{destino.name}: {len(paquetes)} paquetes, {len(certificados)} certificados, {len(archivos)} archivos, consultadas el {salida['fecha']}, últimos cambios {fechas}")
