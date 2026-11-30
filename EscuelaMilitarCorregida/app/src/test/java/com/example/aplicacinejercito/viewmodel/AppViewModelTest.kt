package com.example.aplicacinejercito.viewmodel

import androidx.lifecycle.ViewModelStore
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.repository.*
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest {
    private val usuario = UsuarioModel("2", "Martín Leiva", "m.leiva@escuelamilitar.cl")
    private fun prueba(bloque: suspend TestScope.(AppViewModel, DeportesRepository) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repositorio = mockk<DeportesRepository>(relaxed = true)
        val preferencias = mockk<PreferenciasRepository>()
        every { repositorio.observarDatos() } returns flowOf(DatosApp(usuarios = listOf(usuario)))
        every { preferencias.preferencias } returns flowOf(PreferenciasModel())
        val store = ViewModelStore()
        try {
            val app = AppViewModel(repositorio, preferencias)
            store.put("app", app)
            runCurrent()
            app.ingresar(usuario)
            runCurrent()
            bloque(app, repositorio)
        } finally { store.clear(); runCurrent(); Dispatchers.resetMain() }
    }

    @Test fun `una cuenta sin acceso vuelve al login con un aviso`() = prueba { app, repo ->
        coEvery { repo.sincronizar() } throws SesionInvalidaException("Inicia sesión con una cuenta activa.")
        app.actualizarReservas()
        runCurrent()
        assertNull(app.estado.value.usuario)
        assertEquals("Inicia sesión con una cuenta activa.", app.estado.value.avisoConexion)
        coVerify(exactly = 1) { repo.cerrarSesion() }
    }

    @Test fun `un error de red conserva la sesion y muestra los ultimos datos`() = prueba { app, repo ->
        coEvery { repo.sincronizar() } throws ReglaNegocioException("Sin respuesta del servidor.")
        app.actualizarReservas()
        runCurrent()
        assertEquals(usuario.id, app.estado.value.usuario?.id)
        assertNotNull(app.estado.value.avisoConexion)
        coVerify(exactly = 0) { repo.cerrarSesion() }
    }

    @Test fun `al recuperar conexion desaparece el aviso sin cerrar sesion`() = prueba { app, repo ->
        coEvery { repo.sincronizar() } throws ReglaNegocioException("Sin respuesta.")
        app.actualizarReservas()
        runCurrent()
        assertNotNull(app.estado.value.avisoConexion)
        coEvery { repo.sincronizar() } returns true
        app.actualizarReservas()
        runCurrent()
        assertNull(app.estado.value.avisoConexion)
        assertEquals(usuario.id, app.estado.value.usuario?.id)
    }
}
