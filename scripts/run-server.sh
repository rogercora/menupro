#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd -P)"
SERVER_DIR="$PROJECT_ROOT/server"
ENV_FILE="$SERVER_DIR/.env"

if [ -z "${JAVA_HOME:-}" ] && [ -x "$HOME/Android/jdk-17/bin/java" ]; then
    export JAVA_HOME="$HOME/Android/jdk-17"
    export PATH="$JAVA_HOME/bin:$PATH"
fi

if ! command -v java >/dev/null 2>&1; then
    echo "Erro: Java não encontrado."
    echo "Execute primeiro: ./scripts/setup-android-cli.sh (ou sudo apt install -y openjdk-17-jdk)"
    exit 1
fi

JAVA_MAJOR="$(java -version 2>&1 | head -n 1 | sed -E 's/.*version "([0-9]+).*/\1/')"
if [ -z "$JAVA_MAJOR" ] || [ "$JAVA_MAJOR" -lt 17 ]; then
    echo "Erro: É necessário Java 17 ou superior (encontrado: $JAVA_MAJOR)."
    exit 1
fi

if [ ! -f "$ENV_FILE" ]; then
    echo "Erro: Arquivo $ENV_FILE não encontrado."
    echo "Copie server/.env.example para server/.env e preencha com os dados do Supabase Session Pooler (porta 5432)."
    exit 1
fi

# Exporta variáveis do server/.env (ignora comentários e linhas vazias)
set -a
while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in
        ''|'#'*) continue ;;
    esac
    if [[ "$line" =~ ^[A-Za-z_][A-Za-z0-9_]*= ]]; then
        export "$line"
    fi
done < "$ENV_FILE"
set +a

echo "Iniciando servidor MesaDigital Pro (porta ${SERVER_PORT:-8080})..."
cd "$SERVER_DIR"
exec ./gradlew run

