# MesaDigital Pro

Sistema Android completo para gestão de restaurantes com tablets.

## Arquitetura

```
Tablets (Room SQLite) ←→ WiFi Local ←→ Servidor (PostgreSQL + MQTT)
                                            ↓
                                    Firebase (backup online)
```

## Stack

- **UI**: Jetpack Compose + Material 3
- **DI**: Hilt
- **Database**: Room (local) + PostgreSQL (servidor)
- **Networking**: Ktor Client
- **Real-time**: MQTT (Paho)
- **Kiosk**: Device Owner API

## Módulos

| Perfil | Descrição |
|--------|-----------|
| Mesa | Cliente faz pedidos (Kiosk mode) |
| Cozinha | Fila de preparo |
| Garçom | Mapa mesas + alertas |
| Caixa | Pagamentos |
| Gerente | Operação |
| Admin | Configurações |

## Build

```bash
# Debug
./gradlew assembleDebug

# Release
./gradlew assembleRelease
```

## Kiosk Mode

Para ativar o modo kiosk (requer factory reset):

```bash
adb shell dpm set-device-owner com.menupro.mesadigital/.kiosk.DeviceAdminReceiver
```

## Configuração do Servidor

Edite `local.properties`:
```properties
API_BASE_URL=http://192.168.1.100:8080
MQTT_BROKER_URL=tcp://192.168.1.100:1883
```
