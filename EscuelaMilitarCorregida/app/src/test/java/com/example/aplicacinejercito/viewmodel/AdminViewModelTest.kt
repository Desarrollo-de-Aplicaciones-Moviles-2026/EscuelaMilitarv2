package com.example.aplicacinejercito.viewmodel

import com.example.aplicacinejercito.model.MotivoRechazo
import com.example.aplicacinejercito.repository.DeportesRepository
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class AdminViewModelTest : FunSpec({
    val repositorio = mockk<DeportesRepository>(relaxed = true)
    lateinit var vm: AdminViewModel

    beforeTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        clearMocks(repositorio)
        vm = AdminViewModel(repositorio)
    }
    afterTest { Dispatchers.resetMain() }

    test("abrir el rechazo sin solicitudes seleccionadas no muestra el menú") {
        vm.abrirRechazo()
        vm.estado.value.solicitudes.rechazo.shouldBeNull()
    }

    test("abrir el rechazo con solicitudes seleccionadas muestra el menú con mantenimiento marcado") {
        vm.cambiarSolicitudes { it.copy(seleccionadas = setOf("r1")) }
        vm.abrirRechazo()
        vm.estado.value.solicitudes.rechazo.shouldNotBeNull().motivo shouldBe MotivoRechazo.MANTENIMIENTO
    }

    test("motivo Otro vacío muestra error y no envía el rechazo") {
        vm.cambiarSolicitudes { it.copy(seleccionadas = setOf("r1")) }
        vm.abrirRechazo()
        vm.cambiarRechazo { it.copy(motivo = MotivoRechazo.OTRO, otro = "   ") }
        vm.confirmarRechazo("admin")

        vm.estado.value.solicitudes.rechazo?.error shouldBe "Escribe el motivo del rechazo."
        coVerify(exactly = 0) { repositorio.resolverSolicitud(any(), any(), any(), any()) }
    }

    test("confirmar el rechazo envía cada solicitud con el texto del motivo y cierra el menú") {
        vm.cambiarSolicitudes { it.copy(seleccionadas = setOf("r1", "r2")) }
        vm.abrirRechazo()
        vm.cambiarRechazo { it.copy(motivo = MotivoRechazo.CUPO) }
        vm.confirmarRechazo("admin")

        coVerify(exactly = 1) { repositorio.resolverSolicitud("admin", "r1", false, "Cupo de la instalación completo") }
        coVerify(exactly = 1) { repositorio.resolverSolicitud("admin", "r2", false, "Cupo de la instalación completo") }
        vm.estado.value.solicitudes.rechazo.shouldBeNull()
    }

    test("confirmar el rechazo con Otro usa el texto escrito, sin espacios sobrantes") {
        vm.cambiarSolicitudes { it.copy(seleccionadas = setOf("r1")) }
        vm.abrirRechazo()
        vm.cambiarRechazo { it.copy(motivo = MotivoRechazo.OTRO, otro = "  Revista de tropas  ") }
        vm.confirmarRechazo("admin")

        coVerify(exactly = 1) { repositorio.resolverSolicitud("admin", "r1", false, "Revista de tropas") }
    }

    test("aprobar las seleccionadas envía aprobación sin motivo") {
        vm.cambiarSolicitudes { it.copy(seleccionadas = setOf("r1")) }
        vm.aprobarSeleccionadas("admin")

        coVerify(exactly = 1) { repositorio.resolverSolicitud("admin", "r1", true, null) }
    }

    test("cerrar el rechazo oculta el menú sin enviar nada") {
        vm.cambiarSolicitudes { it.copy(seleccionadas = setOf("r1")) }
        vm.abrirRechazo()
        vm.cerrarRechazo()

        vm.estado.value.solicitudes.rechazo.shouldBeNull()
        coVerify(exactly = 0) { repositorio.resolverSolicitud(any(), any(), any(), any()) }
    }
})
