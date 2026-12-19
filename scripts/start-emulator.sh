#!/usr/bin/env bash
set -euo pipefail

ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
AVD_NAME="${AVD_NAME:-mesadigital_tablet_lite}"
GPU_MODE="${GPU_MODE:-swiftshader_indirect}"
EMULATOR_BIN="$ANDROID_HOME/emulator/emulator"

if [ ! -x "$EMULATOR_BIN" ]; then
    echo "Erro: Emulador não encontrado em $EMULATOR_BIN"
    echo "Execute primeiro: ./scripts/setup-android-cli.sh"
    exit 1
fi

if [ ! -r /dev/kvm ] || [ ! -w /dev/kvm ]; then
    echo "Aviso: /dev/kvm sem permissão de leitura/escrita para o usuário '$USER'."
    echo "Para ativar aceleração KVM, execute e reinicie a sessão:"
    echo "  sudo usermod -aG kvm $USER"
    exit 1
fi

echo "Iniciando emulador leve '$AVD_NAME' (gpu=$GPU_MODE, sem Vulkan/áudio/câmera)..."
exec "$EMULATOR_BIN" \
    -avd "$AVD_NAME" \
    -gpu "$GPU_MODE" \
    -feature -Vulkan \
    -no-audio \
    -no-boot-anim \
    -camera-back none \
    -camera-front none \
    "$@"
