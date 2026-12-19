#!/usr/bin/env bash
set -euo pipefail

# =====================================================
# MesaDigital Pro - Setup Android CLI (sem Android Studio)
# =====================================================
# Instala em $HOME/Android/Sdk:
#   - cmdline-tools;latest
#   - platform-tools (adb)
#   - platforms;android-35
#   - build-tools;35.0.0
#   - emulator
#   - system-images;android-35;google_apis;x86_64
# Cria AVD tablet: mesadigital_tablet
# Gera ./gradlew (Gradle 8.13) na raiz se não existir
# Cria local.properties (se não existir)
# =====================================================

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd -P)"

ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
JDK_DIR="$HOME/Android/jdk-17"
CMDLINE_DIR="$ANDROID_HOME/cmdline-tools/latest"
AVD_NAME="mesadigital_tablet"
GRADLE_VERSION="8.13"

# 1. Verificar Java 17+ (com instalação automática do Temurin JDK 17 em $HOME/Android/jdk-17 se ausente)
if ! command -v java >/dev/null 2>&1 && [ -x "$JDK_DIR/bin/java" ]; then
    export JAVA_HOME="$JDK_DIR"
    export PATH="$JAVA_HOME/bin:$PATH"
fi

check_java_major() {
    java -version 2>&1 | head -n 1 | sed -E 's/.*version "([0-9]+).*/\1/' || true
}

NEED_JDK_INSTALL=0
if ! command -v java >/dev/null 2>&1; then
    NEED_JDK_INSTALL=1
else
    JAVA_MAJOR="$(check_java_major)"
    if [ -z "$JAVA_MAJOR" ] || [ "$JAVA_MAJOR" -lt 17 ]; then
        NEED_JDK_INSTALL=1
    fi
fi

# Verificar utilitários necessários
for cmd in curl unzip tar; do
    if ! command -v "$cmd" >/dev/null 2>&1; then
        echo "Erro: '$cmd' não encontrado. Instale com: sudo apt install -y $cmd"
        exit 1
    fi
done

if [ "$NEED_JDK_INSTALL" -eq 1 ]; then
    if [ -x "$JDK_DIR/bin/java" ]; then
        export JAVA_HOME="$JDK_DIR"
        export PATH="$JAVA_HOME/bin:$PATH"
    else
        echo "Java 17+ não encontrado no sistema. Baixando Eclipse Temurin JDK 17 LTS em $JDK_DIR (sem sudo)..."
        TMP_JDK="/tmp/temurin-jdk17.tar.gz"
        rm -rf "$TMP_JDK" "$JDK_DIR"
        mkdir -p "$JDK_DIR"
        curl -fL "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse" -o "$TMP_JDK"
        tar -xzf "$TMP_JDK" --strip-components=1 -C "$JDK_DIR"
        rm -f "$TMP_JDK"
        export JAVA_HOME="$JDK_DIR"
        export PATH="$JAVA_HOME/bin:$PATH"
    fi
fi

JAVA_MAJOR="$(check_java_major)"
if [ -z "$JAVA_MAJOR" ] || [ "$JAVA_MAJOR" -lt 17 ]; then
    echo "Erro: Falha ao configurar Java 17+ (encontrado: ${JAVA_MAJOR:-nenhum})."
    exit 1
fi
echo "OK: Java $JAVA_MAJOR detectado ($(command -v java))."

# 2. Baixar Android Command-Line Tools (se ainda não instalado)
mkdir -p "$ANDROID_HOME/cmdline-tools"
if [ ! -x "$CMDLINE_DIR/bin/sdkmanager" ]; then
    echo "Buscando URL mais recente do Android Command-Line Tools (Linux)..."
    CMDLINE_URL="$(curl -fsSL https://developer.android.com/studio \
        | grep -oE 'https://dl\.google\.com/android/repository/commandlinetools-linux-[0-9]+_latest\.zip' \
        | head -n 1 || true)"
    if [ -z "$CMDLINE_URL" ]; then
        CMDLINE_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
    fi

    TMP_ZIP="/tmp/android-cmdline-tools.zip"
    TMP_EXTRACT="/tmp/android-cmdline-extract"
    rm -rf "$TMP_ZIP" "$TMP_EXTRACT"
    mkdir -p "$TMP_EXTRACT"

    echo "Baixando: $CMDLINE_URL"
    curl -fL "$CMDLINE_URL" -o "$TMP_ZIP"
    unzip -q "$TMP_ZIP" -d "$TMP_EXTRACT"

    rm -rf "$CMDLINE_DIR"
    mv "$TMP_EXTRACT/cmdline-tools" "$CMDLINE_DIR"
    rm -rf "$TMP_ZIP" "$TMP_EXTRACT"
    echo "OK: Command-Line Tools instalado em $CMDLINE_DIR"
