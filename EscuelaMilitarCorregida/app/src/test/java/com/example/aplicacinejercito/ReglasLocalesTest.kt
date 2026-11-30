package com.example.aplicacinejercito

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.aplicacinejercito.data.AppDatabase
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.repository.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant

/** El modo local sigue en el repositorio para las reglas originales; también se mide. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class ReglasLocalesTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: DeportesRepository
    private val clock = Clock.fixed(Instant.parse("2026-10-28T12:00:00Z"), Fechas.zona)
    private val fecha = "2026-10-29"
    private val politicas = Grado.entries.map { PoliticaModel(it, 1, 3) }
    private fun reserva(cancha: String = "c1", hora: Int = 11) = ReservaFormulario(cancha, fecha = fecha, horaInicio = hora, aceptaNormas = true)
    private fun evento(cupos: String = "2", minimo: String = "2") = EventoFormulario(nombre = "Copa de prueba", fecha = fecha,
        inicio = "14", fin = "16", cupos = cupos, minimo = minimo, canchas = setOf("c1", "c2"))
    @Before fun preparar() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), AppDatabase::class.java).build()
        repo = DeportesRepository(db, clock)
        db.dao().insertarUsuarios(listOf(
            UsuarioModel("admin", "Administración", "admin@escuelamilitar.cl", rol = Rol.ADMIN),
            UsuarioModel("u", "Martín", "m.leiva@escuelamilitar.cl"),
            UsuarioModel("v", "Diego", "d.morales@escuelamilitar.cl"),
            UsuarioModel("w", "Tomás", "t.riquelme@escuelamilitar.cl", compania = "Charlie"),
            UsuarioModel("z", "Nicolás", "n.vidal@escuelamilitar.cl")
        ))
        db.dao().insertarCanchas(listOf(CanchaModel("c1", "Tenis uno", "Tenis", 8), CanchaModel("c2", "Tenis dos", "Tenis", 8)))
        db.dao().guardarPoliticas(politicas)
    }
    @After fun cerrar() { db.close() }
    @Test fun `varias pendientes admiten eleccion y la confirmacion rechaza a las demas`() = runBlocking {
        val a = repo.solicitarReserva("u", reserva())
        val b = repo.solicitarReserva("v", reserva())
        assertEquals(2, db.dao().reservas().count { it.estado == EstadoReserva.PENDIENTE })
        assertEquals(1, repo.resolverSolicitudes("admin", setOf(b), true))
        assertEquals(EstadoReserva.RECHAZADA, db.dao().reserva(a)?.estado)
        assertEquals(EstadoReserva.CONFIRMADA, db.dao().reserva(b)?.estado)
        assertEquals(0, ReglasReserva.tokensUsados(db.dao().reservas(), "u", Fechas.hoy(clock)))
        assertTrue(repo.observarDatos().first().notificaciones.any { it.usuarioId == "u" && it.titulo == "Solicitud rechazada" })
        assertNotNull(repo.solicitarReserva("u", reserva("c2", 12)))
    }
    @Test fun `lote conflictivo no modifica ninguna solicitud y un lote valido es atomico`() = runBlocking {
        val a = repo.solicitarReserva("u", reserva())
        val b = repo.solicitarReserva("v", reserva())
        val c = repo.solicitarReserva("w", reserva("c2", 12))
        val error = runCatching { repo.resolverSolicitudes("admin", setOf(c, a, b), true) }.exceptionOrNull()
        assertEquals(SolicitudesModel.MENSAJE_CONFLICTO, error?.message)
        assertTrue(db.dao().reservas().all { it.estado == EstadoReserva.PENDIENTE })
        assertEquals(2, repo.resolverSolicitudes("admin", setOf(a, c), true))
        assertEquals(EstadoReserva.RECHAZADA, db.dao().reserva(b)?.estado)
        val nueva = repo.solicitarReserva("v", reserva(hora = 13))
        assertTrue(runCatching { repo.resolverSolicitudes("admin", setOf(nueva, a), true) }.isFailure)
        assertEquals(EstadoReserva.PENDIENTE, db.dao().reserva(nueva)?.estado)
        assertTrue(runCatching { repo.resolverSolicitudes("admin", emptySet(), true) }.isFailure)
    }
    @Test fun `limpiar expira y archiva solicitudes sin borrar reservas ni consumir tokens`() = runBlocking {
        val pasada = repo.solicitarReserva("u", reserva())
        val futura = repo.solicitarReserva("v", reserva("c2", 12))
        db.dao().guardarReserva(db.dao().reserva(pasada)!!.copy(fecha = "2026-10-27"))
        assertTrue(runCatching { repo.archivarExpiradas("u") }.isFailure)
        assertEquals(1, repo.archivarExpiradas("admin"))
        assertEquals(EstadoReserva.EXPIRADA, db.dao().reserva(pasada)?.estado)
        assertTrue(db.dao().reserva(pasada)!!.archivada)
        assertEquals(EstadoReserva.PENDIENTE, db.dao().reserva(futura)?.estado)
        assertEquals(2, db.dao().reservas().size)
        assertEquals(0, repo.archivarExpiradas("admin"))
        assertNotNull(repo.solicitarReserva("u", reserva(hora = 13)))
    }
    @Test fun `rechazo en lote no pide motivo y confirmacion automatica tambien resuelve competidoras`() = runBlocking {
        val a = repo.solicitarReserva("u", reserva())
        val b = repo.solicitarReserva("v", reserva())
        assertEquals(2, repo.resolverSolicitudes("admin", setOf(a, b), false))
        val c = repo.solicitarReserva("u", reserva())
        repo.guardarPoliticas("admin", politicas.map { it.copy(requiereAprobacion = false) })
        val d = repo.solicitarReserva("v", reserva())
        assertEquals(EstadoReserva.CONFIRMADA, db.dao().reserva(d)?.estado)
        assertEquals(EstadoReserva.RECHAZADA, db.dao().reserva(c)?.estado)
    }
    @Test fun `acceso valida credenciales y cuentas archivadas con normalizacion de correo`() = runBlocking {
        assertEquals("u", repo.autenticar(" M.LEIVA@ESCUELAMILITAR.CL ", "Clave123").id)
        assertTrue(runCatching { repo.autenticar("m.leiva@escuelamilitar.cl", "Clave456") }.isFailure)
        assertTrue(runCatching { repo.autenticar("falso@escuelamilitar.cl", "Clave123") }.isFailure)
        assertTrue(runCatching { repo.autenticar("", "") }.isFailure)
        repo.cambiarEstadoUsuario("admin", "u", false)
        assertTrue(runCatching { repo.autenticar("m.leiva@escuelamilitar.cl", "Clave123") }.isFailure)
        repo.cambiarEstadoUsuario("admin", "u", true)
        assertEquals("u", repo.autenticar("m.leiva@escuelamilitar.cl", "Clave123").id)
        assertTrue(runCatching { repo.cambiarEstadoUsuario("admin", "admin", false) }.isFailure)
        assertTrue(repo.observarDatos().first().notificaciones.any { it.usuarioId == "u" && it.tipo == TipoNotificacion.CUENTA })
    }
    @Test fun `politicas completas se aplican a nuevas reservas y archivar conserva el historial`() = runBlocking {
        assertTrue(runCatching { repo.guardarPoliticas("u", politicas) }.isFailure)
        assertTrue(runCatching { repo.guardarPoliticas("admin", politicas.dropLast(1)) }.isFailure)
        assertTrue(runCatching { repo.guardarPoliticas("admin", politicas.map { it.copy(tokensSemana = 0) }) }.isFailure)
        assertEquals(politicas.toSet(), repo.observarDatos().first().politicas.toSet())
        repo.guardarPoliticas("admin", politicas.map { it.copy(requiereAprobacion = false) })
        val id = repo.solicitarReserva("u", reserva())
        val semana = db.dao().reserva(id)!!.semanaSolicitud
        assertEquals(EstadoReserva.CONFIRMADA, db.dao().reserva(id)?.estado)
        repo.cambiarEstadoUsuario("admin", "u", false)
        assertEquals(EstadoReserva.CANCELADA, db.dao().reserva(id)?.estado)
        repo.cambiarEstadoUsuario("admin", "u", true)
        assertEquals(EstadoReserva.CANCELADA, db.dao().reserva(id)?.estado)
        assertEquals(semana, db.dao().reserva(id)?.semanaSolicitud)
    }
    @Test fun `eventos bloquean varias instalaciones y cancelar mantiene equipos e informa al capitan`() = runBlocking {
        assertTrue(runCatching { repo.crearEvento("u", evento()) }.isFailure)
        val ocupada = repo.solicitarReserva("u", reserva(hora = 14))
        assertTrue(runCatching { repo.crearEvento("admin", evento()) }.isFailure)
        assertTrue(db.dao().eventos().isEmpty())
        repo.resolverSolicitud("admin", ocupada, false)
        repo.crearEvento("admin", evento())
        val e = db.dao().eventos().single()
        assertEquals(setOf("c1", "c2"), db.dao().eventoCanchas().map { it.canchaId }.toSet())
        assertTrue(runCatching { repo.crearEvento("admin", evento()) }.isFailure)
        assertTrue(runCatching { repo.solicitarReserva("u", reserva("c2", 15)) }.isFailure)
        repo.crearEquipo("u", EquipoFormulario(e.id, "Bravo", setOf("u", "v")))
        repo.cancelarEvento("admin", e.id)
        assertFalse(db.dao().evento(e.id)!!.activo)
        assertEquals(1, db.dao().equipos(e.id).size)
        assertTrue(repo.observarDatos().first().notificaciones.any { it.usuarioId == "u" && it.titulo == "Evento cancelado" })
        assertTrue(runCatching { repo.crearEquipo("w", EquipoFormulario(e.id, "Charlie", setOf("w"))) }.isFailure)
        assertTrue(runCatching { repo.cancelarEvento("admin", e.id) }.isFailure)
        assertNotNull(repo.solicitarReserva("u", reserva("c2", 15)))
    }
    @Test fun `equipos exigen integrantes validos minimo cupo y retiro del capitan o administrador`() = runBlocking {
        repo.crearEvento("admin", evento(cupos = "1"))
        val e = db.dao().eventos().single()
        assertTrue(runCatching { repo.crearEquipo("u", EquipoFormulario(e.id, "Bravo", setOf("u"))) }.isFailure)
        assertTrue(runCatching { repo.crearEquipo("u", EquipoFormulario(e.id, "Inexistente", setOf("u", "desconocido"))) }.isFailure)
        assertTrue(runCatching { repo.crearEquipo("admin", EquipoFormulario(e.id, "Administración", setOf("u", "v"))) }.isFailure)
        repo.crearEquipo("u", EquipoFormulario(e.id, "Bravo", setOf("u", "v")))
        val equipo = db.dao().equipos(e.id).single()
        assertEquals(2, db.dao().integrantes().size)
        assertTrue(runCatching { repo.crearEquipo("z", EquipoFormulario(e.id, "Otro Bravo", setOf("z", "v"))) }.isFailure)
        assertTrue(runCatching { repo.retirarEquipo("w", equipo) }.isFailure)
        assertEquals(1, db.dao().equipos(e.id).size)
        repo.retirarEquipo("admin", equipo)
        assertTrue(db.dao().equipos(e.id).isEmpty())
        assertTrue(db.dao().integrantes().isEmpty())
        repo.crearEquipo("u", EquipoFormulario(e.id, "Bravo de nuevo", setOf("u", "v")))
        repo.retirarEquipo("u", db.dao().equipos(e.id).single())
        assertTrue(db.dao().equipos(e.id).isEmpty())
    }
    @Test fun `archivar instalacion protege reservas y eventos futuros y restaurar conserva horarios`() = runBlocking {
        val id = repo.solicitarReserva("u", reserva())
        assertTrue(runCatching { repo.archivarCancha("admin", "c1", true) }.isFailure)
        assertTrue(db.dao().cancha("c1")!!.activa)
        repo.resolverSolicitud("admin", id, false)
        repo.crearEvento("admin", evento())
        val e = db.dao().eventos().single()
        assertTrue(runCatching { repo.archivarCancha("admin", "c2", true) }.isFailure)
        assertTrue(runCatching { repo.guardarCancha("admin", CanchaFormulario(id = "c2", nombre = "Tenis dos", cierre = "14", bloques = (8..13).toSet())) }.isFailure)
        repo.cancelarEvento("admin", e.id)
        val anterior = db.dao().cancha("c2")!!
        repo.archivarCancha("admin", "c2", true)
        assertFalse(db.dao().cancha("c2")!!.activa)
        assertTrue(runCatching { repo.solicitarReserva("u", reserva("c2")) }.isFailure)
        repo.archivarCancha("admin", "c2", false)
        assertEquals(anterior, db.dao().cancha("c2"))
    }
    @Test fun `editar conserva equipos protege cupos y reservas y eliminar retira sus relaciones`() = runBlocking {
        repo.crearEvento("admin", evento())
        val e = db.dao().eventos().single()
        val f = evento().copy(id = e.id)
        repo.crearEquipo("u", EquipoFormulario(e.id, "Bravo", setOf("u", "v")))
        assertTrue(runCatching { repo.actualizarEvento("u", f) }.isFailure)
        assertTrue(runCatching { repo.actualizarEvento("admin", f.copy(id = "")) }.isFailure)
        assertTrue(runCatching { repo.actualizarEvento("admin", f.copy(id = "ausente")) }.isFailure)
        assertTrue(runCatching { repo.actualizarEvento("admin", f.copy(minimo = "3")) }.isFailure)
        repo.crearEquipo("w", EquipoFormulario(e.id, "Charlie", setOf("w", "z")))
        assertTrue(runCatching { repo.actualizarEvento("admin", f.copy(cupos = "1")) }.isFailure)
        repo.actualizarEvento("admin", f.copy(nombre = "Competencia actualizada"))
        assertEquals(2, db.dao().equipos(e.id).size)
        assertEquals("Competencia actualizada", db.dao().evento(e.id)?.nombre)
        repo.solicitarReserva("u", reserva(hora = 10))
        assertTrue(runCatching { repo.actualizarEvento("admin", f.copy(inicio = "10", fin = "12")) }.isFailure)
        assertEquals(14, db.dao().evento(e.id)?.horaInicio)
        repo.actualizarEvento("admin", f.copy(inicio = "16", fin = "18", canchas = setOf("c2")))
        assertEquals(listOf(EventoCanchaModel(e.id, "c2")), db.dao().eventoCanchas())
        repo.cancelarEvento("admin", e.id)
        assertTrue(runCatching { repo.actualizarEvento("admin", f) }.isFailure)
        assertTrue(runCatching { repo.eliminarEvento("u", e.id) }.isFailure)
        repo.eliminarEvento("admin", e.id)
        assertNull(db.dao().evento(e.id))
        assertTrue(db.dao().eventoCanchas().isEmpty())
        assertTrue(db.dao().equipos(e.id).isEmpty())
        assertTrue(db.dao().integrantes().isEmpty())
        assertTrue(repo.observarDatos().first().notificaciones.any { it.titulo == "Evento eliminado" })
        assertTrue(runCatching { repo.eliminarEvento("admin", e.id) }.isFailure)
    }
    @Test fun `equipo mixto incorpora al capitan y admite integrantes de otra compania`() = runBlocking {
        repo.crearEvento("admin", evento())
        val e = db.dao().eventos().single()
        repo.crearEquipo("u", EquipoFormulario(e.id, "Equipo mixto", setOf("w")))
        assertEquals("Mixta", db.dao().equipos(e.id).single().compania)
        assertEquals(setOf("u", "w"), db.dao().integrantes().map { it.usuarioId }.toSet())
    }
    @Test fun `reprogramar conserva estado y semana y promueve al primero de espera que cumpla las reglas`() = runBlocking {
        val id = repo.solicitarReserva("u", reserva())
        repo.resolverSolicitud("admin", id, true)
        listOf("v", "w", "z").forEach { repo.alternarEspera(it, reserva()) }
        repo.alternarEspera("z", reserva()) // Salir no consume tokens.
        assertEquals(listOf("v", "w"), db.dao().espera("c1", fecha, 11).map { it.usuarioId })
        repo.alternarEspera("z", reserva())
        repo.solicitarReserva("v", reserva("c2", 12)) // Consume el token del primero.
        db.dao().guardarUsuario(db.dao().usuario("w")!!.copy(activo = false))
        repo.guardarPoliticas("admin", politicas.map { it.copy(requiereAprobacion = false) })
        val original = db.dao().reserva(id)!!
        assertTrue(runCatching { repo.reprogramarReserva("v", id, fecha, 13) }.isFailure)
        repo.reprogramarReserva("admin", id, fecha, 13)
        val cambiada = db.dao().reserva(id)!!
        assertEquals(original.estado, cambiada.estado)
        assertEquals(original.semanaSolicitud, cambiada.semanaSolicitud)
        assertEquals(13, cambiada.horaInicio)
        assertTrue(db.dao().espera("c1", fecha, 11).isEmpty())
        assertTrue(db.dao().reservas().any { it.usuarioId == "z" && it.horaInicio == 11 && it.estado == EstadoReserva.CONFIRMADA })
        val avisos = repo.observarDatos().first().notificaciones
        assertTrue(avisos.any { it.usuarioId == "v" && it.titulo == "Lista de espera procesada" })
        assertTrue(avisos.any { it.usuarioId == "w" && it.titulo == "Lista de espera procesada" })
        assertTrue(avisos.any { it.usuarioId == "z" && it.titulo == "Cupo asignado desde lista de espera" })
    }
}
