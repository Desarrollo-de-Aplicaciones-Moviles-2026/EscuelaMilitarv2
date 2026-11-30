# Pruebas de la entrega 1.12

## Resultados

- Android: **139 casos, 0 fallos, 0 errores y 0 omisiones** en la ejecución completa. Incluye lógica unitaria, Room/DataStore con Robolectric, interfaz Compose en JVM e integraciones; no son todos pruebas unitarias puras.
- Spring: **51 pruebas, 0 fallos, 0 errores y 0 omisiones**.
- Cobertura de líneas de lógica: **96,28 %**; umbral de 80 % aprobado en el total y por paquete. [Alcance de la medición](COBERTURA_LOGICA.md).
- APK release compilado y firma propia verificada. Lint release: 0 errores y 6 advertencias.
- Pruebas instrumentadas de Android compiladas; su ejecución en un dispositivo físico no se realizó en esta verificación.

Los [resultados en JSON](evidencias/resultados.json), el [XML de cobertura](evidencias/cobertura.xml) y la [evidencia de firma](FIRMA_APK.md) corresponden al artefacto de entrega. El esquema de integración es PostgreSQL aislado con datos ficticios; las pruebas no se dirigen a la base compartida de Supabase.

## Ejecutar pruebas unitarias Android

Desde la carpeta Android, con JDK 17 y el SDK configurado:

```bash
bash gradlew :app:testDebugUnitTest
bash gradlew :app:verificarCoberturaLogica
bash gradlew :app:compileDebugAndroidTestKotlin
```

JUnit y Kotest comprueban resultados; MockK simula dependencias; coroutines-test controla operaciones asíncronas; Robolectric permite ejecutar componentes Android en JVM. Por ejemplo, ValidadoresTest comprueba fechas, tokens y ocupación; LoginViewModelTest prueba errores, éxito y bloqueo de envíos duplicados sin requerir un servidor real.

## Incluir las comprobaciones de conectividad

Iniciar una API Spring local con DEMO_DATA=true y una base de pruebas aislada. Definir su URL; nunca apuntar esta variable al servicio compartido de Supabase porque los casos crean y modifican datos ficticios.

```bash
DEPORTES_TEST_API_URL=http://127.0.0.1:18082/ PROBAR_CLIMA_REAL=true bash gradlew :app:verificarCoberturaLogica
```

FlujoSpringRealTest utiliza varios clientes Retrofit y bases Room en memoria para comprobar solicitud, aprobación, rechazo automático, cancelación y gestión de eventos/equipos. ClimaApiRealTest consulta Open-Meteo. Si no se definen las variables, esas comprobaciones se omiten de forma explícita. La prueba de clima real depende de la disponibilidad de un servicio externo.

## Pruebas Spring

Desde el repositorio backend, preparar PostgreSQL según su README y ejecutar:

```bash
bash gradlew test
```

El perfil test utiliza TEST_DATABASE_URL, TEST_DATABASE_USER y TEST_DATABASE_PASSWORD con un esquema independiente. Incluye comprobaciones de autorización, reservas, conflictos, transacciones y otras operaciones del servicio.

## Pruebas en un teléfono

`connectedDebugAndroidTest` requiere un emulador o teléfono conectado. Compilar sus fuentes no equivale a ejecutarlas. El único recorrido manual final está en [VERIFICACION](VERIFICACION.md); falta confirmar ese recorrido con el APK release publicado.
