#!/usr/bin/env python3
"""Genera las capturas y el grafico destacado de la ficha de Play de un flavor.

Igual que generar_iconos.py hace los iconos a partir del logo, esto monta las imagenes
de la tienda a partir de una plantilla por deporte (.github/plantillas-ficha/<plantilla>/),
los colores y el logo del club y pantallazos reales de la app.

    Uso: generar_ficha.py <flavor> [--idioma es-ES] [--solo reservas,perfil]

Lee app/src/<flavor>/ficha/ficha.json:
    {
      "plantilla": "padel",
      "nombre": "Club Tennis Balaguer",
      "logo": "logo.png",                       (PNG transparente, en la carpeta ficha/)
      "logo_completo": true,                    (opcional, plantilla fitness: el logo ya lleva el nombre)
      "colores": {"fondo": "#111111", "fondo2": "#1E1E1E", "texto": "#FFFFFF", "acento": "#FFFFFF"},
      "idiomas": ["es-ES", "ca"],
      "textos": {"es-ES": {"reservas": {"titulo": "..."}}}   (opcional: sobrescribe la plantilla)
    }

Los pantallazos van en app/src/<flavor>/ficha/capturas/<nombre>.png (los saca
capturar_pantallas.sh). Si la app se ha capturado en el idioma de la ficha, van en
capturas/<idioma>/<nombre>.png y se usan antes que los comunes. Una pantalla sin sus
pantallazos se salta.

Genera en app/src/<flavor>/ficha/<idioma>/:
    phoneScreenshots/NN-<clave>.png   1080x1920
    featureGraphic.png                1024x500
Renderiza con Google Chrome en modo headless.
"""
import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile

RAIZ = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
PLANTILLAS = os.path.join(RAIZ, '.github', 'plantillas-ficha')
CHROME = os.environ.get('CHROME', '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome')


def renderizar(plantilla_html, datos, ancho, alto, destino, tmp):
    with open(plantilla_html, encoding='utf-8') as f:
        html = f.read().replace('/*DATOS*/', json.dumps(datos, ensure_ascii=False))
    pagina = os.path.join(tmp, 'pagina.html')
    with open(pagina, 'w', encoding='utf-8') as f:
        f.write(html)
    salida = os.path.join(tmp, 'salida.png')
    subprocess.run([
        CHROME, '--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run',
        '--allow-file-access-from-files', '--force-device-scale-factor=1',
        f'--user-data-dir={os.path.join(tmp, "perfil")}',
        f'--window-size={ancho},{alto}', '--virtual-time-budget=3000',
        f'--screenshot={salida}', 'file://' + pagina,
    ], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    os.makedirs(os.path.dirname(destino), exist_ok=True)
    # Play no admite transparencia en las capturas: se guarda en RGB
    from PIL import Image
    img = Image.open(salida).convert('RGB')
    if img.size != (ancho, alto):
        img = img.crop((0, 0, ancho, alto))
    img.save(destino)


def captura(carpeta, idioma, nombre):
    """capturas/<idioma>/<nombre>.png si existe (app en ese idioma); si no, capturas/<nombre>.png."""
    propia = os.path.join(carpeta, idioma, nombre + '.png')
    return propia if os.path.exists(propia) else os.path.join(carpeta, nombre + '.png')


def main():
    p = argparse.ArgumentParser()
    p.add_argument('flavor')
    p.add_argument('--idioma', action='append', help='solo estos idiomas (se puede repetir)')
    p.add_argument('--solo', help='solo estas pantallas, separadas por comas')
    a = p.parse_args()

    if not os.path.exists(CHROME):
        sys.exit(f'No encuentro Chrome en {CHROME} (variable CHROME)')

    carpeta = os.path.join(RAIZ, 'app', 'src', a.flavor, 'ficha')
    with open(os.path.join(carpeta, 'ficha.json'), encoding='utf-8') as f:
        conf = json.load(f)
    dir_plantilla = os.path.join(PLANTILLAS, conf.get('plantilla', 'padel'))
    with open(os.path.join(dir_plantilla, 'textos.json'), encoding='utf-8') as f:
        base = json.load(f)

    capturas = os.path.join(carpeta, 'capturas')
    url = lambda ruta: 'file://' + os.path.abspath(ruta)
    solo = set(a.solo.split(',')) if a.solo else None
    idiomas = a.idioma or conf.get('idiomas') or list(base['idiomas'])

    with tempfile.TemporaryDirectory() as tmp:
        for idioma in idiomas:
            textos = dict(base['idiomas'].get(idioma, {}))
            for clave, valor in conf.get('textos', {}).get(idioma, {}).items():
                textos[clave] = {**textos.get(clave, {}), **valor} if isinstance(valor, dict) else valor

            comunes = dict(conf['colores'], nombre=conf['nombre'],
                           logo=url(os.path.join(carpeta, conf.get('logo', 'logo.png'))),
                           logo_completo=conf.get('logo_completo', False),
                           eslogan=textos.get('eslogan', ''))
            salida = os.path.join(carpeta, idioma)
            shutil.rmtree(os.path.join(salida, 'phoneScreenshots'), ignore_errors=True)

            n = 0
            portada = None
            for pantalla in base['pantallas']:
                clave = pantalla['clave']
                rutas = [captura(capturas, idioma, c) for c in pantalla['capturas']]
                faltan = [os.path.basename(r) for r in rutas if not os.path.exists(r)]
                if faltan:
                    print(f'  {idioma} {clave}: sin {", ".join(faltan)}, la salto')
                    continue
                if portada is None:
                    portada = rutas[0]
                if solo and clave not in solo:
                    continue
                if n == 8:
                    print(f'  {idioma} {clave}: Play admite 8 capturas como maximo, la salto')
                    continue
                n += 1
                datos = dict(comunes, disposicion=pantalla['disposicion'],
                             capturas=[url(r) for r in rutas],
                             titulo=textos.get(clave, {}).get('titulo', ''),
                             subtitulo=textos.get(clave, {}).get('subtitulo', ''))
                destino = os.path.join(salida, 'phoneScreenshots', f'{n:02d}-{clave}.png')
                renderizar(os.path.join(dir_plantilla, 'pantalla.html'), datos, 1080, 1920, destino, tmp)
                print(f'  {idioma} {clave}: {os.path.relpath(destino, RAIZ)}')

            if portada and (not solo or 'destacado' in solo):
                destino = os.path.join(salida, 'featureGraphic.png')
                renderizar(os.path.join(dir_plantilla, 'destacado.html'),
                           dict(comunes, capturas=[url(portada)]), 1024, 500, destino, tmp)
                print(f'  {idioma} destacado: {os.path.relpath(destino, RAIZ)}')


if __name__ == '__main__':
    main()
