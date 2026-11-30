package com.example.aplicacinejercito.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.ui.components.*
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DetalleEventoScreen(evento: EventoModel?, datos: DatosApp, usuario: UsuarioModel, ocupada: Boolean,
                        crearEquipo: () -> Unit, retirar: (EquipoModel) -> Unit, cancelar: () -> Unit,
                        editar: () -> Unit = {}, eliminar: () -> Unit = {}) {
    var confirmarCancelacion by rememberSaveable { mutableStateOf(false) }
    var confirmarEliminacion by rememberSaveable { mutableStateOf(false) }
    var equipoRetirar by remember { mutableStateOf<EquipoModel?>(null) }
    if (evento == null) { Pagina { Text("Evento no encontrado.") }; return }
    val equipos = datos.equipos.filter { it.eventoId == evento.id }
    val inscrito = datos.integrantes.any { i -> i.usuarioId == usuario.id && equipos.any { it.id == i.equipoId } }
    val futuro = Fechas.futuro(evento.fecha, evento.horaInicio)
    val fecha = Fechas.leer(evento.fecha)?.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", Locale.forLanguageTag("es-CL")))
        ?.replaceFirstChar { it.titlecase() } ?: evento.fecha
    val lugares = datos.eventoCanchas.filter { it.eventoId == evento.id }.mapNotNull { rel -> datos.canchas.firstOrNull { it.id == rel.canchaId }?.nombre }
    Pagina {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.SportsScore, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(evento.disciplina, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Text(evento.nombre, style = MaterialTheme.typography.headlineSmall)
        EtiquetaEstado(if (!evento.activo) "Cancelada" else if (futuro) "Inscripciones abiertas" else "Inscripciones cerradas")
        TarjetaContenido {
            DatoEvento(Icons.Default.Event, "Fecha", fecha)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            DatoEvento(Icons.Default.AccessTime, "Horario", "%02d:00 – %02d:00".format(evento.horaInicio, evento.horaFin))
            if (lugares.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DatoEvento(Icons.Default.Place, if (lugares.size == 1) "Instalación" else "Instalaciones", lugares.joinToString("\n"))
            }
        }
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Equipos inscritos", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Text("${equipos.size} / ${evento.cupoEquipos}", style = MaterialTheme.typography.titleMedium)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Integrantes por equipo", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Text("Mín. ${evento.minimoIntegrantes}", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        if (evento.descripcion.isNotBlank()) {
            TituloSeccion("Descripción")
            Text(evento.descripcion, style = MaterialTheme.typography.bodyLarge)
        }
        if (usuario.rol == Rol.USUARIO && futuro && evento.activo && !inscrito) BotonPersonalizado("Crear mi equipo", crearEquipo, habilitado = equipos.size < evento.cupoEquipos && !ocupada)
        if (inscrito) Text("Ya formas parte de un equipo inscrito en esta competencia.")
        TituloSeccion("Equipos inscritos (${equipos.size})")
        if (equipos.isEmpty()) Text("Aún no hay equipos inscritos.")
        equipos.forEach { equipo ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(equipo.nombre, style = MaterialTheme.typography.titleMedium)
                    Text("Compañía ${equipo.compania}")
                    Text("Capitán ${datos.usuarios.firstOrNull { it.id == equipo.capitanId }?.nombre.orEmpty()}")
                    datos.integrantes.filter { it.equipoId == equipo.id }.forEach { i -> Text(datos.usuarios.firstOrNull { it.id == i.usuarioId }?.nombre.orEmpty(), style = MaterialTheme.typography.bodySmall) }
                    if (futuro && (usuario.rol == Rol.ADMIN || equipo.capitanId == usuario.id)) TextButton(onClick = { equipoRetirar = equipo }, enabled = !ocupada) { Text("Retirar equipo") }
                }
            }
        }
        if (usuario.rol == Rol.ADMIN) {
            if (evento.activo && futuro) {
                BotonPersonalizado("Editar evento", editar, habilitado = !ocupada)
                OutlinedButton(onClick = { confirmarCancelacion = true }, enabled = !ocupada, modifier = Modifier.fillMaxWidth()) { Text("Cancelar evento") }
            }
            OutlinedButton(onClick = { confirmarEliminacion = true }, enabled = !ocupada, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Eliminar evento") }
        }
    }
    if (confirmarCancelacion) ConfirmarDialogo("Cancelar evento", "Se liberarán las instalaciones y se avisará a los capitanes de los equipos.", cancelar, { confirmarCancelacion = false })
    if (confirmarEliminacion) ConfirmarDialogo("Eliminar evento", "Se eliminarán este evento y sus inscripciones, se liberarán las instalaciones y se avisará a los capitanes. Esta acción no se puede deshacer.", eliminar, { confirmarEliminacion = false }, textoConfirmar = "Eliminar")
    equipoRetirar?.let { ConfirmarDialogo("Retirar equipo", "Se eliminará la inscripción de ${it.nombre} de esta competencia.", { retirar(it) }, { equipoRetirar = null }) }
}

@Composable
private fun DatoEvento(icono: ImageVector, etiqueta: String, valor: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icono, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(etiqueta, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valor, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