else
    echo "OK: Command-Line Tools já instalado em $CMDLINE_DIR"
fi

export ANDROID_HOME
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$CMDLINE_DIR/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"

# 3. Aceitar licenças e instalar pacotes mínimos necessários
echo "Aceitando licenças do Android SDK..."
set +o pipefail
yes | sdkmanager --licenses >/dev/null || true
set -o pipefail

echo "Instalando platform-tools, Android 35, build-tools, emulator e imagem x86_64..."
sdkmanager \
    "platform-tools" \
    "platforms;android-35" \
    "build-tools;35.0.0" \
    "emulator" \
    "system-images;android-35;google_apis;x86_64"

# 4. Criar AVD Tablet (se ainda não existir)
if avdmanager list avd | grep -q "Name: $AVD_NAME"; then
    echo "OK: AVD '$AVD_NAME' já existe."
else
    DEVICE_PROFILE=""
    AVAILABLE_DEVICES="$(avdmanager list device -c 2>/dev/null || true)"
    for candidate in pixel_tablet medium_tablet; do
        if echo "$AVAILABLE_DEVICES" | grep -qx "$candidate"; then
            DEVICE_PROFILE="$candidate"
            break
        fi
    done

    echo "Criando AVD '$AVD_NAME'..."
    if [ -n "$DEVICE_PROFILE" ]; then
        echo "no" | avdmanager create avd \
            --name "$AVD_NAME" \
            --package "system-images;android-35;google_apis;x86_64" \
            --device "$DEVICE_PROFILE" \
            --force
    else
        echo "no" | avdmanager create avd \
            --name "$AVD_NAME" \
            --package "system-images;android-35;google_apis;x86_64" \
            --force
    fi
    echo "OK: AVD '$AVD_NAME' criado."
fi

# 5. Bootstrap do Gradle Wrapper (8.13) na raiz do projeto, se ausente
if [ ! -x "$PROJECT_ROOT/gradlew" ] || [ ! -f "$PROJECT_ROOT/gradle/wrapper/gradle-wrapper.jar" ]; then
    echo "Configurando Gradle Wrapper $GRADLE_VERSION na raiz do projeto..."
    GRADLE_ZIP="/tmp/gradle-${GRADLE_VERSION}-bin.zip"
    GRADLE_TMP="/tmp/gradle-${GRADLE_VERSION}-bootstrap"
    rm -rf "$GRADLE_ZIP" "$GRADLE_TMP"
    mkdir -p "$GRADLE_TMP"

    curl -fL "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip" -o "$GRADLE_ZIP"
    unzip -q "$GRADLE_ZIP" -d "$GRADLE_TMP"

    (cd "$PROJECT_ROOT" && "$GRADLE_TMP/gradle-${GRADLE_VERSION}/bin/gradle" wrapper --gradle-version "$GRADLE_VERSION")
    chmod +x "$PROJECT_ROOT/gradlew"
    rm -rf "$GRADLE_ZIP" "$GRADLE_TMP"
    echo "OK: ./gradlew gerado na raiz."
else
    echo "OK: ./gradlew e gradle-wrapper.jar já existem na raiz."
fi

# 6. Criar local.properties na raiz (se ainda não existir)
LOCAL_PROPS="$PROJECT_ROOT/local.properties"
if [ ! -f "$LOCAL_PROPS" ]; then
    cat > "$LOCAL_PROPS" <<EOF
sdk.dir=$ANDROID_HOME
API_BASE_URL=http://10.0.2.2:8080
MQTT_BROKER_URL=tcp://10.0.2.2:1883
EOF
    echo "OK: local.properties criado em $LOCAL_PROPS"
else
    echo "OK: local.properties já existe (mantido sem alterações)."
fi

cat <<EOF

=====================================================
Setup concluído com sucesso!
Adicione ao seu ~/.bashrc (e rode 'source ~/.bashrc'):

export ANDROID_HOME="$ANDROID_HOME"
export ANDROID_SDK_ROOT="\$ANDROID_HOME"
$( [ -x "$JDK_DIR/bin/java" ] && printf 'export JAVA_HOME="%s"\nexport PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"' "$JDK_DIR" || printf 'export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"' )

Próximos comandos:
  1. Subir servidor:   ./scripts/run-server.sh
  2. Compilar APK:     ./gradlew assembleDebug
  3. Abrir emulador:   ./scripts/start-emulator.sh
=====================================================
EOF

