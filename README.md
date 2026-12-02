# Gestión Deportiva para Escuela Militar

Proyecto de Desarrollo de Aplicaciones Móviles **DSY1105**, cuarto semestre de Ingeniería Informática, Duoc UC. Entrega de la Evaluación Parcial 4.

**Integrantes:** Libertad Gallardo, Vicente Menares, Santiago Villarroel y Duval Ramos.

## Aplicación y descarga

La aplicación organiza las reservas de instalaciones deportivas y la participación en eventos. Los cadetes solicitan horarios; administración revisa las solicitudes y asigna cada bloque. Los cambios se comparten entre dispositivos mediante una API propia.

**Versión de entrega: Android 1.13, código 14, APK release firmado con una clave propia.** Backend Spring 0.0.7 en Render y PostgreSQL en Supabase.

- [Descargar el APK firmado](https://github.com/Desarrollo-de-Aplicaciones-Moviles-2026/EscuelaMilitarv2/raw/refs/heads/main/entrega/EscuelaMilitar-1.13-release.apk).
- [Release y suma SHA256](https://github.com/Desarrollo-de-Aplicaciones-Moviles-2026/EscuelaMilitarv2/releases/tag/v1.13-e4).
- [Código y ejecución del backend Spring](https://github.com/Vnares94/deportes-api-escuela-militar).

Requiere Android 7 o superior e internet. La versión oficial 1.13 actualiza la 1.12 con la misma firma y puede convivir con Escuela Militar Demo. Los teléfonos pueden usar Wi-Fi distintas o datos móviles. Para instalar esta versión sobre un APK debug puede ser necesario desinstalar primero la app anterior, porque la clave de firma cambió. Se borrará su caché local; los registros guardados en el servidor se conservan. El release no muestra los botones de relleno rápido del login utilizados en debug.

## Funcionalidades

- Acceso con cuentas activas y navegación según rol de cadete o administración.
- Formularios validados, interfaz Compose con Material 3, tema claro/oscuro y navegación adaptable.
- Solicitar, consultar, aprobar, rechazar, cancelar y reprogramar reservas. Se pueden retirar solicitudes pendientes futuras.
- Varias pendientes por bloque; aprobar una rechaza las competidoras. Solo una Confirmada puede ocupar una cancha, fecha y horario.
- Administración de instalaciones, horarios, políticas por grado y estado de cuentas.
- Crear, editar, cancelar o eliminar eventos; inscribir y retirar equipos con integrantes de distintas compañías.
- Calendario diario/semanal, lista de espera, avisos internos y reportes.
- Clima de Santiago mediante Open-Meteo y Retrofit, independiente del servicio propio.
- Room como caché de respuestas y DataStore para preferencias del dispositivo.

## Arquitectura

```text
Android con Compose y ViewModels
         | Retrofit HTTPS
         v
Spring Boot en Render -----> PostgreSQL en Supabase

Android ---- Retrofit -----> Open-Meteo
Android ---- Room / DataStore locales
```

Spring obtiene el rol y el titular desde la cuenta autenticada y valida las operaciones. Android confirma los cambios al recibir la respuesta del servidor. La app consulta el estado al entrar a las pantallas y cada cinco segundos de espera entre consultas mientras está visible. Room no funciona como una cola de reservas sin conexión.

## Abrir y ejecutar Android

El proyecto Gradle está en `EscuelaMilitarCorregida`. Abrir esa carpeta en Android Studio, esperar la sincronización de Gradle, seleccionar el módulo `app` y pulsar Run. Usar JDK 17, Android SDK 35 y Build Tools 34.0.0.

Sin configurar variables, la app utiliza la API pública de Render: `https://escuela-militar-api-vnares94.onrender.com/`. Basta con tener internet; no se necesitan credenciales de PostgreSQL en Android ni ejecutar Spring en el computador.

Desde esa carpeta:

```bash
bash gradlew :app:assembleDebug
```

Instalar el APK generado en `app/build/outputs/apk/debug/`. Para el APK de entrega, seguir [la configuración de firma release](EscuelaMilitarCorregida/documentacion/FIRMA_APK.md).

Opcionalmente, `DEPORTES_API_URL` permite compilar contra otro servidor. Para un backend local accesible desde el emulador de Android Studio:

```bash
DEPORTES_API_URL=http://10.0.2.2:8081/ bash gradlew :app:assembleDebug
```

La variable se lee al compilar y, si está definida, reemplaza la URL de Render. Cambiarla requiere construir e instalar otra versión. Si se había definido una URL local, quitar esa variable y volver a ejecutar la app para usar Render. `.env.example` contiene una plantilla; Gradle no carga automáticamente el archivo `.env`.

## Ejecutar Spring y PostgreSQL

El servicio público ya está desplegado en [Render](https://escuela-militar-api-vnares94.onrender.com/api/v1/salud). El computador no necesita ejecutar Spring para utilizar el APK publicado. `/salud` verifica que Spring responde; una operación autenticada sobre datos verifica además el acceso a la base.

Para ejecutar una copia local, clonar [deportes-api](https://github.com/Vnares94/deportes-api-escuela-militar), entrar en su carpeta y seguir su README. Sus variables son `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` y `DATABASE_SCHEMA`; se incluye una plantilla con datos ficticios y una base de pruebas separada. Las credenciales reales de Supabase quedan fuera de Git.

## Cuentas ficticias para comprobar la app

Contraseña de demostración: **Clave123**. Son cuentas académicas ficticias.

| Perfil | Correo |
| --- | --- |
| Cadete | m.leiva@escuelamilitar.cl |
| Segundo cadete | t.riquelme@escuelamilitar.cl |
| Administración | admin@escuelamilitar.cl |

## Endpoints utilizados

Base propia: `https://escuela-militar-api-vnares94.onrender.com/`. Las rutas de datos requieren autenticación HTTP Basic sobre HTTPS; el login recibe las credenciales en su cuerpo JSON.

| Operación | Método y ruta |
| --- | --- |
| Ingresar | `POST /api/v1/auth/login` |
| Consultar datos compartidos | `GET /api/v1/estado` |
| Crear o editar instalación | `POST /api/v1/canchas`, `PUT /api/v1/canchas/{id}` |
| Solicitar reserva | `POST /api/v1/reservas` |
| Aprobar, rechazar, cancelar o reprogramar | `PATCH /api/v1/reservas/{id}/aprobar`, `/rechazar`, `/cancelar`, `/reprogramar` |
| Resolver selección | `POST /api/v1/reservas/resolver-lote` |
| Crear, editar o eliminar evento | `POST /api/v1/eventos`, `PUT` o `DELETE /api/v1/eventos/{id}` |
| Inscribir o retirar equipo | `POST /api/v1/equipos`, `DELETE /api/v1/equipos/{id}` |

API externa: `GET https://api.open-meteo.com/v1/forecast`, con coordenadas fijas de Santiago, condiciones actuales y pronóstico de tres días. No se utilizan GPS ni las credenciales del backend para consultar el clima. [Contrato restante y reglas](EscuelaMilitarCorregida/documentacion/MANUAL_TECNICO.md).

## Pruebas y documentación técnica

- [Pruebas, comandos y resultados](EscuelaMilitarCorregida/documentacion/PRUEBAS.md).
- [Cobertura y alcance del mínimo de 80 %](EscuelaMilitarCorregida/documentacion/COBERTURA_LOGICA.md).
- [Verificación del artefacto y recorrido entre dos teléfonos](EscuelaMilitarCorregida/documentacion/VERIFICACION.md).
- [Firma, keystore y evidencia del APK](EscuelaMilitarCorregida/documentacion/FIRMA_APK.md).
- [Arquitectura, datos, reglas y endpoints](EscuelaMilitarCorregida/documentacion/MANUAL_TECNICO.md).

### Evidencia del APK firmado y del keystore

![Verificación del APK y del archivo de firma](EscuelaMilitarCorregida/documentacion/evidencias/firma-release.png)

La imagen recoge resultados reales de `apksigner` y `keytool`; se conserva su salida y el certificado público. La clave `.jks` y sus contraseñas se conservan por separado para su entrega privada al docente y para futuras actualizaciones.

## Estado de la entrega

El código conserva el historial y la autoría registrados en GitHub. La evidencia de Trello está pendiente de incorporar. El ensayo físico final debe realizarse con el APK release publicado; las pruebas automatizadas y el recorrido previo entre teléfonos se distinguen en la documentación de verificación.

Este repositorio contiene código y documentación técnica de la entrega. Los materiales personales de estudio y preparación de la defensa se conservan fuera del repositorio.
