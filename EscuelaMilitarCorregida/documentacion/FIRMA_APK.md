# APK firmado de entrega

## Artefacto

Android 1.13, código 14, paquete `com.example.aplicacinejercito`, mínimo Android 7/API 24. [APK y SHA256](https://github.com/Desarrollo-de-Aplicaciones-Moviles-2026/EscuelaMilitarv2/releases/tag/v1.13-e4). El APK se genera con la variante release y un keystore propio, no con la clave debug.

## Configuración reproducible

`app/build.gradle.kts` define `signingConfigs.entrega` y lo asigna al tipo release. Lee cuatro variables; no contiene contraseñas ni rutas privadas fijas:

| Variable | Contenido |
| --- | --- |
| ESCUELA_KEYSTORE_PATH | Ruta al archivo .jks privado |
| ESCUELA_KEYSTORE_PASSWORD | Contraseña del almacén |
| ESCUELA_KEY_ALIAS | Alias de la entrada; para esta entrega escuela-militar |
| ESCUELA_KEY_PASSWORD | Contraseña de la clave |

Con esas variables exportadas y desde la carpeta Android:

```bash
DEPORTES_API_URL=https://escuela-militar-api-vnares94.onrender.com/ bash gradlew :app:assembleRelease
```

El resultado está en `app/build/outputs/apk/release/app-release.apk`. Sin una configuración válida de firma, la validación de release impide generar el artefacto de entrega. La compilación debug y las pruebas unitarias no requieren estas contraseñas.

Para verificar un APK con las herramientas del SDK:

```bash
apksigner verify --verbose --print-certs EscuelaMilitar-1.13-release.apk
keytool -list -v -keystore EscuelaMilitar-E4.jks -alias escuela-militar
```

`keytool` solicita la contraseña. El certificado de la entrada del .jks debe coincidir con el del APK. La entrada utiliza una clave RSA propia de 3072 bits.

## Evidencia

![Salida verificada del APK y keystore](evidencias/firma-release.png)

La imagen reproduce datos reales capturados de `apksigner` y `keytool`. La [salida de verificación](evidencias/firma-release.txt), el [certificado público](evidencias/certificado-firma.pem) y el [resumen del artefacto](evidencias/resultados.json) permiten comprobar versión, firma y hash sin divulgar la clave privada. La imagen no corresponde al asistente de Android Studio.

El archivo `.jks` y sus contraseñas se conservan fuera de los repositorios para entregarlos al docente por un canal privado y firmar futuras actualizaciones. Un .jks es un archivo de claves; la contraseña lo protege, pero no lo reemplaza.

## Instalación

Al pasar de debug a release puede requerirse desinstalar el APK anterior por tener otra firma. Esto elimina su información local. Las reservas del servidor se conservan y vuelven a descargarse al ingresar. Las actualizaciones posteriores de release deben mantener la clave, el paquete y un versionCode adecuado.
