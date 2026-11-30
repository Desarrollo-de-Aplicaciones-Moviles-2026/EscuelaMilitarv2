# Cobertura de lógica Android

La pauta exige al menos 80 % de cobertura de la lógica. En la verificación de la entrega 1.12, JaCoCo registra **1191 de 1237 líneas**, equivalentes a **96,28 %**. La tarea `verificarCoberturaLogica` aprobó el umbral global y por paquete.

| Paquete medido | Cobertura de líneas |
| --- | --- |
| repository | 97,96 % |
| model | 98,82 % |
| data | 89,68 % |
| viewmodel | 93,73 % |

Se miden model, repository, viewmodel y data. Se excluyen las pantallas Compose, navegación, Activity, Application, DatosDemostracion y las implementaciones generadas por Room. Se incluyen el modo local conservado y las conversiones de la API. Es cobertura de líneas del conjunto definido, no cobertura de toda la app ni garantía de ausencia de errores.

Desde la carpeta Android:

```bash
bash gradlew :app:verificarCoberturaLogica
```

Genera `app/build/reports/cobertura/logica/html/index.html` y `app/build/reports/cobertura/logica/cobertura.xml`. El XML utilizado en la entrega está en [evidencias/cobertura.xml](evidencias/cobertura.xml). [Resultados completos](evidencias/resultados.json).

Las pruebas contra Spring real y Open-Meteo requieren habilitar sus variables y disponer de los servicios indicados en [PRUEBAS](PRUEBAS.md). Sin ellas, esas comprobaciones optativas se omiten; no deben confundirse con las pruebas unitarias aisladas.
