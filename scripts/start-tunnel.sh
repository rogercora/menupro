#!/usr/bin/env bash
# Exposes local Ktor server (localhost:8080) over a free HTTPS tunnel via Cloudflare Tunnel
# for zero-cost real phone testing over 4G/5G.
#
# How to use:
# 1. Keep Terminal 1 running: ./scripts/run-server.sh
# 2. Run this script: ./scripts/start-tunnel.sh
# 3. Copy the generated https://*.trycloudflare.com URL into local.properties:
#    API_BASE_URL=https://seu-tunel.trycloudflare.com
# 4. Rebuild and install the APK on your Android phone:
#    ./gradlew assembleDebug && ~/Android/Sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
# 5. Remember to restore API_BASE_URL=http://10.0.2.2:8080 afterwards when using the emulator.

set -euo pipefail

PORT="${SERVER_PORT:-8080}"

if ! command -v cloudflared >/dev/null 2>&1; then
  echo "cloudflared não encontrado neste computador."
  echo ""
  echo "Para instalar no Linux (Ubuntu / Linux Mint / Debian):"
  echo "  curl -L --output /tmp/cloudflared.deb https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-amd64.deb"
  echo "  sudo dpkg -i /tmp/cloudflared.deb"
  echo ""
  echo "Depois rode novamente: ./scripts/start-tunnel.sh"
  exit 1
fi

echo "Iniciando túnel HTTPS gratuito para http://localhost:${PORT} ..."
echo "Android APK: copie a URL https://*.trycloudflare.com para API_BASE_URL no local.properties."
echo "iPhone / iPad PWA: abra https://<seu-tunel>.trycloudflare.com/app no Safari e toque em Compartilhar -> Adicionar à Tela de Início."
echo "Pressione Ctrl+C para encerrar o túnel."
echo ""

exec cloudflared tunnel --url "http://localhost:${PORT}"

