package com.example.aplicacinejercito.viewmodel

import androidx.lifecycle.ViewModelStore
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.repository.*
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AppPreferenciasTest {
    private val usuario = UsuarioModel("2", "Martín", "m.leiva@escuelamilitar.cl")
    private fun prueba(bloque: suspend TestScope.(AppViewModel, DeportesRepository, PreferenciasRepository, MutableStateFlow<PreferenciasModel>) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = mockk<DeportesRepository>(relaxed = true)
        val prefs = mockk<PreferenciasRepository>(relaxed = true)
        val guardadas = MutableStateFlow(PreferenciasModel())
        every { repo.observarDatos() } returns flowOf(DatosApp(usuarios = listOf(usuario)))
        every { prefs.preferencias } returns guardadas
        val vm = AppViewModel(repo, prefs)
        val store = ViewModelStore().apply { put("app", vm) }
        try { runCurrent(); bloque(vm, repo, prefs, guardadas) }
        finally { store.clear(); runCurrent(); Dispatchers.resetMain() }
    }
    @Test fun `preferencias personales exigen sesion y se reflejan al persistir en la cuenta correcta`() = prueba { vm, repo, prefs, guardadas ->
        vm.cambiarNotificaciones(false); vm.cambiarTipoNotificacion(TipoNotificacion.EVENTOS, false); vm.guardarFoto("content://sin-sesion")
        runCurrent()
        coVerify(exactly = 0) { prefs.cambiarNotificaciones(any(), any()) }
        coVerify(exactly = 0) { prefs.cambiarTipo(any(), any(), any()) }
        coVerify(exactly = 0) { prefs.guardarFoto(any(), any()) }
        vm.ingresar(usuario); runCurrent()
        coEvery { prefs.cambiarTema(true) } coAnswers { guardadas.value = guardadas.value.copy(temaOscuro = true) }
        coEvery { prefs.cambiarNotificaciones("2", false) } coAnswers {
            guardadas.value = guardadas.value.copy(notificacionesPorUsuario = mapOf("2" to false))
        }
        coEvery { prefs.cambiarTipo("2", TipoNotificacion.EVENTOS, false) } coAnswers {
            guardadas.value = guardadas.value.copy(tiposSilenciados = mapOf("2" to setOf(TipoNotificacion.EVENTOS)))
        }
        coEvery { prefs.guardarFoto("2", "content://foto-prueba") } coAnswers {
            guardadas.value = guardadas.value.copy(fotos = mapOf("2" to "content://foto-prueba"))
        }
        vm.cambiarTema(true); vm.cambiarNotificaciones(false); vm.cambiarTipoNotificacion(TipoNotificacion.EVENTOS, false); vm.guardarFoto("content://foto-prueba")
        runCurrent()
        val actual = vm.estado.value.preferencias
        assertTrue(actual.temaOscuro)
        assertFalse(actual.generales("2"))
        assertFalse(actual.tipoActivo("2", TipoNotificacion.EVENTOS))
        assertTrue(actual.generales("otra"))
        assertEquals("content://foto-prueba", actual.fotos["2"])
        vm.cerrarSesion(); runCurrent()
        assertNull(vm.estado.value.usuario)
        coVerify { repo.cerrarSesion() }
    }
    @Test fun `fallo de persistencia muestra error y permite recuperar la preferencia`() = prueba { vm, _, prefs, guardadas ->
        coEvery { prefs.cambiarTema(true) } throws IOException("Sin espacio")
        vm.cambiarTema(true); runCurrent()
        assertEquals("No se pudo guardar la preferencia.", vm.estado.value.error)
        assertFalse(vm.estado.value.preferencias.temaOscuro)
        vm.limpiarError()
        assertNull(vm.estado.value.error)
        coEvery { prefs.cambiarTema(true) } coAnswers { guardadas.value = guardadas.value.copy(temaOscuro = true) }
        vm.cambiarTema(true); runCurrent()
        assertTrue(vm.estado.value.preferencias.temaOscuro)
    }
    @Test fun `cargar de nuevo recupera un fallo de almacenamiento sin crear otra sesion`() = prueba { vm, repo, _, _ ->
        coEvery { repo.inicializar() } throws IOException("Base local no disponible")
        vm.cargar(); runCurrent()
        assertFalse(vm.estado.value.cargando)
        assertEquals("No fue posible abrir los datos locales. Puedes reintentar.", vm.estado.value.error)
        coEvery { repo.inicializar() } returns Unit
        vm.cargar(); runCurrent()
        assertNull(vm.estado.value.error)
        assertFalse(vm.estado.value.cargando)
        assertNull(vm.estado.value.usuario)
    }
}
