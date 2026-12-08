#!/usr/bin/env python3
"""Sube a la ficha de Play las capturas y el grafico destacado que genera generar_ficha.py.

    subir_ficha_play.py <packageName> <carpeta_ficha>

<carpeta_ficha> es app/src/<flavor>/ficha. Cada subcarpeta con nombre de idioma de Play
(es-ES, ca, en-US...) se sube a ese idioma de la ficha, SUSTITUYENDO lo que hubiera:
    <idioma>/phoneScreenshots/*.png   (en orden alfabetico)
    <idioma>/featureGraphic.png
Los idiomas que no existan todavia en la ficha se saltan con un aviso.

Necesita PLAY_SERVICE_ACCOUNT_JSON y que la cuenta de servicio tenga en Play Console el
permiso de gestionar la ficha ("Store presence"). Los cambios pasan por revision de Google.
"""
import glob
import os
import sys

import requests

sys.path.insert(0, os.path.dirname(__file__))
from subir_icono_play import API, token  # noqa: E402


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    paquete, carpeta = sys.argv[1], sys.argv[2]
    idiomas_locales = sorted(
        d for d in os.listdir(carpeta)
        if os.path.isdir(os.path.join(carpeta, d)) and d != 'capturas'
    )
    if not idiomas_locales:
        sys.exit(f"No hay imagenes generadas en {carpeta} (ejecuta generar_ficha.py)")

    cab = {"Authorization": f"Bearer {token()}"}
    base = f"{API}/androidpublisher/v3/applications/{paquete}"
    subida = f"{API}/upload/androidpublisher/v3/applications/{paquete}"

    r = requests.post(f"{base}/edits", headers=cab, timeout=60)
    r.raise_for_status()
    edit = r.json()["id"]

    r = requests.get(f"{base}/edits/{edit}/listings", headers=cab, timeout=60)
    r.raise_for_status()
    en_play = {l["language"] for l in r.json().get("listings", [])}
    print("Idiomas de la ficha en Play:", ", ".join(sorted(en_play)) or "(ninguno)")

    def subir(idioma, tipo, rutas):
        requests.delete(f"{base}/edits/{edit}/listings/{idioma}/{tipo}",
                        headers=cab, timeout=60).raise_for_status()
        for ruta in rutas:
            with open(ruta, "rb") as f:
                requests.post(
                    f"{subida}/edits/{edit}/listings/{idioma}/{tipo}?uploadType=media",
                    headers={**cab, "Content-Type": "image/png"}, data=f.read(), timeout=120,
                ).raise_for_status()
        print(f"  {idioma} {tipo}: {len(rutas)} imagen(es)")

    for idioma in idiomas_locales:
        if idioma not in en_play:
            print(f"  {idioma}: no existe en la ficha de Play, lo salto")
            continue
        capturas = sorted(glob.glob(os.path.join(carpeta, idioma, "phoneScreenshots", "*.png")))
        if capturas:
            subir(idioma, "phoneScreenshots", capturas)
        destacado = os.path.join(carpeta, idioma, "featureGraphic.png")
        if os.path.exists(destacado):
            subir(idioma, "featureGraphic", [destacado])

    r = requests.post(f"{base}/edits/{edit}:commit", headers=cab, timeout=60)
    r.raise_for_status()
    print("Ficha enviada. Google la revisara antes de publicarla.")


if __name__ == "__main__":
    main()
