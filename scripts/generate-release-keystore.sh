#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
KEYSTORE_FILE="$ROOT_DIR/mesadigital-release.jks"
PROPS_FILE="$ROOT_DIR/keystore.properties"

if [[ -f "$PROPS_FILE" || -f "$KEYSTORE_FILE" ]]; then
  echo "Keystore ou keystore.properties já existe — nada foi sobrescrito."
  exit 0
fi

STORE_PASS="$(python3 -c 'import secrets; print(secrets.token_hex(12))')"
KEY_PASS="$STORE_PASS"
KEY_ALIAS="mesadigital-release"

keytool -genkeypair \
  -v \
  -keystore "$KEYSTORE_FILE" \
  -storetype JKS \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -alias "$KEY_ALIAS" \
  -storepass "$STORE_PASS" \
  -keypass "$KEY_PASS" \
  -dname "CN=MesaDigital Pro, O=MesaDigital, C=GB"

cat > "$PROPS_FILE" <<EOF
storeFile=mesadigital-release.jks
storePassword=$STORE_PASS
keyAlias=$KEY_ALIAS
keyPassword=$KEY_PASS
EOF

chmod 600 "$KEYSTORE_FILE" "$PROPS_FILE"

echo "Keystore gerado com sucesso (permissão 600, ignorado no .gitignore)."
echo "IMPORTANTE: faça backup de mesadigital-release.jks e keystore.properties fora deste notebook."

