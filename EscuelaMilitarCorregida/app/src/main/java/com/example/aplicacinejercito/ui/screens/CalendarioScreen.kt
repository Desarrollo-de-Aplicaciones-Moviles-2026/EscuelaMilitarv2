package com.example.aplicacinejercito.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.ui.components.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class ActividadCalendario(val titulo: String, val detalle: String, val inicio: Int, val fin: Int,
                                      val evento: Boolean, val abrir: (() -> Unit)?)

@Composable
fun CalendarioScreen(datos: DatosApp, detalle: (String) -> Unit, institucional: Boolean = false, anticipacion: Int? = null,
                     detalleEvento: ((String) -> Unit)? = null) {
    var fecha by rememberSaveable { mutableStateOf(Fechas.hoy().toString()) }
    var semanal by rememberSaveable { mutableStateOf(false) }
    val dia = Fechas.leer(fecha) ?: Fechas.hoy()
    val dias = if (semanal) CalendarioModel.diasSemana(dia) else listOf(dia)
    val maximo = anticipacion?.let { Fechas.hoy().plusDays(it.toLong()) }
    Pagina {
        ControlSegmentado(listOf("Día", "Semana"), if (semanal) 1 else 0, { semanal = it == 1 })
        if (!semanal) CampoFecha(fecha, { fecha = it }, maximo = maximo)
        else {
            val formato = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("es-CL"))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { fecha = dia.minusWeeks(1).toString() }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Semana anterior")
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${dias.first().format(formato)} – ${dias.last().format(formato)}", style = MaterialTheme.typography.titleMedium)
                    Text(dias.map { it.year }.distinct().joinToString(" / "), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { fecha = dia.plusWeeks(1).toString() },
                    enabled = maximo == null || !dias.first().plusWeeks(1).isAfter(maximo)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Semana siguiente")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                dias.forEachIndexed { indice, d ->
                    val seleccionado = d == dia
                    val hoy = d == Fechas.hoy()
                    val actividad = datos.eventos.any { it.activo && it.fecha == d.toString() } || datos.reservas.any { it.ocupaHorario && it.fecha == d.toString() }
                    Surface(onClick = { fecha = d.toString(); semanal = false }, modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.medium,
                        color = if (seleccionado) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (seleccionado) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        border = if (hoy && !seleccionado) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null) {
                        Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(listOf("Lu", "Ma", "Mi", "Ju", "Vi", "Sá", "Do")[indice], style = MaterialTheme.typography.labelSmall)
                            Text(d.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium)
                            Box(Modifier.size(4.dp).background(if (actividad) MaterialTheme.colorScheme.secondary else androidx.compose.ui.graphics.Color.Transparent,
                                androidx.compose.foundation.shape.CircleShape))
                        }
                    }
                }
            }
        }
        var hayActividades = false
        dias.forEach { d ->
            val eventos = datos.eventos.filter { it.fecha == d.toString() && it.activo }.sortedBy { it.horaInicio }
            val reservas = datos.reservas.filter { it.fecha == d.toString() && it.ocupaHorario }.sortedBy { it.horaInicio }
            if (!semanal || eventos.isNotEmpty() || reservas.isNotEmpty()) {
                if (semanal) {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                            Text(d.dayOfMonth.toString(), Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(d.format(DateTimeFormatter.ofPattern("EEEE", Locale.forLanguageTag("es-CL"))).replaceFirstChar { it.titlecase() },
                                style = MaterialTheme.typography.titleMedium)
                            Text(d.format(DateTimeFormatter.ofPattern("MMMM", Locale.forLanguageTag("es-CL"))), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (d == Fechas.hoy()) Text("Hoy", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                } else TituloSeccion(if (institucional) "Agenda institucional" else "Actividades del día")
                val actividades = eventos.map { e ->
                    val lugares = datos.eventoCanchas.filter { it.eventoId == e.id }.mapNotNull { rel -> datos.canchas.firstOrNull { it.id == rel.canchaId }?.nombre }
                    ActividadCalendario(e.nombre, (listOf(e.disciplina) + lugares).joinToString(" · "), e.horaInicio, e.horaFin, true,
                        detalleEvento?.let { abrir -> { abrir(e.id) } })
                } + reservas.map { r ->
                    val cancha = datos.canchas.firstOrNull { it.id == r.canchaId }
                    ActividadCalendario(cancha?.nombre ?: "Instalación archivada", cancha?.tipo.orEmpty(), r.horaInicio, r.horaInicio + 1, false, { detalle(r.id) })
                }
                actividades.sortedBy { it.inicio }.forEach { a ->
                    TarjetaActividadAgenda(a.titulo, a.detalle, a.inicio, a.fin, a.evento, a.abrir)
                }
                if (!semanal && eventos.isEmpty() && reservas.isEmpty()) TarjetaContenido { Text("No hay actividades para esta fecha.") }
                hayActividades = hayActividades || eventos.isNotEmpty() || reservas.isNotEmpty()
            }
        }
        if (semanal && !hayActividades) TarjetaContenido { Text("No hay actividades en esta semana.") }
    }
}
