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
class LoginViewModelTest {
    private val usuario = UsuarioModel("2", "Martín Leiva", "m.leiva@escuelamilitar.cl")
    private fun prueba(bloque: suspend TestScope.(LoginViewModel, DeportesRepository) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = mockk<DeportesRepository>()
        val vm = LoginViewModel(repo)
        val store = ViewModelStore().apply { put("login", vm) }
        try { bloque(vm, repo) } finally { store.clear(); runCurrent(); Dispatchers.resetMain() }
    }
    @Test fun `campos invalidos muestran errores y al corregirlos permiten autenticar`() = prueba { vm, repo ->
        vm.ingresar()
        assertNotNull(vm.estado.value.errores.correo)
        assertNotNull(vm.estado.value.errores.clave)
        coVerify(exactly = 0) { repo.autenticar(any(), any()) }
        vm.cambiarCorreo(usuario.correo)
        vm.cambiarClave("Clave123")
        assertEquals(LoginErrores(), vm.estado.value.errores)
        coEvery { repo.autenticar(usuario.correo, "Clave123") } returns usuario
        vm.ingresar(); runCurrent()
        assertEquals(usuario, vm.estado.value.usuarioIngresado)
        assertEquals("", vm.estado.value.clave)
        assertFalse(vm.estado.value.cargando)
        vm.limpiar()
        assertEquals(LoginUiState(), vm.estado.value)
    }
    @Test fun `ingreso pendiente impide duplicar el envio y cambiar las credenciales en vuelo`() = prueba { vm, repo ->
        val respuesta = CompletableDeferred<UsuarioModel>()
        coEvery { repo.autenticar(any(), any()) } coAnswers { respuesta.await() }
        vm.cambiarCorreo(usuario.correo); vm.cambiarClave("Clave123")
        vm.ingresar(); runCurrent()
        assertTrue(vm.estado.value.cargando)
        vm.ingresar(); vm.cambiarCorreo("admin@escuelamilitar.cl"); vm.cambiarClave("Otra123")
        assertEquals(usuario.correo, vm.estado.value.correo)
        assertEquals("Clave123", vm.estado.value.clave)
        respuesta.complete(usuario); runCurrent()
        coVerify(exactly = 1) { repo.autenticar(usuario.correo, "Clave123") }
    }
    @Test fun `credenciales rechazadas conservan los campos para corregir y reintentar`() = prueba { vm, repo ->
        coEvery { repo.autenticar(any(), any()) } throws ReglaNegocioException("Correo o clave incorrectos.")
        vm.cambiarCorreo(usuario.correo); vm.cambiarClave("Clave123"); vm.ingresar(); runCurrent()
        assertNull(vm.estado.value.usuarioIngresado)
        assertEquals("Correo o clave incorrectos.", vm.estado.value.error)
        assertFalse(vm.estado.value.cargando)
        vm.cambiarClave("Clave456")
        assertNull(vm.estado.value.error)
        coEvery { repo.autenticar(usuario.correo, "Clave456") } returns usuario
        vm.ingresar(); runCurrent()
        assertEquals(usuario, vm.estado.value.usuarioIngresado)
    }
    @Test fun `un fallo inesperado no muestra detalles internos del servidor`() = prueba { vm, repo ->
        coEvery { repo.autenticar(any(), any()) } throws IllegalStateException("detalle interno")
        vm.cambiarCorreo(usuario.correo); vm.cambiarClave("Clave123"); vm.ingresar(); runCurrent()
        assertEquals("No fue posible completar la operación. Vuelve a intentarlo.", vm.estado.value.error)
        assertNull(vm.estado.value.usuarioIngresado)
    }
}
