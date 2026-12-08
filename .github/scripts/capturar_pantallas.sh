#!/usr/bin/env bash
# Saca un pantallazo limpio de la app del emulador (o movil conectado) para la ficha de Play.
#
#   Uso: .github/scripts/capturar_pantallas.sh <flavor> <nombre> [<nombre> ...]
#
# Para cada nombre espera a que pulses Intro con la pantalla que toca a la vista y la guarda
# en app/src/<flavor>/ficha/capturas/<nombre>.png. Los nombres que espera la plantilla de
# padel son: acceso acceso_formulario reservas partidos novedades tarifas perfil abonos torneos
# (ver .github/plantillas-ficha/padel/textos.json).
#
# Pone la barra de estado en "modo demo" (12:00, bateria llena, wifi, sin notificaciones)
# para que no salgan los iconos del emulador, y la quita al terminar.

set -euo pipefail

RAIZ="$(cd "$(dirname "$0")/../.." && pwd)"
ADB="${ADB:-$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")}"
FLAVOR="${1:?Uso: capturar_pantallas.sh <flavor> <nombre> [...]}"; shift
[ $# -gt 0 ] || { echo "Falta al menos un nombre de pantalla"; exit 1; }
DESTINO="$RAIZ/app/src/$FLAVOR/ficha/capturas"
mkdir -p "$DESTINO"

demo() { "$ADB" shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
"$ADB" shell settings put global sysui_demo_allowed 1
demo enter
demo clock -e hhmm 1200
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e fully true
demo network -e mobile hide
demo notifications -e visible false
# El modo demo no oculta los iconos de notificaciones en todas las versiones: se borran
# las notificaciones con "Borrar todo" de la cortina, si lo hay
"$ADB" shell cmd statusbar expand-notifications; sleep 1
BORRAR="$("$ADB" exec-out uiautomator dump /dev/tty 2>/dev/null | grep -o 'btn_clear_all[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | grep -o '\[[0-9,]*\]\[[0-9,]*\]' || true)"
if [ -n "$BORRAR" ]; then
  read -r X1 Y1 X2 Y2 <<<"$(echo "$BORRAR" | tr -c '0-9' ' ')"
  "$ADB" shell input tap $(( (X1 + X2) / 2 )) $(( (Y1 + Y2) / 2 ))
fi
"$ADB" shell cmd statusbar collapse
trap 'demo exit' EXIT
sleep 2  # SystemUI aplica el modo demo de forma asincrona

for nombre in "$@"; do
  if [ -t 0 ]; then
    read -r -p "Pon en pantalla \"$nombre\" y pulsa Intro... " _
  fi
  "$ADB" exec-out screencap -p > "$DESTINO/$nombre.png"
  echo "  $nombre -> ${DESTINO#$RAIZ/}/$nombre.png"
done
