package com.example.aplicacinejercito.viewmodel

import com.example.aplicacinejercito.repository.DeportesRepository
import com.example.aplicacinejercito.repository.ReglaNegocioException
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AdminViewModelTest : FunSpec({
    val repo = mockk<DeportesRepository>(relaxed = true)
    lateinit var vm: AdminViewModel
    beforeTest { Dispatchers.setMain(UnconfinedTestDispatcher()); clearMocks(repo); vm = AdminViewModel(repo) }
    afterTest { Dispatchers.resetMain() }

    test("rechazar sin seleccion no envia una operacion") {
        vm.rechazarSeleccionadas("admin")
        coVerify(exactly = 0) { repo.resolverSolicitudes(any(), any(), any()) }
    }
    test("rechazar es directo y envia un unico lote sin formulario") {
        val ids = setOf("r1", "r2")
        coEvery { repo.resolverSolicitudes("admin", ids, false) } returns 2
        vm.cambiarSolicitudes { it.copy(seleccionadas = ids) }
        vm.rechazarSeleccionadas("admin")
        coVerify(exactly = 1) { repo.resolverSolicitudes("admin", ids, false) }
        vm.estado.value.accion.mensaje shouldBe "Solicitudes rechazadas: 2."
        vm.estado.value.solicitudes.seleccionadas shouldBe emptySet()
    }
    test("aprobar envia un solo lote y espera el numero confirmado por Spring") {
        coEvery { repo.resolverSolicitudes("admin", setOf("r1"), true) } returns 1
        vm.cambiarSolicitudes { it.copy(seleccionadas = setOf("r1")) }
        vm.aprobarSeleccionadas("admin")
        coVerify(exactly = 1) { repo.resolverSolicitudes("admin", setOf("r1"), true) }
        vm.estado.value.accion.mensaje shouldBe "Solicitudes aprobadas: 1."
    }
    test("un conflicto conserva la seleccion y muestra el mensaje para corregirla") {
        val ids = setOf("r1", "r2")
        coEvery { repo.resolverSolicitudes("admin", ids, true) } throws ReglaNegocioException("Hay solicitudes del mismo bloque.")
        vm.cambiarSolicitudes { it.copy(seleccionadas = ids) }
        vm.aprobarSeleccionadas("admin")
        vm.estado.value.solicitudes.seleccionadas shouldBe ids
        vm.estado.value.accion.error shouldBe "Hay solicitudes del mismo bloque."
    }
    test("limpiar informa cuantas solicitudes archivo el servidor") {
        coEvery { repo.archivarExpiradas("admin") } returns 3
        vm.limpiarExpiradas("admin")
        vm.estado.value.accion.mensaje shouldBe "Solicitudes expiradas archivadas: 3."
        coVerify(exactly = 1) { repo.archivarExpiradas("admin") }
    }
})
