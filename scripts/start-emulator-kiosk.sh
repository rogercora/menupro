#!/usr/bin/env bash
set -euo pipefail

ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
ADB_BIN="$ANDROID_HOME/platform-tools/adb"

if [ ! -x "$ADB_BIN" ]; then
    echo "Erro: adb não encontrado em $ADB_BIN"
    exit 1
fi

if ! "$ADB_BIN" get-state >/dev/null 2>&1; then
    echo "Nenhum emulador conectado. Primeiro abra o emulador com:"
    echo "  ./scripts/start-emulator.sh"
    exit 1
fi

if [ "${1:-}" = "--reset" ]; then
    echo "Restaurando emulador para modo tablet horizontal padrão..."
    "$ADB_BIN" shell wm size reset
    "$ADB_BIN" shell wm density reset
    "$ADB_BIN" shell settings put system accelerometer_rotation 0
    "$ADB_BIN" shell settings put system user_rotation 1
    echo "Pronto! Emulador voltou ao modo tablet horizontal."
    exit 0
fi

echo "Configurando emulador em modo Quiosque Vertical (1080x1920, density 240)..."
"$ADB_BIN" shell wm size 1080x1920
"$ADB_BIN" shell wm density 240
"$ADB_BIN" shell settings put system accelerometer_rotation 0
"$ADB_BIN" shell settings put system user_rotation 0

echo ""
echo "Pronto! Emulador em pé (vertical) para testar o Quiosque."
echo "Dica: se a janela parecer cortada, redimensione a janela do emulador ou pressione Ctrl+L / Ctrl+R."
echo "Para voltar ao tablet horizontal depois, execute:"
echo "  ./scripts/start-emulator-kiosk.sh --reset"

