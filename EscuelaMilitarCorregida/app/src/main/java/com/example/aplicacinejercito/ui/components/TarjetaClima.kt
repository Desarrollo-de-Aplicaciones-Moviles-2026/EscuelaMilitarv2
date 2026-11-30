package com.example.aplicacinejercito.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.example.aplicacinejercito.model.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun iconoClima(codigo: Int?): ImageVector = when (codigo) {
    0, 1 -> Icons.Default.WbSunny
    51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> Icons.Default.WaterDrop
    71, 73, 75, 77, 85, 86 -> Icons.Default.AcUnit
    95, 96, 97, 99 -> Icons.Default.Thunderstorm
    else -> Icons.Default.Cloud
}
private fun grados(valor: Double?) = valor?.let { String.format(Locale.forLanguageTag("es-CL"), "%.0f°", it) } ?: "—"

@Composable
fun TarjetaClima(estado: ClimaUiState, actualizar: () -> Unit) {
    val navegador = LocalUriHandler.current
    var expandido by rememberSaveable { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val clima = estado.pronostico
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (clima != null) {
                Icon(iconoClima(clima.codigo), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Clima en Santiago", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (clima != null) Text(String.format(Locale.forLanguageTag("es-CL"), "%.1f °C · %s", clima.temperatura, descripcionClima(clima.codigo)),
                    style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onClick = actualizar, enabled = !estado.cargando) {
                Icon(Icons.Default.Refresh, "Actualizar clima")
            }
        }
        if (estado.cargando) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if (estado.pronostico == null) Text("Consultando clima…", style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (clima != null) TextButton(onClick = { expandido = !expandido }) {
                Text(if (expandido) "Ocultar pronóstico" else "Ver pronóstico", style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { navegador.openUri("https://open-meteo.com/") }) {
                Text("Datos: Open-Meteo", style = MaterialTheme.typography.labelSmall)
            }
        }
        if (clima != null && expandido) {
            clima.viento?.let { Text(String.format(Locale.forLanguageTag("es-CL"), "Viento %.0f km/h", it), style = MaterialTheme.typography.bodySmall) }
            Text("Pronóstico de tres días · mínima / máxima", style = MaterialTheme.typography.labelMedium)
            clima.dias.forEach { dia ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val hoy = Fechas.hoy()
                        Text(when (dia.fecha) { hoy -> "Hoy"; hoy.plusDays(1) -> "Mañana"; else -> Fechas.etiqueta(dia.fecha.toString()) },
                            style = MaterialTheme.typography.labelMedium)
                        Text(descripcionClima(dia.codigo), style = MaterialTheme.typography.bodySmall)
                    }
                    Text("${grados(dia.minima)} / ${grados(dia.maxima)}", style = MaterialTheme.typography.bodySmall)
                    Text(dia.probabilidadLluvia?.let { "Lluvia $it%" } ?: "Lluvia sin dato", style = MaterialTheme.typography.bodySmall)
                }
            }
            Text("Datos del ${clima.horaDatos.format(DateTimeFormatter.ofPattern("dd/MM · HH:mm"))} · hora de Chile",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { navegador.openUri("https://creativecommons.org/licenses/by/4.0/") }) {
                Text("CC BY 4.0", style = MaterialTheme.typography.labelSmall)
            }
        }
        estado.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (clima != null) Text("Se muestran los últimos datos recibidos.", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = actualizar, enabled = !estado.cargando) { Text("Reintentar clima") }
        }
      }
    }
}
