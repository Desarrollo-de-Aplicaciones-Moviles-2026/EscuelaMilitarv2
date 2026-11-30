package com.example.aplicacinejercito.repository

import androidx.room.withTransaction
import com.example.aplicacinejercito.data.AppDao
import com.example.aplicacinejercito.data.AppDatabase
import com.example.aplicacinejercito.model.EstadoReserva
import com.example.aplicacinejercito.model.Fechas
import com.example.aplicacinejercito.model.Grado
import com.example.aplicacinejercito.model.NotificacionModel
import com.example.aplicacinejercito.model.ReservaFormulario
import com.example.aplicacinejercito.model.ReservaModel
import com.example.aplicacinejercito.model.Rol
import com.example.aplicacinejercito.model.UsuarioModel
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import java.time.Clock
import java.time.Instant

class DeportesRepositoryTest : FunSpec({
    val dao = mockk<AppDao>(relaxed = true)
    val db = mockk<AppDatabase>(relaxed = true)
    val clock = Clock.fixed(Instant.parse("2026-10-28T12:00:00Z"), Fechas.zona)
    lateinit var repositorio: DeportesRepository

    val admin = UsuarioModel("admin", "Administración", "admin@escuelamilitar.cl", rol = Rol.ADMIN)
    val cadete = UsuarioModel("ml", "Martín Leiva", "m.leiva@escuelamilitar.cl", Grado.CADETE)
    val pendiente = ReservaModel("r1", "ml", "tenis", "2026-10-29", 11, EstadoReserva.PENDIENTE, "2026-10-26")

    beforeSpec {
        // Room ejecuta el bloque dentro de una transacción; aquí basta con ejecutarlo directamente.
        mockkStatic("androidx.room.RoomDatabaseKt")
        coEvery { db.withTransaction<Any?>(any()) } coAnswers { (secondArg<suspend () -> Any?>()).invoke() }
        every { db.dao() } returns dao
        repositorio = DeportesRepository(db, clock)
    }

    beforeTest {
        clearMocks(dao, answers = true, recordedCalls = true)
        coEvery { dao.espera(any(), any(), any()) } returns emptyList()
    }

    test("solicitar una reserva con una cuenta archivada muestra el mensaje de cuenta no activa") {
        coEvery { dao.usuario("ml") } returns cadete.copy(activo = false)

        val error = shouldThrow<ReglaNegocioException> {
            repositorio.solicitarReserva("ml", ReservaFormulario("tenis", fecha = "2026-10-29", horaInicio = 11, aceptaNormas = true))
        }
        error.message shouldBe "La cuenta no está activa."
    }

    test("resolver una solicitud con un usuario que no es administrador se rechaza") {
        coEvery { dao.usuario("ml") } returns cadete

        val error = shouldThrow<ReglaNegocioException> { repositorio.resolverSolicitud("ml", "r1", true) }
        error.message shouldBe "Esta acción requiere una cuenta administradora."
    }

    test("rechazar con un motivo vacío no cambia la solicitud") {
        coEvery { dao.usuario("admin") } returns admin

        val error = shouldThrow<ReglaNegocioException> { repositorio.resolverSolicitud("admin", "r1", false, "   ") }
        error.message shouldBe "El motivo del rechazo no es válido."
        coVerify(exactly = 0) { dao.guardarReserva(any()) }
    }

    test("rechazar con motivo guarda la reserva como rechazada y envía el motivo al titular") {
        coEvery { dao.usuario("admin") } returns admin
        coEvery { dao.reserva("r1") } returns pendiente
        val notificacion = slot<NotificacionModel>()
        coEvery { dao.insertarNotificacion(capture(notificacion)) } returns Unit

        repositorio.resolverSolicitud("admin", "r1", false, "Instalación en mantenimiento")

        coVerify { dao.guardarReserva(pendiente.copy(estado = EstadoReserva.RECHAZADA)) }
        notificacion.captured.usuarioId shouldBe "ml"
        notificacion.captured.detalle shouldContain "Motivo: Instalación en mantenimiento"
    }

    test("aprobar una solicitud cuya instalación no existe no la confirma") {
        coEvery { dao.usuario("admin") } returns admin
        coEvery { dao.reserva("r1") } returns pendiente
        coEvery { dao.usuario("ml") } returns cadete
        coEvery { dao.cancha("tenis") } returns null

        val error = shouldThrow<ReglaNegocioException> { repositorio.resolverSolicitud("admin", "r1", true) }
        error.message shouldBe "La instalación no está habilitada."
        coVerify(exactly = 0) { dao.guardarReserva(any()) }
    }

    test("cancelar la reserva de otro usuario se rechaza") {
        coEvery { dao.usuario("vs") } returns UsuarioModel("vs", "Valentina Soto", "v.soto@escuelamilitar.cl", Grado.TENIENTE)
        coEvery { dao.reserva("r1") } returns pendiente.copy(estado = EstadoReserva.CONFIRMADA, fecha = "2099-01-01")

        val error = shouldThrow<ReglaNegocioException> { repositorio.cancelarReserva("vs", "r1") }
        error.message shouldBe "Solo puedes cancelar tus propias reservas."
    }
})
