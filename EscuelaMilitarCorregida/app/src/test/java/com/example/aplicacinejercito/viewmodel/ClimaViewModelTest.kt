package com.example.aplicacinejercito.viewmodel

import androidx.lifecycle.ViewModelStore
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.repository.ClimaRepository
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.time.Clock
import java.time.LocalDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class ClimaViewModelTest {
    private fun prueba(bloque: suspend TestScope.(ClimaViewModel, ClimaRepository, () -> PronosticoClima, (Long) -> Unit) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = mockk<ClimaRepository>()
        var ahora = 1795900000000L
        val reloj = mockk<Clock>()
        every { reloj.millis() } answers { ahora }
        val pronostico = { PronosticoClima(24.0, 0, 8.0, LocalDateTime.parse("2026-11-28T18:00"), emptyList(), ahora) }
        coEvery { repo.consultar() } answers { pronostico() }
        val store = ViewModelStore()
        try {
            val vm = ClimaViewModel(repo, reloj)
            store.put("clima", vm)
            bloque(vm, repo, pronostico) { ahora += it }
        } finally { store.clear(); runCurrent(); Dispatchers.resetMain() }
    }
    @Test fun `consulta muestra carga y evita duplicar peticiones simultaneas`() = prueba { vm, repo, datos, _ ->
        val pendiente = CompletableDeferred<PronosticoClima>()
        coEvery { repo.consultar() } coAnswers { pendiente.await() }
        val tarea = launch { vm.actualizar() }
        runCurrent()
        assertTrue(vm.estado.value.cargando)
        assertNull(vm.estado.value.pronostico)
        vm.actualizar(forzar = true)
        coVerify(exactly = 1) { repo.consultar() }
        pendiente.complete(datos())
        tarea.join()
        assertFalse(vm.estado.value.cargando)
        assertEquals(24.0, vm.estado.value.pronostico!!.temperatura, 0.0)
    }
    @Test fun `volver al inicio reutiliza datos quince minutos y actualizar permite pedirlos antes`() = prueba { vm, repo, _, avanzar ->
        vm.actualizar()
        avanzar(ClimaViewModel.INTERVALO_MS - 1)
        vm.actualizar()
        coVerify(exactly = 1) { repo.consultar() }
        avanzar(1)
        vm.actualizar()
        coVerify(exactly = 2) { repo.consultar() }
        vm.reintentar()
        runCurrent()
        coVerify(exactly = 3) { repo.consultar() }
    }
    @Test fun `sin internet se informa el fallo sin inventar datos y reintentar recupera el clima`() = prueba { vm, repo, datos, _ ->
        coEvery { repo.consultar() } throws IOException("Sin red")
        vm.actualizar()
        assertFalse(vm.estado.value.cargando)
        assertNull(vm.estado.value.pronostico)
        assertTrue(vm.estado.value.error!!.contains("conexión"))
        coEvery { repo.consultar() } returns datos()
        vm.reintentar()
        runCurrent()
        assertNotNull(vm.estado.value.pronostico)
        assertNull(vm.estado.value.error)
    }
    @Test fun `un error HTTP al refrescar conserva los ultimos datos y muestra un aviso`() = prueba { vm, repo, _, _ ->
        vm.actualizar()
        val antes = vm.estado.value.pronostico
        coEvery { repo.consultar() } throws HttpException(Response.error<String>(503, "{}".toResponseBody()))
        vm.actualizar(forzar = true)
        assertEquals(antes, vm.estado.value.pronostico)
        assertTrue(vm.estado.value.error!!.contains("servicio de clima"))
        assertFalse(vm.estado.value.cargando)
    }
    @Test fun `una respuesta invalida muestra un error sin transformar el dato en cero`() = prueba { vm, repo, _, _ ->
        coEvery { repo.consultar() } throws IllegalArgumentException("Sin temperatura")
        vm.actualizar()
        assertNull(vm.estado.value.pronostico)
        assertTrue(vm.estado.value.error!!.contains("datos válidos"))
    }
    @Test fun `salir de la pantalla cancela la consulta y permite consultar al volver`() = prueba { vm, repo, datos, _ ->
        coEvery { repo.consultar() } coAnswers { awaitCancellation() }
        val tarea = launch { vm.actualizar() }
        runCurrent()
        tarea.cancelAndJoin()
        assertTrue(tarea.isCancelled)
        assertFalse(vm.estado.value.cargando)
        assertNull(vm.estado.value.error)
        coEvery { repo.consultar() } returns datos()
        vm.actualizar()
        assertNotNull(vm.estado.value.pronostico)
    }
}
