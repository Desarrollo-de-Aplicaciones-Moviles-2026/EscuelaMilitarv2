package com.example.aplicacinejercito

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.aplicacinejercito.data.*
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.repository.DeportesRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ejecutar únicamente contra una API de prueba vacía con DEMO_DATA=true. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class FlujoSpringRealTest {
    @Test fun `pendiente se retira y un evento editado con equipo mixto se elimina en ambos clientes`() = runBlocking {
        val url = System.getenv("DEPORTES_TEST_API_URL")
        assumeTrue(!url.isNullOrBlank())
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dbA = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val dbB = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        fun cliente(db: AppDatabase): DeportesRepository {
            val s = SesionApi(); return DeportesRepository(db, api = crearDeportesApi(url!!, s), sesion = s)
        }
        val a = cliente(dbA); val b = cliente(dbB)
        var eid: String? = null
        try {
            val u = a.autenticar("m.leiva@escuelamilitar.cl", "Clave123")
            val admin = b.autenticar("admin@escuelamilitar.cl", "Clave123")
            val cancha = dbA.dao().observarCanchas().first().first { it.nombre == "Cancha de Tenis N.° 4" }
            val rid = a.solicitarReserva(u.id, ReservaFormulario(cancha.id, fecha = Fechas.hoy().plusDays(1).toString(), horaInicio = 11, aceptaNormas = true))
            a.cancelarReserva(u.id, rid)
            b.sincronizar()
            assertEquals(EstadoReserva.CANCELADA, dbB.dao().reserva(rid)?.estado)
            val f = EventoFormulario(nombre = "Copa gestión " + java.util.UUID.randomUUID().toString().take(8), disciplina = "Tenis",
                fecha = Fechas.hoy().plusDays(1).toString(), inicio = "14", fin = "16", minimo = "2", canchas = setOf(cancha.id))
            b.crearEvento(admin.id, f)
            eid = dbB.dao().eventos().single { it.nombre == f.nombre }.id
            a.sincronizar()
            val tomas = dbA.dao().usuarios().first { it.nombre == "Tomás Riquelme" }
            a.crearEquipo(u.id, EquipoFormulario(eid, "Equipo intercompañías", setOf(u.id, tomas.id)))
            val equipoMixto = dbA.dao().equipos(eid).single()
            assertEquals("Mixta", equipoMixto.compania)
            b.actualizarEvento(admin.id, f.copy(id = eid, nombre = "Copa editada " + eid, inicio = "15", fin = "17"))
            a.sincronizar()
            assertEquals(15, dbA.dao().evento(eid)?.horaInicio)
            assertEquals(1, dbA.dao().equipos(eid).size)
            b.eliminarEvento(admin.id, eid)
            a.sincronizar()
            assertNull(dbA.dao().evento(eid))
            assertTrue(dbA.dao().equipos(eid).isEmpty())
            assertTrue(dbA.dao().integrantes().none { it.equipoId == equipoMixto.id })
        } finally {
            try { eid?.let { b.sincronizar(); if (dbB.dao().evento(it) != null) b.eliminarEvento("", it) } }
            finally { dbA.close(); dbB.close() }
        }
    }
    @Test fun `varias pendientes llegan a administracion y la eleccion se comparte sin cambios locales optimistas`() = runBlocking {
        val url = System.getenv("DEPORTES_TEST_API_URL")
        assumeTrue("Define DEPORTES_TEST_API_URL para la prueba contra Spring real.", !url.isNullOrBlank())
        val context = ApplicationProvider.getApplicationContext<Application>()
        val bases = (1..3).map { Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build() }
        fun cliente(i: Int): DeportesRepository {
            val sesion = SesionApi()
            return DeportesRepository(bases[i], api = crearDeportesApi(url!!, sesion), sesion = sesion)
        }
        val a = cliente(0); val b = cliente(1); val admin = cliente(2)
        var primera: String? = null
        var segunda: String? = null
        try {
            val u = a.autenticar("m.leiva@escuelamilitar.cl", "Clave123")
            val v = b.autenticar("t.riquelme@escuelamilitar.cl", "Clave123")
            val jefe = admin.autenticar("admin@escuelamilitar.cl", "Clave123")
            val cancha = bases[0].dao().observarCanchas().first().first { it.nombre == "Cancha de Tenis N.° 6" }
            val f = ReservaFormulario(cancha.id, fecha = Fechas.hoy().plusDays(1).toString(), horaInicio = 16, aceptaNormas = true)
            primera = a.solicitarReserva(u.id, f)
            segunda = b.solicitarReserva(v.id, f)
            admin.sincronizar()
            assertTrue(runCatching { admin.resolverSolicitudes(jefe.id, setOf(primera, segunda), true) }.isFailure)
            assertEquals(EstadoReserva.PENDIENTE, bases[2].dao().reserva(primera)?.estado)
            assertEquals(EstadoReserva.PENDIENTE, bases[2].dao().reserva(segunda)?.estado)
            assertEquals(1, admin.resolverSolicitudes(jefe.id, setOf(segunda), true))
            assertEquals(EstadoReserva.RECHAZADA, bases[2].dao().reserva(primera)?.estado)
            a.sincronizar(); b.sincronizar()
            assertEquals(EstadoReserva.RECHAZADA, bases[0].dao().reserva(primera)?.estado)
            assertEquals(EstadoReserva.CONFIRMADA, bases[1].dao().reserva(segunda)?.estado)
            assertTrue(a.observarDatos().first().notificaciones.any { it.titulo == "Solicitud rechazada" })
            b.cancelarReserva(v.id, segunda)
        } finally {
            try {
                admin.sincronizar()
                listOfNotNull(primera, segunda).forEach { id ->
                    when (bases[2].dao().reserva(id)?.estado) {
                        EstadoReserva.PENDIENTE -> admin.resolverSolicitud("", id, false)
                        EstadoReserva.CONFIRMADA -> admin.cancelarReserva("", id)
                        else -> Unit
                    }
                }
            } finally { bases.forEach { it.close() } }
        }
    }
    @Test fun `Retrofit Room Spring PostgreSQL comparten una solicitud entre dos clientes`() = runBlocking {
        val url = System.getenv("DEPORTES_TEST_API_URL")
        assumeTrue("Define DEPORTES_TEST_API_URL para la prueba contra Spring real.", !url.isNullOrBlank())
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dbA = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val dbB = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        fun repository(db: AppDatabase): DeportesRepository {
            val sesion = SesionApi()
            return DeportesRepository(db, api = crearDeportesApi(url!!, sesion), sesion = sesion)
        }
        val cadete = repository(dbA)
        val admin = repository(dbB)
        try {
            val usuario = cadete.autenticar("m.leiva@escuelamilitar.cl", "Clave123")
            val administrador = admin.autenticar("admin@escuelamilitar.cl", "Clave123")
            val cancha = dbA.dao().observarCanchas().first()
                .first { it.nombre == "Cancha de Tenis N.° 1" }
            val id = cadete.solicitarReserva(usuario.id, ReservaFormulario(cancha.id,
                fecha = Fechas.hoy().plusDays(1).toString(), horaInicio = 11, aceptaNormas = true))
            assertEquals(EstadoReserva.PENDIENTE, dbA.dao().reserva(id)?.estado)
            admin.sincronizar()
            assertEquals(usuario.id, dbB.dao().reserva(id)?.usuarioId)
            admin.resolverSolicitud(administrador.id, id, true)
            assertEquals(EstadoReserva.CONFIRMADA, dbB.dao().reserva(id)?.estado)
            cadete.sincronizar()
            assertEquals(EstadoReserva.CONFIRMADA, dbA.dao().reserva(id)?.estado)
            assertEquals(1, dbA.dao().reservas().count { it.id == id })
            // Liberar el token para que la prueba pueda repetirse sin borrar datos.
            cadete.cancelarReserva(usuario.id, id)
        } finally { dbA.close(); dbB.close() }
    }
    @Test fun `instalaciones se crean editan archivan y restauran entre dos clientes reales`() = runBlocking {
        val url = System.getenv("DEPORTES_TEST_API_URL")
        assumeTrue("Define DEPORTES_TEST_API_URL para la prueba contra Spring real.", !url.isNullOrBlank())
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dbA = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val dbB = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        fun repository(db: AppDatabase): DeportesRepository {
            val sesion = SesionApi()
            return DeportesRepository(db, api = crearDeportesApi(url!!, sesion), sesion = sesion)
        }
        val admin = repository(dbA)
        val cadete = repository(dbB)
        val nombre = "Multicancha prueba " + java.util.UUID.randomUUID().toString().take(8)
        var nuevaId: String? = null
        try {
            val administrador = admin.autenticar("admin@escuelamilitar.cl", "Clave123")
            cadete.autenticar("m.leiva@escuelamilitar.cl", "Clave123")
            val formulario = CanchaFormulario(nombre = nombre, capacidad = "35", bloques = setOf(9, 11, 14), observaciones = "Normas de la prueba.")
            admin.guardarCancha(administrador.id, formulario)
            val creada = dbA.dao().observarCanchas().first().first { it.nombre == nombre }
            nuevaId = creada.id
            cadete.sincronizar()
            assertEquals(35, dbB.dao().cancha(creada.id)?.capacidad)
            assertEquals(setOf(9, 11, 14), Horarios.horas(dbB.dao().cancha(creada.id)!!.bloquesDisponibles))
            assertEquals("Normas de la prueba.", dbB.dao().cancha(creada.id)?.observaciones)
            admin.guardarCancha(administrador.id, formulario.copy(id = creada.id, nombre = "$nombre editada", capacidad = "42", observaciones = "Indicaciones actualizadas."))
            cadete.sincronizar()
            assertEquals(42, dbB.dao().cancha(creada.id)?.capacidad)
            assertEquals("$nombre editada", dbB.dao().cancha(creada.id)?.nombre)
            assertEquals("Indicaciones actualizadas.", dbB.dao().cancha(creada.id)?.observaciones)
            admin.archivarCancha(administrador.id, creada.id, true)
            cadete.sincronizar()
            assertFalse(dbB.dao().cancha(creada.id)!!.activa)
            admin.archivarCancha(administrador.id, creada.id, false)
            cadete.sincronizar()
            assertTrue(dbB.dao().cancha(creada.id)!!.activa)
        } finally {
            // Esta instalación es ficticia y no tiene reservas; queda archivada al terminar.
            nuevaId?.let { admin.archivarCancha("", it, true) }
            dbA.close(); dbB.close()
        }
    }

    @Test fun `politicas y archivo de usuarios se comparten y afectan a las reservas reales`() = runBlocking {
        val url = System.getenv("DEPORTES_TEST_API_URL")
        assumeTrue("Define DEPORTES_TEST_API_URL para la prueba contra Spring real.", !url.isNullOrBlank())
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dbA = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val dbB = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        fun repository(db: AppDatabase): DeportesRepository {
            val sesion = SesionApi()
            return DeportesRepository(db, api = crearDeportesApi(url!!, sesion), sesion = sesion)
        }
        val admin = repository(dbA)
        val cadete = repository(dbB)
        var adminId: String? = null
        var usuarioId: String? = null
        var originales: List<PoliticaModel> = emptyList()
        try {
            adminId = admin.autenticar("admin@escuelamilitar.cl", "Clave123").id
            usuarioId = cadete.autenticar("m.leiva@escuelamilitar.cl", "Clave123").id
            originales = dbA.dao().observarPoliticas().first()
            val nuevas = originales.map { if (it.grado == Grado.CADETE) it.copy(tokensSemana = 2, anticipacionDias = 7, requiereAprobacion = false) else it }
            admin.guardarPoliticas(adminId, nuevas)
            cadete.sincronizar()
            assertEquals(2, dbB.dao().politica(Grado.CADETE)?.tokensSemana)
            assertEquals(7, dbB.dao().politica(Grado.CADETE)?.anticipacionDias)
            assertFalse(dbB.dao().politica(Grado.CADETE)!!.requiereAprobacion)
            val cancha = dbB.dao().observarCanchas().first().first { it.nombre == "Cancha de Tenis N.° 2" }
            val reservaId = cadete.solicitarReserva(usuarioId, ReservaFormulario(cancha.id, fecha = Fechas.hoy().plusDays(4).toString(), horaInicio = 12, aceptaNormas = true))
            assertEquals(EstadoReserva.CONFIRMADA, dbB.dao().reserva(reservaId)?.estado)
            admin.cambiarEstadoUsuario(adminId, usuarioId, false)
            assertFalse(dbA.dao().usuario(usuarioId)!!.activo)
            assertEquals(EstadoReserva.CANCELADA, dbA.dao().reserva(reservaId)?.estado)
            assertTrue(runCatching { cadete.sincronizar() }.exceptionOrNull() is com.example.aplicacinejercito.repository.SesionInvalidaException)
            admin.cambiarEstadoUsuario(adminId, usuarioId, true)
            cadete.autenticar("m.leiva@escuelamilitar.cl", "Clave123")
            assertEquals(EstadoReserva.CANCELADA, dbB.dao().reserva(reservaId)?.estado)
        } finally {
            try {
                if (adminId != null && usuarioId != null) admin.cambiarEstadoUsuario(adminId, usuarioId, true)
                if (adminId != null && originales.isNotEmpty()) admin.guardarPoliticas(adminId, originales)
            } finally { dbA.close(); dbB.close() }
        }
    }


    @Test fun `eventos equipos y notificaciones se comparten entre dos clientes reales`() = runBlocking {
        val url = System.getenv("DEPORTES_TEST_API_URL")
        assumeTrue("Define DEPORTES_TEST_API_URL para la prueba contra Spring real.", !url.isNullOrBlank())
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dbA = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val dbB = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        fun repository(db: AppDatabase): DeportesRepository {
            val sesion = SesionApi()
            return DeportesRepository(db, api = crearDeportesApi(url!!, sesion), sesion = sesion)
        }
        val admin = repository(dbA)
        val cadete = repository(dbB)
        var eventoId: String? = null
        try {
            val adminId = admin.autenticar("admin@escuelamilitar.cl", "Clave123").id
            val usuarioId = cadete.autenticar("m.leiva@escuelamilitar.cl", "Clave123").id
            val canchas = dbA.dao().observarCanchas().first().filter { it.nombre in setOf("Pista Atlética", "Sala de Musculación") }.map { it.id }.toSet()
            assertEquals(2, canchas.size)
            val nombre = "Competencia " + java.util.UUID.randomUUID().toString().take(8)
            admin.crearEvento(adminId, EventoFormulario(nombre = nombre, disciplina = "Atletismo", fecha = Fechas.hoy().plusDays(1).toString(),
                inicio = "14", fin = "16", cupos = "2", minimo = "2", canchas = canchas))
            eventoId = dbA.dao().eventos().single { it.nombre == nombre }.id
            cadete.sincronizar()
            assertEquals(2, dbB.dao().eventoCanchas().count { it.eventoId == eventoId })
            assertTrue(cadete.observarDatos().first().notificaciones.any { it.titulo == "Nuevo evento" && it.tipo == TipoNotificacion.EVENTOS })
            val directorio = dbB.dao().usuarios()
            val diego = checkNotNull(directorio.firstOrNull { it.nombre == "Diego Morales" }) {
                "Falta Diego en el directorio recibido: ${directorio.map { it.nombre }}"
            }
            assertEquals("", diego.correo)
            cadete.crearEquipo(usuarioId, EquipoFormulario(eventoId = eventoId, nombre = "Bravo prueba", integrantes = setOf(usuarioId, diego.id)))
            val equipo = dbB.dao().equipos(eventoId).single()
            assertEquals(2, dbB.dao().integrantes().count { it.equipoId == equipo.id })
            admin.sincronizar()
            assertEquals(equipo, dbA.dao().equipos(eventoId).single())
            admin.cancelarEvento(adminId, eventoId)
            cadete.sincronizar()
            assertFalse(dbB.dao().evento(eventoId)!!.activo)
            assertTrue(cadete.observarDatos().first().notificaciones.any { it.titulo == "Evento cancelado" })
            cadete.retirarEquipo(usuarioId, equipo)
            admin.sincronizar()
            assertTrue(dbA.dao().equipos(eventoId).isEmpty())
        } finally {
            try {
                eventoId?.let { if (dbA.dao().evento(it)?.activo == true) admin.cancelarEvento("", it) }
            } finally { dbA.close(); dbB.close() }
        }
    }

    @Test fun `lista de espera recibe cupo pendiente y despues confirmacion con Spring real`() = runBlocking {
        val url = System.getenv("DEPORTES_TEST_API_URL")
        assumeTrue("Define DEPORTES_TEST_API_URL para la prueba contra Spring real.", !url.isNullOrBlank())
        val context = ApplicationProvider.getApplicationContext<Application>()
        val bases = (1..3).map { Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build() }
        fun repository(db: AppDatabase): DeportesRepository {
            val sesion = SesionApi()
            return DeportesRepository(db, api = crearDeportesApi(url!!, sesion), sesion = sesion)
        }
        val titular = repository(bases[0]); val espera = repository(bases[1]); val admin = repository(bases[2])
        var original: String? = null
        var asignada: String? = null
        try {
            val titularId = titular.autenticar("m.leiva@escuelamilitar.cl", "Clave123").id
            val esperaId = espera.autenticar("t.riquelme@escuelamilitar.cl", "Clave123").id
            val adminId = admin.autenticar("admin@escuelamilitar.cl", "Clave123").id
            val cancha = bases[0].dao().observarCanchas().first().first { it.nombre == "Cancha de Tenis N.° 3" }
            val f = ReservaFormulario(cancha.id, fecha = Fechas.hoy().plusDays(1).toString(), horaInicio = 13, aceptaNormas = true)
            original = titular.solicitarReserva(titularId, f)
            admin.resolverSolicitud(adminId, original, true)
            espera.sincronizar()
            espera.alternarEspera(esperaId, f)
            assertEquals(1, bases[1].dao().espera(cancha.id, f.fecha, 13).size)
            titular.cancelarReserva(titularId, original)
            espera.sincronizar()
            assertTrue(bases[1].dao().espera(cancha.id, f.fecha, 13).isEmpty())
            val nueva = bases[1].dao().reservas().single { it.usuarioId == esperaId && it.estado == EstadoReserva.PENDIENTE }
            asignada = nueva.id
            assertTrue(espera.observarDatos().first().notificaciones.any { it.titulo == "Cupo asignado desde lista de espera" })
            admin.sincronizar()
            admin.resolverSolicitud(adminId, nueva.id, true)
            espera.sincronizar()
            assertEquals(EstadoReserva.CONFIRMADA, bases[1].dao().reserva(nueva.id)?.estado)
            assertTrue(espera.observarDatos().first().notificaciones.any { it.titulo == "Reserva confirmada" })
            espera.cancelarReserva(esperaId, nueva.id)
        } finally {
            try {
                // Solo se limpian las reservas creadas por este recorrido en la API aislada.
                admin.sincronizar()
                listOfNotNull(original, asignada).forEach { id ->
                    when (bases[2].dao().reserva(id)?.estado) {
                        EstadoReserva.PENDIENTE -> admin.resolverSolicitud("", id, false)
                        EstadoReserva.CONFIRMADA -> admin.cancelarReserva("", id)
                        else -> Unit
                    }
                }
            } finally { bases.forEach { it.close() } }
        }
    }
}
