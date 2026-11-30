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
class CadeteViewModelTest {
    private fun prueba(bloque: suspend TestScope.(CadeteViewModel, DeportesRepository) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = mockk<DeportesRepository>()
        val vm = CadeteViewModel(repo)
        val store = ViewModelStore().apply { put("cadete", vm) }
        try { bloque(vm, repo) } finally { store.clear(); runCurrent(); Dispatchers.resetMain() }
    }
    private fun CadeteViewModel.formularioValido() {
        seleccionarCancha("8")
        actualizarFormulario { it.copy(fecha = Fechas.hoy().plusDays(1).toString(), horaInicio = 11, aceptaNormas = true) }
    }
    @Test fun `busqueda controla anticipacion y solicitud exige aceptar las normas`() = prueba { vm, repo ->
        vm.actualizarFormulario { it.copy(fecha = Fechas.hoy().plusDays(4).toString()) }
        assertFalse(vm.validarBusqueda(3))
        assertNotNull(vm.estado.value.formulario.errores.fecha)
        vm.actualizarFormulario { it.copy(fecha = Fechas.hoy().plusDays(1).toString()) }
        assertTrue(vm.validarBusqueda(3))
        vm.solicitar("2", 3)
        assertNotNull(vm.estado.value.formulario.errores.normas)
        coVerify(exactly = 0) { repo.solicitarReserva(any(), any()) }
    }
    @Test fun `solicitar espera el id del servidor e impide envios repetidos mientras carga`() = prueba { vm, repo ->
        val respuesta = CompletableDeferred<String>()
        coEvery { repo.solicitarReserva(any(), any()) } coAnswers { respuesta.await() }
        vm.formularioValido()
        val enviado = vm.estado.value.formulario
        vm.solicitar("2", 3); runCurrent()
        assertTrue(vm.estado.value.accion.cargando)
        assertNull(vm.estado.value.reservaCreadaId)
        vm.solicitar("2", 3); vm.seleccionarCancha("9")
        assertEquals(enviado, vm.estado.value.formulario)
        respuesta.complete("91"); runCurrent()
        assertEquals("91", vm.estado.value.reservaCreadaId)
        assertEquals("Solicitud registrada.", vm.estado.value.accion.mensaje)
        coVerify(exactly = 1) { repo.solicitarReserva("2", enviado) }
        vm.consumirCreacion(); vm.limpiarMensaje()
        assertNull(vm.estado.value.reservaCreadaId)
        assertEquals(AccionUiState(), vm.estado.value.accion)
        vm.nuevaReserva()
        assertEquals("", vm.estado.value.formulario.canchaId)
    }
    @Test fun `un conflicto de reserva conserva el formulario sin inventar un id y permite reintento`() = prueba { vm, repo ->
        vm.formularioValido()
        coEvery { repo.solicitarReserva(any(), any()) } throws ReglaNegocioException("Bloque ocupado.")
        vm.solicitar("2", 3); runCurrent()
        assertEquals("Bloque ocupado.", vm.estado.value.accion.error)
        assertFalse(vm.estado.value.accion.cargando)
        assertNull(vm.estado.value.reservaCreadaId)
        vm.actualizarFormulario { it.copy(horaInicio = 12) }
        assertNull(vm.estado.value.accion.error)
        coEvery { repo.solicitarReserva(any(), any()) } returns "92"
        vm.solicitar("2", 3); runCurrent()
        assertEquals("92", vm.estado.value.reservaCreadaId)
    }
    @Test fun `equipo incluye al capitan valida el minimo y confirma solo despues de guardar`() = prueba { vm, repo ->
        val evento = EventoModel("42", "Copa", "Tenis", Fechas.hoy().plusDays(1).toString(), 14, 16, 2, 2)
        vm.prepararEquipo(evento, "2")
        assertEquals(setOf("2"), vm.estado.value.equipo.integrantes)
        vm.crearEquipo("2")
        assertNotNull(vm.estado.value.equipo.errores.integrantes)
        coVerify(exactly = 0) { repo.crearEquipo(any(), any()) }
        vm.actualizarEquipo { it.copy(nombre = "Bravo", integrantes = setOf("2", "6")) }
        val pendiente = CompletableDeferred<Unit>()
        coEvery { repo.crearEquipo(any(), any()) } coAnswers { pendiente.await() }
        vm.crearEquipo("2"); runCurrent()
        vm.actualizarEquipo { it.copy(nombre = "Cambio en vuelo") }
        assertEquals("Bravo", vm.estado.value.equipo.nombre)
        assertFalse(vm.estado.value.equipoCreado)
        pendiente.complete(Unit); runCurrent()
        assertTrue(vm.estado.value.equipoCreado)
        assertEquals("Equipo inscrito.", vm.estado.value.accion.mensaje)
        vm.consumirCreacion()
        assertFalse(vm.estado.value.equipoCreado)
    }
    @Test fun `espera y cancelacion muestran el resultado confirmado y los errores del servidor`() = prueba { vm, repo ->
        vm.formularioValido()
        coEvery { repo.alternarEspera("2", any()) } returns "Te uniste a la lista de espera."
        vm.alternarEspera("2"); runCurrent()
        assertEquals("Te uniste a la lista de espera.", vm.estado.value.accion.mensaje)
        coEvery { repo.cancelarReserva("2", "91") } throws ReglaNegocioException("Solo se cancelan reservas confirmadas.")
        vm.cancelar("2", "91"); runCurrent()
        assertEquals("Solo se cancelan reservas confirmadas.", vm.estado.value.accion.error)
        coEvery { repo.cancelarReserva("2", "91") } returns Unit
        vm.cancelar("2", "91"); runCurrent()
        assertEquals("Reserva cancelada.", vm.estado.value.accion.mensaje)
        val equipo = EquipoModel("75", "42", "2", "Bravo", "Bravo")
        coEvery { repo.retirarEquipo("2", equipo) } returns Unit
        vm.retirarEquipo("2", equipo); runCurrent()
        assertEquals("Equipo retirado.", vm.estado.value.accion.mensaje)
    }
}
