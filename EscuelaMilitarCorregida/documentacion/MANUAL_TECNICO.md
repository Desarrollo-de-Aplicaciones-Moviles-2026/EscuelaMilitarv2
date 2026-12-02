# Manual técnico de Escuela Militar

## Componentes

La interfaz Compose presenta el estado de los ViewModels y comunica acciones. Los ViewModels coordinan validaciones y operaciones del Repository. `DeportesRepository` utiliza Retrofit para hablar con Spring y guarda las respuestas en Room; sus flujos actualizan el estado observado. `PreferenciasRepository` usa DataStore. El clima tiene API, Repository y ViewModel propios.

Spring separa controladores HTTP, servicios con reglas, repositorios JPA y entidades de PostgreSQL. Render ejecuta Spring; Supabase aloja PostgreSQL. No se utiliza Supabase Auth, Supabase Realtime ni escritura directa desde Android a Supabase.

## Autenticación y reglas

La API usa HTTP Basic sobre HTTPS y BCrypt para verificar contraseñas. Las credenciales de la sesión Android se mantienen en memoria hasta salir o terminar el proceso. Spring obtiene el actor autenticado; no acepta que Android elija el titular o el rol.

- Solo administración resuelve solicitudes y gestiona instalaciones o eventos.
- El titular puede cancelar su solicitud Pendiente o reserva Confirmada si el bloque es futuro; administración también tiene las acciones permitidas por el servicio.
- Fecha, horario, disponibilidad, normas, grado, anticipación y tokens se validan en Spring.
- Las Pendientes admiten otros solicitantes. Confirmar una rechaza automáticamente las demás pendientes de esa cancha, fecha y hora.
- Un lote con dos aprobaciones del mismo bloque se rechaza con 409. Se valida completo y se aplica dentro de una transacción.
- PostgreSQL tiene un índice único parcial sobre cancha, fecha y bloque cuando `estado = 'CONFIRMADA'`. También se aplican bloqueos y restricciones personales para coordinar peticiones simultáneas.
- Las solicitudes pendientes cuyo bloque comenzó pasan a Expiradas; la limpieza las archiva y conserva el historial.

Los estados compartidos son PENDIENTE, CONFIRMADA, RECHAZADA, CANCELADA y EXPIRADA. La API entrega identificadores numéricos y Android los adapta a sus identificadores de texto. La fecha utiliza AAAA-MM-DD y la hora de inicio es numérica en el contrato móvil.

## Actualización y persistencia

Al entrar en las pantallas y mientras la app está visible se consulta `GET /api/v1/estado`. Entre consultas se esperan cinco segundos más el tiempo de red. No es un sistema de envío push. Los cambios se muestran tras recibir respuesta de Spring y guardar el resultado en Room.

Room versión 4 conserva la caché y sus migraciones. Las preferencias de tema y avisos usan DataStore. Sin conexión se pueden conservar datos ya descargados, pero el ingreso y las escrituras compartidas requieren red. Si falta una respuesta de escritura, se consulta el estado antes de reenviar porque la operación podría haberse guardado.

Los avisos son internos a la app, no notificaciones push del sistema. El directorio de equipos permite filtrar por compañía y los equipos admiten miembros de distintas compañías. Los correos ajenos y los datos privados de reservas se filtran según la cuenta.

## Endpoints consumidos por Android

| Método | Ruta | Uso |
| --- | --- | --- |
| POST | `/api/v1/auth/login` | Acceso |
| GET | `/api/v1/estado` | Datos autorizados para la cuenta |
| POST | `/api/v1/canchas` | Crear instalación |
| PUT | `/api/v1/canchas/{id}` | Editar instalación |
| PATCH | `/api/v1/canchas/{id}/archivo` | Archivar o restaurar |
| PUT | `/api/v1/politicas/grados` | Políticas por grado |
| PATCH | `/api/v1/usuarios/{id}/estado` | Activar o archivar cuenta |
| POST | `/api/v1/reservas` | Solicitar |
| PATCH | `/api/v1/reservas/{id}/aprobar` | Aprobar |
| PATCH | `/api/v1/reservas/{id}/rechazar` | Rechazar |
| PATCH | `/api/v1/reservas/{id}/cancelar` | Cancelar |
| PATCH | `/api/v1/reservas/{id}/reprogramar` | Reprogramar |
| POST | `/api/v1/reservas/resolver-lote` | Resolver selección atómica |
| POST | `/api/v1/reservas/expiradas/archivar` | Archivar expiradas |
| POST | `/api/v1/eventos` | Crear evento |
| PUT | `/api/v1/eventos/{id}` | Editar evento |
| DELETE | `/api/v1/eventos/{id}` | Eliminar evento e inscripciones |
| PATCH | `/api/v1/eventos/{id}/cancelar` | Cancelar evento |
| POST | `/api/v1/equipos` | Inscribir equipo |
| DELETE | `/api/v1/equipos/{id}` | Retirar equipo |
| POST | `/api/v1/esperas` | Entrar en espera |
| DELETE | `/api/v1/esperas/{id}` | Salir de espera |

## API externa

`ClimaApi` consulta `https://api.open-meteo.com/v1/forecast` con latitud -33.45, longitud -70.67 y zona America/Santiago. Solicita temperatura, código meteorológico, viento, máximas, mínimas y probabilidad de lluvia. El inicio muestra una tarjeta compacta y permite desplegar el pronóstico de tres días. Se actualiza al entrar y cada quince minutos mientras el inicio está visible, con reintento manual y conservación del último resultado en memoria si falla. Su fallo no bloquea las reservas.

## Configuración

Android utiliza la API pública de Render por defecto, tanto desde Android Studio como al compilar por terminal. La variable opcional `DEPORTES_API_URL` permite reemplazar esa dirección al compilar, por ejemplo para probar con Spring local. Su `.env.example` es una plantilla y Gradle no lo carga automáticamente. Spring recibe `DATABASE_URL` en formato JDBC, `DATABASE_USER`, `DATABASE_PASSWORD`, `DATABASE_SCHEMA`, `DEMO_DATA` y `PORT`. Flyway controla las migraciones del servidor y Hibernate valida la estructura. Usar una base aislada y datos ficticios en las pruebas.

Servicio de demostración: https://escuela-militar-api-vnares94.onrender.com/. Código del backend y arranque local: https://github.com/Vnares94/deportes-api-escuela-militar. En Render puede existir una espera de arranque; `/salud` solo confirma la respuesta del servicio. La lectura o escritura autenticada verifica el recorrido con la base.
