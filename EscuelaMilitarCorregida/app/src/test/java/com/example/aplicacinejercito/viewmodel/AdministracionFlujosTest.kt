package com.example.aplicacinejercito.viewmodel

import androidx.lifecycle.ViewModelStore
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.repository.*
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AdministracionFlujosTest {
    private fun prueba(bloque: suspend TestScope.(AdminViewModel, DeportesRepository) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = mockk<DeportesRepository>(relaxed = true)
        val vm = AdminViewModel(repo)
        val store = ViewModelStore().apply { put("admin", vm) }
        try { bloque(vm, repo) } finally { store.clear(); runCurrent(); Dispatchers.resetMain() }
    }
    @Test fun `instalacion valida antes de enviar y solo marca guardada al confirmarse`() = prueba { vm, repo ->
        vm.prepararCancha(null); vm.guardarCancha("admin")
        assertNotNull(vm.estado.value.cancha.errores.nombre)
        coVerify(exactly = 0) { repo.guardarCancha(any(), any()) }
        val cancha = CanchaModel("8", "Tenis", "Tenis", 8, horaApertura = 9, horaCierre = 15,
            diasActivos = Horarios.mascara(setOf(0, 2)), bloquesDisponibles = Horarios.mascara(setOf(9, 14)))
        vm.prepararCancha(cancha)
        assertEquals(setOf(1, 3), vm.estado.value.cancha.dias)
        assertEquals(setOf(9, 14), vm.estado.value.cancha.bloques)
        vm.actualizarCancha { it.copy(nombre = "Tenis renovado") }
        val respuesta = CompletableDeferred<Unit>()
        coEvery { repo.guardarCancha(any(), any()) } coAnswers { respuesta.await() }
        vm.guardarCancha("admin"); runCurrent()
        assertFalse(vm.estado.value.guardado)
        vm.actualizarCancha { it.copy(nombre = "Otro nombre") }
        assertEquals("Tenis renovado", vm.estado.value.cancha.nombre)
        respuesta.complete(Unit); runCurrent()
        assertTrue(vm.estado.value.guardado)
        vm.consumirGuardado(); vm.limpiarMensaje()
        assertFalse(vm.estado.value.guardado)
        assertEquals(AccionUiState(), vm.estado.value.accion)
        vm.archivarCancha("admin", "8", true); runCurrent()
        assertEquals("Instalación archivada.", vm.estado.value.accion.mensaje)
        vm.archivarCancha("admin", "8", false); runCurrent()
        assertEquals("Instalación restaurada.", vm.estado.value.accion.mensaje)
        coVerify { repo.archivarCancha("admin", "8", false) }
    }
    @Test fun `un evento rechazado conserva los campos y permite corregir y guardar`() = prueba { vm, repo ->
        vm.prepararEvento(); vm.guardarEvento("admin")
        assertNotNull(vm.estado.value.evento.errores.instalaciones)
        coVerify(exactly = 0) { repo.crearEvento(any(), any()) }
        vm.actualizarEvento { it.copy(nombre = "Copa", canchas = setOf("8"), minimo = "2") }
        coEvery { repo.crearEvento(any(), any()) } throws ReglaNegocioException("Existe una reserva en ese bloque.")
        vm.guardarEvento("admin"); runCurrent()
        assertFalse(vm.estado.value.guardado)
        assertEquals("Existe una reserva en ese bloque.", vm.estado.value.accion.error)
        vm.actualizarEvento { it.copy(inicio = "14", fin = "16") }
        coEvery { repo.crearEvento(any(), any()) } returns Unit
        vm.guardarEvento("admin"); runCurrent()
        assertTrue(vm.estado.value.guardado)
        vm.cancelarEvento("admin", "42"); runCurrent()
        coVerify { repo.cancelarEvento("admin", "42") }
        assertEquals("Evento cancelado.", vm.estado.value.accion.mensaje)
        vm.limpiar()
        assertEquals(AdminUiState(), vm.estado.value)
    }
    @Test fun `politicas respetan limites y no cambian mientras se estan guardando`() = prueba { vm, repo ->
        val politicas = Grado.entries.map { PoliticaModel(it, 1, 3) }
        vm.prepararPoliticas(politicas)
        vm.cambiarPolitica(Grado.CADETE, tokens = 100, dias = 100, aprobacion = false)
        assertEquals(PoliticaModel(Grado.CADETE, 20, 30, false), vm.estado.value.politicas.first { it.grado == Grado.CADETE })
        assertEquals(politicas[1], vm.estado.value.politicas[1])
        vm.cambiarPolitica(Grado.CADETE, tokens = -100, dias = -100)
        assertEquals(PoliticaModel(Grado.CADETE, 1, 1, false), vm.estado.value.politicas.first { it.grado == Grado.CADETE })
        val pendientes = vm.estado.value.politicas
        val respuesta = CompletableDeferred<Unit>()
        coEvery { repo.guardarPoliticas(any(), any()) } coAnswers { respuesta.await() }
        vm.guardarPoliticas("admin", pendientes); runCurrent()
        vm.cambiarPolitica(Grado.CADETE, tokens = 1)
        assertEquals(pendientes, vm.estado.value.politicas)
        respuesta.complete(Unit); runCurrent()
        assertEquals("Políticas guardadas.", vm.estado.value.accion.mensaje)
        coVerify { repo.guardarPoliticas("admin", pendientes) }
    }
    @Test fun `edicion carga el evento y eliminacion solo navega al confirmarse`() = prueba { vm, repo ->
        val e = EventoModel("42", "Copa", "Tenis", Fechas.hoy().plusDays(1).toString(), 10, 12, 4, 2, "Descripción")
        vm.prepararEvento(e, setOf("8", "9"))
        assertEquals("42", vm.estado.value.evento.id)
        assertEquals(setOf("8", "9"), vm.estado.value.evento.canchas)
        vm.actualizarEvento { it.copy(nombre = "Copa editada") }
        vm.guardarEvento("admin"); runCurrent()
        coVerify { repo.actualizarEvento("admin", match { it.id == "42" && it.nombre == "Copa editada" }) }
        coVerify(exactly = 0) { repo.crearEvento(any(), any()) }
        vm.consumirGuardado()
        val respuesta = CompletableDeferred<Unit>()
        coEvery { repo.eliminarEvento("admin", "42") } coAnswers { respuesta.await() }
        vm.eliminarEvento("admin", "42"); runCurrent()
        assertFalse(vm.estado.value.guardado)
        assertTrue(vm.estado.value.accion.cargando)
        respuesta.complete(Unit); runCurrent()
        assertTrue(vm.estado.value.guardado)
        assertEquals("Evento eliminado.", vm.estado.value.accion.mensaje)
    }
    @Test fun `reprogramar valida fecha y hora y conserva el formulario si Spring rechaza el bloque`() = prueba { vm, repo ->
        val reserva = ReservaModel("91", "2", "8", Fechas.hoy().plusDays(1).toString(), 11, EstadoReserva.CONFIRMADA, Fechas.semana(Fechas.hoy()))
        vm.prepararReprogramacion(reserva)
        vm.cambiarReprogramacion { it.copy(fecha = "fecha-invalida", hora = "24") }
        vm.guardarReprogramacion("admin")
        assertNotNull(vm.estado.value.reprogramacion.errores.fecha)
        assertNotNull(vm.estado.value.reprogramacion.errores.hora)
        coVerify(exactly = 0) { repo.reprogramarReserva(any(), any(), any(), any()) }
        vm.cambiarReprogramacion { it.copy(fecha = reserva.fecha, hora = "12") }
        coEvery { repo.reprogramarReserva(any(), any(), any(), any()) } throws ReglaNegocioException("Bloque ocupado.")
        vm.guardarReprogramacion("admin"); runCurrent()
        assertFalse(vm.estado.value.guardado)
        assertEquals("Bloque ocupado.", vm.estado.value.accion.error)
        vm.cambiarReprogramacion { it.copy(hora = "13") }
        coEvery { repo.reprogramarReserva(any(), any(), any(), any()) } returns Unit
        vm.guardarReprogramacion("admin"); runCurrent()
        assertTrue(vm.estado.value.guardado)
        coVerify { repo.reprogramarReserva("admin", "91", reserva.fecha, 13) }
    }
    @Test fun `un lote fallido no borra la seleccion ni informa aprobaciones parciales`() = prueba { vm, repo ->
        vm.rechazarSeleccionadas("admin"); vm.aprobarSeleccionadas("admin")
        coVerify(exactly = 0) { repo.resolverSolicitudes(any(), any(), any()) }
        val ids = linkedSetOf("91", "92")
        vm.cambiarSolicitudes { it.copy(seleccionadas = ids) }
        coEvery { repo.resolverSolicitudes("admin", ids, true) } throws ReglaNegocioException("Ya fue procesada.")
        vm.aprobarSeleccionadas("admin"); runCurrent()
        assertEquals("Ya fue procesada.", vm.estado.value.accion.error)
        assertEquals(ids, vm.estado.value.solicitudes.seleccionadas)
        assertNull(vm.estado.value.accion.mensaje)
        coEvery { repo.resolverSolicitudes("admin", ids, true) } returns 2
        vm.aprobarSeleccionadas("admin"); runCurrent()
        assertEquals("Solicitudes aprobadas: 2.", vm.estado.value.accion.mensaje)
        assertTrue(vm.estado.value.solicitudes.seleccionadas.isEmpty())
    }
    @Test fun `acciones administrativas esperan respuesta y no duplican una cancelacion en vuelo`() = prueba { vm, repo ->
        val pendiente = CompletableDeferred<Unit>()
        coEvery { repo.cancelarReserva("admin", "91") } coAnswers { pendiente.await() }
        vm.cancelarReserva("admin", "91"); runCurrent()
        vm.cancelarReserva("admin", "91")
        assertTrue(vm.estado.value.accion.cargando)
        pendiente.complete(Unit); runCurrent()
        coVerify(exactly = 1) { repo.cancelarReserva("admin", "91") }
        assertEquals("Reserva cancelada.", vm.estado.value.accion.mensaje)
        vm.resolver("admin", "92", true); runCurrent()
        coVerify { repo.resolverSolicitud("admin", "92", true, null) }
        vm.cambiarEstadoUsuario("admin", "2", false); runCurrent()
        coVerify { repo.cambiarEstadoUsuario("admin", "2", false) }
        val equipo = EquipoModel("75", "42", "2", "Bravo", "Bravo")
        vm.retirarEquipo("admin", equipo); runCurrent()
        coVerify { repo.retirarEquipo("admin", equipo) }
        assertEquals("Equipo retirado.", vm.estado.value.accion.mensaje)
    }
}
