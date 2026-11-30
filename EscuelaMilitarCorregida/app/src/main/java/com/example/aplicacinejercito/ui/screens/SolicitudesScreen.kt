package com.example.aplicacinejercito.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.ui.components.*

@Composable
fun SolicitudesScreen(datos: DatosApp, filtros: SolicitudesUiState, cargando: Boolean,
                      cambiar: ((SolicitudesUiState) -> SolicitudesUiState) -> Unit,
                      aprobar: () -> Unit, rechazar: () -> Unit, limpiarExpiradas: () -> Unit) {
    val reservas = SolicitudesModel.filtrar(datos, filtros)
    val seleccionables = SolicitudesModel.seleccionables(reservas)
    val marcadas = filtros.seleccionadas.intersect(seleccionables)
    LaunchedEffect(seleccionables, filtros.seleccionadas) {
        if (marcadas != filtros.seleccionadas) cambiar { it.copy(seleccionadas = it.seleccionadas.intersect(seleccionables)) }
    }
    val todasMarcadas = seleccionables.isNotEmpty() && marcadas.size == seleccionables.size
    val nPendientes = SolicitudesModel.contarPendientes(datos)
    val nProcesadas = SolicitudesModel.contarProcesadas(datos)
    val nExpiradas = SolicitudesModel.contarExpiradas(datos)
    val pendientes = filtros.bandeja == BandejaSolicitudes.PENDIENTES
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            Pagina {
                ControlSegmentado(listOf("Pendientes ($nPendientes)", "Procesadas ($nProcesadas)", "Expiradas ($nExpiradas)"),
                    filtros.bandeja.ordinal,
                    { indice -> cambiar { it.copy(bandeja = BandejaSolicitudes.entries[indice], seleccionadas = emptySet()) } })
                if (filtros.bandeja == BandejaSolicitudes.EXPIRADAS) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("El horario de estas solicitudes ya pasó.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = limpiarExpiradas, enabled = nExpiradas > 0 && !cargando) { Text("Limpiar") }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SolicitudesModel.contarPorGrado(datos, filtros.bandeja).forEach { conteo ->
                        FiltroGrado("${conteo.etiqueta} (${conteo.cantidad})", activo = filtros.grado == conteo.clave,
                            alClick = { cambiar { it.copy(grado = conteo.clave, seleccionadas = emptySet()) } })
                    }
                }
                if (pendientes) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${marcadas.size} seleccionadas", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(if (todasMarcadas) "Quitar selección" else "Seleccionar todas",
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline,
                            modifier = Modifier.clickable(enabled = seleccionables.isNotEmpty()) {
                                cambiar { it.copy(seleccionadas = if (todasMarcadas) emptySet() else seleccionables) }
                            })
                    }
                }
                reservas.forEach { reserva ->
                    TarjetaSolicitud(reserva, datos,
                        mostrarEstado = filtros.bandeja == BandejaSolicitudes.PROCESADAS,
                        seleccionable = reserva.id in seleccionables,
                        seleccionada = reserva.id in marcadas,
                        alSeleccionar = {
                            cambiar { it.copy(seleccionadas = if (reserva.id in it.seleccionadas) it.seleccionadas - reserva.id else it.seleccionadas + reserva.id) }
                        })
                }
                if (reservas.isEmpty()) Text(when (filtros.bandeja) {
                    BandejaSolicitudes.PENDIENTES -> "No hay solicitudes por revisar."
                    BandejaSolicitudes.PROCESADAS -> "No hay solicitudes procesadas para este filtro."
                    BandejaSolicitudes.EXPIRADAS -> "No hay solicitudes expiradas para este filtro."
                })
            }
        }
        if (pendientes) BarraAccionesLote(habilitado = marcadas.isNotEmpty() && !cargando,
            alRechazar = rechazar, alAprobar = aprobar)
    }
}
