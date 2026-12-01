# Verificación de la entrega 1.13

## Alcance

Se compila un APK release firmado con la URL HTTPS de Render. Las pruebas automatizadas se ejecutan con credenciales ficticias y una API Spring en 127.0.0.1 conectada a un esquema PostgreSQL aislado. No se utilizan las credenciales de Supabase para las pruebas destructivas o de integración.

Los resultados, el alcance de cobertura y los comandos están en [PRUEBAS](PRUEBAS.md). La versión, hash y firma están en [el resumen verificable](evidencias/resultados.json) y [la evidencia de firma](FIRMA_APK.md).

## Recorrido manual de dos teléfonos

1. Instalar el APK release en ambos teléfonos y disponer de internet. No necesitan compartir Wi-Fi.
2. En A ingresar como m.leiva@escuelamilitar.cl; en B, como admin@escuelamilitar.cl. Contraseña ficticia: Clave123.
3. En A solicitar un bloque futuro disponible dentro del límite del cadete, aceptando las normas. Debe verse Pendiente.
4. En B abrir Solicitudes y aprobar la misma fila, comprobando titular, instalación, fecha y hora.
5. Mantener A visible hasta la siguiente actualización. Debe mostrar Confirmada sin cerrar la app.

El usuario confirmó el recorrido compartido en versiones de prueba anteriores. El ensayo físico de este APK release sigue pendiente de confirmación; compilar las pruebas instrumentadas no equivale a ejecutarlas en un teléfono.

## Evidencias de colaboración

El historial real de GitHub se conserva. La evidencia de Trello está pendiente de incorporar. Este estado no debe presentarse como cumplimiento total de todos los ítems de la pauta.
