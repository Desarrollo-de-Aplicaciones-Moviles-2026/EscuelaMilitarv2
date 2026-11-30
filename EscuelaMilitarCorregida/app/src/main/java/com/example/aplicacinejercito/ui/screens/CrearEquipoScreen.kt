package com.example.aplicacinejercito.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.ui.components.*

@Composable
fun CrearEquipoScreen(f: EquipoFormulario, evento: EventoModel?, datos: DatosApp, usuario: UsuarioModel,
                      accion: AccionUiState, cambiar: ((EquipoFormulario) -> EquipoFormulario) -> Unit, guardar: () -> Unit) {
    if (evento == null) { Pagina { Text("Competencia no encontrada.") }; return }
    val equipos = datos.equipos.filter { it.eventoId == evento.id }.map { it.id }.toSet()
    val inscritos = datos.integrantes.filter { it.equipoId in equipos }.map { it.usuarioId }.toSet()
    var compania by rememberSaveable(evento.id) { mutableStateOf("Todas") }
    val candidatos = datos.usuarios.filter { it.rol == Rol.USUARIO && it.activo }.sortedBy { it.nombre }
    val companias = listOf("Todas") + candidatos.map { it.compania }.distinct().sorted()
    Pagina {
        Text("Crear mi equipo", style = MaterialTheme.typography.headlineSmall)
        Text(evento.nombre)
        Text("Mínimo ${evento.minimoIntegrantes} integrantes")
        CampoTexto(f.nombre, { v -> cambiar { it.copy(nombre = v) } }, "Nombre del equipo", f.errores.nombre, habilitado = !accion.cargando)
        TituloSeccion("Integrantes (${f.integrantes.size})")
        Selector("Compañía", compania, companias, { compania = it }, !accion.cargando)
        candidatos.filter { compania == "Todas" || it.compania == compania }.forEach { miembro ->
            val capitan = miembro.id == usuario.id
            val seleccionado = miembro.id in f.integrantes
            val habilitado = !capitan && miembro.id !in inscritos && !accion.cargando
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().toggleable(
                value = seleccionado, enabled = habilitado, role = Role.Checkbox,
                onValueChange = { checked -> cambiar { it.copy(integrantes = if (checked) it.integrantes + miembro.id else it.integrantes - miembro.id) } })) {
                Checkbox(checked = seleccionado, enabled = habilitado, onCheckedChange = null)
                Column(Modifier.weight(1f)) {
                    Text(miembro.nombre + if (capitan) " · Capitán" else if (miembro.id in inscritos) " · Ya inscrito" else "")
                    Text("Compañía ${miembro.compania}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        MensajeError(f.errores.integrantes)
        Text("El capitán integra siempre el equipo. La inscripción no consume tokens personales.")
        MensajeError(accion.error)
        BotonPersonalizado("Inscribir equipo", guardar, cargando = accion.cargando)
    }
}
