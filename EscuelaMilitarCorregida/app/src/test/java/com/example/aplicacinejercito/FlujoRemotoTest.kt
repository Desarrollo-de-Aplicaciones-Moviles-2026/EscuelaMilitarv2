package com.example.aplicacinejercito

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.aplicacinejercito.data.*
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.repository.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import okhttp3.Credentials
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class FlujoRemotoTest {
    private lateinit var server: MockWebServer
    private lateinit var db: AppDatabase
    private lateinit var repo: DeportesRepository
    private lateinit var sesion: SesionApi
    private val usuario = """{"id":2,"nombre":"Martín Leiva","correo":"m.leiva@escuelamilitar.cl","rol":"CADETE","grado":"CADETE","compania":"Bravo","activo":true}"""
    private val admin = """{"id":1,"nombre":"Administración","correo":"admin@escuelamilitar.cl","rol":"ADMIN","grado":"CADETE","compania":"Administración","activo":true}"""
    private fun reserva(estado: String) = """{"id":91,"usuarioId":2,"canchaId":8,"fecha":"2026-11-29","horaInicio":11,"estado":"$estado","semanaSolicitud":"2026-11-23"}"""
    private fun cancha(id: Long = 8, nombre: String = "Cancha de Tenis N.° 1", activa: Boolean = true,
        observaciones: String = "Respetar las indicaciones.") = """{"id":$id,"nombre":"$nombre","tipo":"Cancha de tenis","capacidad":8,"estado":"HABILITADA","horaApertura":8,"horaCierre":18,"activa":$activa,"diasActivos":127,"bloquesDisponibles":261888,"observaciones":"$observaciones"}"""
    private fun snapshot(estado: String? = null, esAdmin: Boolean = false, instalacion: String = cancha()) = """{
        "usuario":${if (esAdmin) admin else usuario},"usuarios":[$usuario${if (esAdmin) ",$admin" else ""}],
        "canchas":[$instalacion],
        "reservas":[${estado?.let { reserva(it) }.orEmpty()}],
        "politicas":[{"grado":"CADETE","tokensSemana":1,"anticipacionDias":3,"requiereAprobacion":true}],"eventos":[]
    }"""
    @Before fun preparar() {
        server = MockWebServer().apply { start() }
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), AppDatabase::class.java).build()
        sesion = SesionApi()
        repo = DeportesRepository(db, api = crearDeportesApi(server.url("/").toString(), sesion), sesion = sesion)
    }
    @After fun cerrar() { db.close(); server.shutdown() }
    private fun respuesta(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body).addHeader("Content-Type", "application/json")
    private suspend fun ingresar(estado: String? = null, esAdmin: Boolean = false) {
        server.enqueue(respuesta(if (esAdmin) admin else usuario))
        server.enqueue(respuesta(snapshot(estado, esAdmin)))
        repo.autenticar(if (esAdmin) "admin@escuelamilitar.cl" else "m.leiva@escuelamilitar.cl", "Clave123")
        assertEquals("/api/v1/auth/login", server.takeRequest().path)
        val consulta = server.takeRequest()
        assertEquals("/api/v1/estado", consulta.path)
        assertEquals(Credentials.basic(if (esAdmin) "admin@escuelamilitar.cl" else "m.leiva@escuelamilitar.cl", "Clave123"), consulta.getHeader("Authorization"))
    }
    @Test fun `login obtiene cuenta desde Spring y no crea solicitudes ficticias`() = runBlocking {
        repo.inicializar()
        assertTrue(db.dao().reservas().isEmpty())
        assertTrue(db.dao().usuarios().isEmpty())
        ingresar()
        assertEquals("2", sesion.usuarioId)
        assertEquals("Martín Leiva", db.dao().usuario("2")?.nombre)
        assertEquals("Cancha de Tenis N.° 1", db.dao().cancha("8")?.nombre)
        repo.cerrarSesion()
        assertNull(sesion.autorizacion)
        assertFalse(repo.sincronizar())
    }
    @Test fun `login espera el arranque del servicio sin repetir la peticion`() = runBlocking {
        server.enqueue(respuesta(usuario).setHeadersDelay(16, java.util.concurrent.TimeUnit.SECONDS))
        server.enqueue(respuesta(snapshot()).setHeadersDelay(12, java.util.concurrent.TimeUnit.SECONDS))
        val cuenta = repo.autenticar("m.leiva@escuelamilitar.cl", "Clave123")
        assertEquals("2", cuenta.id)
        assertEquals(2, server.requestCount) // Un login y una consulta del estado; sin reenvíos.
        assertEquals("/api/v1/auth/login", server.takeRequest().path)
        assertEquals("/api/v1/estado", server.takeRequest().path)
    }
    @Test fun `crear envia hora numerica y guarda solo la reserva pendiente devuelta por Spring`() = runBlocking {
        ingresar()
        server.enqueue(respuesta(reserva("PENDIENTE"), 201))
        val id = repo.solicitarReserva("2", ReservaFormulario("8", fecha = "2026-11-29", horaInicio = 11, aceptaNormas = true))
        assertEquals("91", id)
        assertEquals(EstadoReserva.PENDIENTE, db.dao().reserva(id)?.estado)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/reservas", request.path)
        val body = JSONObject(request.body.readUtf8())
        assertEquals(8L, body.getLong("canchaId"))
        assertEquals(11, body.getInt("horaInicio"))
        assertFalse(body.has("usuarioId"))
        assertFalse(body.has("estado"))
    }
    @Test fun `lote remoto conserva cache ante conflicto y aplica tambien rechazos automaticos`() = runBlocking {
        ingresar("PENDIENTE", esAdmin = true)
        server.enqueue(respuesta("""{"mensaje":"No puedes aprobar dos solicitudes del mismo bloque."}""", 409))
        assertTrue(runCatching { repo.resolverSolicitudes("1", setOf("91"), true) }.isFailure)
        assertEquals(EstadoReserva.PENDIENTE, db.dao().reserva("91")?.estado)
        val request = server.takeRequest()
        assertEquals("/api/v1/reservas/resolver-lote", request.path)
        assertEquals(91L, JSONObject(request.body.readUtf8()).getJSONArray("ids").getLong(0))
        val otra = reserva("RECHAZADA").replace("\"id\":91", "\"id\":92")
        server.enqueue(respuesta("""{"reservas":[${reserva("CONFIRMADA")},$otra],"procesadas":1}"""))
        assertEquals(1, repo.resolverSolicitudes("1", setOf("91"), true))
        assertEquals(EstadoReserva.CONFIRMADA, db.dao().reserva("91")?.estado)
        assertEquals(EstadoReserva.RECHAZADA, db.dao().reserva("92")?.estado)
    }
    @Test fun `limpiar expiradas guarda la respuesta archivada sin eliminar el historial`() = runBlocking {
        ingresar("EXPIRADA", esAdmin = true)
        server.enqueue(respuesta("""{"mensaje":"Acción no permitida."}""", 403))
        assertTrue(runCatching { repo.archivarExpiradas("1") }.isFailure)
        assertFalse(db.dao().reserva("91")!!.archivada)
        server.takeRequest()
        val archivada = reserva("EXPIRADA").dropLast(1) + ",\"archivada\":true}"
        server.enqueue(respuesta("[$archivada]"))
        assertEquals(1, repo.archivarExpiradas("1"))
        assertTrue(db.dao().reserva("91")!!.archivada)
        assertEquals("/api/v1/reservas/expiradas/archivar", server.takeRequest().path)
        assertEquals(1, db.dao().reservas().size)
    }
    @Test fun `conflicto del servidor conserva cache y no inventa una reserva local`() = runBlocking {
        ingresar()
        server.enqueue(respuesta("""{"mensaje":"El bloque está ocupado."}""", 409))
        val error = runCatching { repo.solicitarReserva("2", ReservaFormulario("8", fecha = "2026-11-29", horaInicio = 11, aceptaNormas = true)) }.exceptionOrNull()
        assertTrue(error is ReglaNegocioException)
        assertEquals("El bloque está ocupado.", error?.message)
        assertTrue(db.dao().reservas().isEmpty())
    }
    @Test fun `segundo telefono actualiza la misma fila sin duplicarla`() = runBlocking {
        ingresar("PENDIENTE")
        server.enqueue(respuesta(snapshot("CONFIRMADA")))
        assertTrue(repo.sincronizar())
        assertEquals("GET", server.takeRequest().method)
        assertEquals(1, db.dao().reservas().size)
        assertEquals(EstadoReserva.CONFIRMADA, db.dao().reserva("91")?.estado)
    }
    @Test fun `aprobar espera la respuesta y un rechazo HTTP mantiene pendiente`() = runBlocking {
        ingresar("PENDIENTE", esAdmin = true)
        server.enqueue(respuesta("""{"mensaje":"Esta acción requiere administración."}""", 403))
        assertTrue(runCatching { repo.resolverSolicitud("1", "91", true) }.isFailure)
        assertEquals(EstadoReserva.PENDIENTE, db.dao().reserva("91")?.estado)
        server.enqueue(respuesta(reserva("CONFIRMADA")))
        repo.resolverSolicitud("1", "91", true)
        assertEquals(EstadoReserva.CONFIRMADA, db.dao().reserva("91")?.estado)
    }
    @Test fun `sin respuesta de red no se guarda una reserva local ni se reintenta el envio`() = runBlocking {
        ingresar()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        assertTrue(runCatching { repo.solicitarReserva("2", ReservaFormulario("8", fecha = "2026-11-29", horaInicio = 11, aceptaNormas = true)) }.isFailure)
        assertTrue(db.dao().reservas().isEmpty())
        assertEquals(3, server.requestCount)
    }
    @Test fun `crear instalacion envia todos los campos y usa el id y nombre de la respuesta`() = runBlocking {
        ingresar(esAdmin = true)
        server.enqueue(respuesta(cancha(id = 170, nombre = "Nombre validado por Spring"), 201))
        repo.guardarCancha("1", CanchaFormulario(nombre = "Nombre del formulario", capacidad = "25",
            apertura = "9", cierre = "15", dias = setOf(1, 3), bloques = setOf(9, 14), observaciones = "Normas nuevas."))
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/canchas", request.path)
        val body = JSONObject(request.body.readUtf8())
        assertEquals(25, body.getInt("capacidad"))
        assertEquals(9, body.getInt("horaApertura"))
        assertEquals(15, body.getInt("horaCierre"))
        assertEquals(5, body.getInt("diasActivos"))
        assertEquals((1 shl 9) or (1 shl 14), body.getInt("bloquesDisponibles"))
        assertEquals("Normas nuevas.", body.getString("observaciones"))
        assertFalse(body.has("adminId"))
        assertEquals("Nombre validado por Spring", db.dao().cancha("170")?.nombre)
    }
    @Test fun `editar instalacion actualiza la fila recibida desde Spring`() = runBlocking {
        ingresar(esAdmin = true)
        server.enqueue(respuesta(cancha(nombre = "Tenis renovado", observaciones = "Entrar con calzado deportivo.")))
        repo.guardarCancha("1", CanchaFormulario(id = "8", nombre = "Tenis renovado"))
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/v1/canchas/8", request.path)
        assertEquals("Tenis renovado", db.dao().cancha("8")?.nombre)
        assertEquals("Entrar con calzado deportivo.", db.dao().cancha("8")?.observaciones)
    }
    @Test fun `archivar y restaurar reflejan las respuestas del servidor`() = runBlocking {
        ingresar(esAdmin = true)
        server.enqueue(respuesta(cancha(activa = false)))
        repo.archivarCancha("1", "8", true)
        assertFalse(db.dao().cancha("8")!!.activa)
        val archivo = server.takeRequest()
        assertEquals("PATCH", archivo.method)
        assertEquals("/api/v1/canchas/8/archivo", archivo.path)
        assertTrue(JSONObject(archivo.body.readUtf8()).getBoolean("archivar"))
        server.enqueue(respuesta(cancha(activa = true)))
        repo.archivarCancha("1", "8", false)
        assertTrue(db.dao().cancha("8")!!.activa)
        assertFalse(JSONObject(server.takeRequest().body.readUtf8()).getBoolean("archivar"))
    }
    @Test fun `errores de permisos o compromisos conservan los datos de la instalacion`() = runBlocking {
        ingresar(esAdmin = true)
        val anterior = db.dao().cancha("8")
        server.enqueue(respuesta("""{"mensaje":"Esta acción requiere administración."}""", 403))
        val error = runCatching { repo.guardarCancha("1", CanchaFormulario(id = "8", nombre = "Cambio rechazado")) }.exceptionOrNull()
        assertEquals("Esta acción requiere administración.", error?.message)
        assertEquals(anterior, db.dao().cancha("8"))
        server.enqueue(respuesta("""{"mensaje":"Hay reservas futuras."}""", 409))
        assertTrue(runCatching { repo.archivarCancha("1", "8", true) }.isFailure)
        assertEquals(anterior, db.dao().cancha("8"))
    }
    @Test fun `consultar cambios de otro telefono actualiza nombre indicaciones y archivo`() = runBlocking {
        ingresar(esAdmin = true)
        server.enqueue(respuesta(snapshot(esAdmin = true, instalacion = cancha(nombre = "Nombre compartido", activa = false, observaciones = "Indicaciones compartidas."))))
        repo.sincronizar()
        val actual = db.dao().cancha("8")!!
        assertEquals("Nombre compartido", actual.nombre)
        assertEquals("Indicaciones compartidas.", actual.observaciones)
        assertFalse(actual.activa)
    }
    @Test fun `un fallo de red al crear instalacion no crea una copia local`() = runBlocking {
        ingresar(esAdmin = true)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        assertTrue(runCatching { repo.guardarCancha("1", CanchaFormulario(nombre = "Instalación sin respuesta")) }.isFailure)
        assertEquals(1, db.dao().observarCanchas().first().size)
        assertEquals(3, server.requestCount)
    }

    private fun politicasJson(tokens: Int = 2) = """[{"grado":"CADETE","tokensSemana":$tokens,"anticipacionDias":7,"requiereAprobacion":false},{"grado":"CABO","tokensSemana":2,"anticipacionDias":7,"requiereAprobacion":true},{"grado":"TENIENTE","tokensSemana":3,"anticipacionDias":14,"requiereAprobacion":true}]"""
    private fun politicasFormulario() = listOf(PoliticaModel(Grado.CADETE, 3, 7, false), PoliticaModel(Grado.CABO, 2, 7), PoliticaModel(Grado.TENIENTE, 3, 14))

    @Test fun `guardar politicas envia todos los grados y conserva los valores confirmados por Spring`() = runBlocking {
        ingresar(esAdmin = true)
        server.enqueue(respuesta(politicasJson()))
        repo.guardarPoliticas("1", politicasFormulario())
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/v1/politicas/grados", request.path)
        assertEquals(3, JSONObject(request.body.readUtf8()).getJSONArray("politicas").length())
        assertEquals(2, db.dao().politica(Grado.CADETE)?.tokensSemana)
        assertFalse(db.dao().politica(Grado.CADETE)!!.requiereAprobacion)
    }
    @Test fun `un error de validacion no modifica las politicas guardadas`() = runBlocking {
        ingresar(esAdmin = true)
        val anterior = db.dao().politica(Grado.CADETE)
        server.enqueue(respuesta("""{"mensaje":"Usa entre 1 y 20 tokens."}""", 400))
        assertTrue(runCatching { repo.guardarPoliticas("1", politicasFormulario()) }.isFailure)
        assertEquals(anterior, db.dao().politica(Grado.CADETE))
    }
    @Test fun `archivar cuenta actualiza el usuario y las reservas devueltas en una transaccion`() = runBlocking {
        ingresar("PENDIENTE", esAdmin = true)
        val archivado = usuario.replace("\"activo\":true", "\"activo\":false")
        server.enqueue(respuesta("""{"usuario":$archivado,"reservas":[${reserva("CANCELADA")}]}"""))
        repo.cambiarEstadoUsuario("1", "2", false)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v1/usuarios/2/estado", request.path)
        assertFalse(JSONObject(request.body.readUtf8()).getBoolean("activo"))
        assertFalse(db.dao().usuario("2")!!.activo)
        assertEquals(EstadoReserva.CANCELADA, db.dao().reserva("91")?.estado)
        server.enqueue(respuesta("""{"usuario":$usuario,"reservas":[${reserva("CANCELADA")}]}"""))
        repo.cambiarEstadoUsuario("1", "2", true)
        assertTrue(db.dao().usuario("2")!!.activo)
        assertEquals(EstadoReserva.CANCELADA, db.dao().reserva("91")?.estado)
    }
    @Test fun `un error de permisos al archivar conserva la cuenta y sus reservas`() = runBlocking {
        ingresar("PENDIENTE", esAdmin = true)
        server.enqueue(respuesta("""{"mensaje":"Esta acción requiere administración."}""", 403))
        assertTrue(runCatching { repo.cambiarEstadoUsuario("1", "2", false) }.isFailure)
        assertTrue(db.dao().usuario("2")!!.activo)
        assertEquals(EstadoReserva.PENDIENTE, db.dao().reserva("91")?.estado)
    }
    @Test fun `la consulta detecta que la sesion ya no tiene acceso`() = runBlocking {
        ingresar("PENDIENTE")
        server.enqueue(respuesta("""{"mensaje":"Inicia sesión con una cuenta activa."}""", 401))
        val error = runCatching { repo.sincronizar() }.exceptionOrNull()
        assertTrue(error is SesionInvalidaException)
        assertEquals("Inicia sesión con una cuenta activa.", error?.message)
    }


    private fun evento(activo: Boolean = true) = """{"id":42,"titulo":"Evento validado","descripcion":"Descripción compartida","disciplina":"Tenis","fecha":"${Fechas.hoy().plusDays(1)}","horaInicio":10,"horaFin":12,"cupoEquipos":4,"minimoIntegrantes":2,"activo":$activo,"canchaIds":[8,9]}"""
    private val equipoRemoto = """{"id":75,"eventoId":42,"capitanId":2,"nombre":"Bravo validado","compania":"Bravo","integrantes":[2,6]}"""
    private val esperaRemota = """{"id":80,"usuarioId":2,"canchaId":8,"fecha":"2026-11-29","horaInicio":11,"creadaEn":1795940000000}"""
    private val avisoRemoto = """{"id":90,"usuarioId":2,"titulo":"Cupo asignado desde lista de espera","detalle":"Se consumió un token.","creadoEn":1795940000000,"tipo":"LISTA_ESPERA"}"""
    private fun estadoCompleto(conDatos: Boolean = true) = JSONObject(snapshot()).apply {
        put("eventos", org.json.JSONArray("[${evento()}]"))
        put("equipos", org.json.JSONArray(if (conDatos) "[$equipoRemoto]" else "[]"))
        put("esperas", org.json.JSONArray(if (conDatos) "[$esperaRemota]" else "[]"))
        put("notificaciones", org.json.JSONArray(if (conDatos) "[$avisoRemoto]" else "[]"))
    }.toString()

    @Test fun `evento envia varias instalaciones y conserva todos los datos de Spring al crear y cancelar`() = runBlocking {
        ingresar(esAdmin = true)
        server.enqueue(respuesta(evento(), 201))
        repo.crearEvento("1", EventoFormulario(nombre = "Evento del formulario", fecha = Fechas.hoy().plusDays(1).toString(),
            inicio = "10", fin = "12", cupos = "4", minimo = "2", canchas = setOf("8", "9")))
        val request = server.takeRequest()
        assertEquals("/api/v1/eventos", request.path)
        val body = JSONObject(request.body.readUtf8())
        assertEquals(2, body.getJSONArray("canchaIds").length())
        assertFalse(body.has("adminId"))
        assertEquals("Evento validado", db.dao().evento("42")?.nombre)
        assertEquals("Tenis", db.dao().evento("42")?.disciplina)
        assertEquals(2, db.dao().eventoCanchas().size)
        server.enqueue(respuesta(evento(false)))
        repo.cancelarEvento("1", "42")
        assertEquals("/api/v1/eventos/42/cancelar", server.takeRequest().path)
        assertFalse(db.dao().evento("42")!!.activo)
        assertEquals(2, db.dao().eventoCanchas().size)
    }

    @Test fun `crear equipo usa la respuesta de Spring y retirarlo elimina sus integrantes de Room`() = runBlocking {
        ingresar()
        server.enqueue(respuesta(equipoRemoto, 201))
        repo.crearEquipo("2", EquipoFormulario(eventoId = "42", nombre = "Bravo", integrantes = setOf("2", "6")))
        val request = server.takeRequest()
        assertEquals("/api/v1/equipos", request.path)
        val body = JSONObject(request.body.readUtf8())
        assertFalse(body.has("capitanId"))
        assertFalse(body.has("usuarioId"))
        val equipo = db.dao().equipos("42").single()
        assertEquals("Bravo validado", equipo.nombre)
        assertEquals("2", equipo.capitanId)
        assertEquals(2, db.dao().integrantes().size)
        server.enqueue(MockResponse().setResponseCode(204))
        repo.retirarEquipo("2", equipo)
        assertEquals("DELETE", server.takeRequest().method)
        assertTrue(db.dao().equipos("42").isEmpty())
        assertTrue(db.dao().integrantes().isEmpty())
    }
    @Test fun `editar y eliminar evento usan Spring y conservan Room ante un fallo`() = runBlocking {
        ingresar(esAdmin = true)
        server.enqueue(respuesta(estadoCompleto()))
        repo.sincronizar(); server.takeRequest()
        val f = EventoFormulario(id = "42", nombre = "Edición", fecha = Fechas.hoy().plusDays(1).toString(),
            inicio = "10", fin = "12", cupos = "4", minimo = "2", canchas = setOf("9"))
        server.enqueue(respuesta("""{"mensaje":"Hay una reserva en ese horario."}""", 409))
        assertTrue(runCatching { repo.actualizarEvento("1", f) }.isFailure)
        assertEquals("PUT", server.takeRequest().method)
        assertEquals("Evento validado", db.dao().evento("42")?.nombre)
        server.enqueue(respuesta(evento().replace("Evento validado", "Evento editado en Spring").replace("[8,9]", "[9]")))
        repo.actualizarEvento("1", f)
        val peticion = server.takeRequest()
        assertEquals("/api/v1/eventos/42", peticion.path)
        assertEquals("PUT", peticion.method)
        assertFalse(JSONObject(peticion.body.readUtf8()).has("id"))
        assertEquals("Evento editado en Spring", db.dao().evento("42")?.nombre)
        assertEquals(listOf(EventoCanchaModel("42", "9")), db.dao().eventoCanchas())
        server.enqueue(respuesta("{}", 503))
        assertTrue(runCatching { repo.eliminarEvento("1", "42") }.isFailure)
        server.takeRequest()
        assertNotNull(db.dao().evento("42"))
        assertEquals(1, db.dao().equipos("42").size)
        server.enqueue(MockResponse().setResponseCode(204))
        repo.eliminarEvento("1", "42")
        assertEquals("DELETE", server.takeRequest().method)
        assertNull(db.dao().evento("42"))
        assertTrue(db.dao().eventoCanchas().isEmpty())
        assertTrue(db.dao().equipos("42").isEmpty())
        assertTrue(db.dao().integrantes().isEmpty())
    }

    @Test fun `unirse y salir de espera guardan las respuestas sin enviar un titular`() = runBlocking {
        ingresar()
        val f = ReservaFormulario("8", fecha = "2026-11-29", horaInicio = 11)
        server.enqueue(respuesta(esperaRemota, 201))
        assertTrue(repo.alternarEspera("2", f).startsWith("Te uniste"))
        val request = server.takeRequest()
        assertEquals("/api/v1/esperas", request.path)
        val body = JSONObject(request.body.readUtf8())
        assertEquals(11, body.getInt("horaInicio"))
        assertFalse(body.has("usuarioId"))
        assertEquals("80", db.dao().espera("8", f.fecha, 11).single().id)
        server.enqueue(MockResponse().setResponseCode(204))
        assertEquals("Saliste de la lista de espera.", repo.alternarEspera("2", f))
        assertEquals("/api/v1/esperas/80", server.takeRequest().path)
        assertTrue(db.dao().espera("8", f.fecha, 11).isEmpty())
    }

    @Test fun `sincronizar reemplaza equipos integrantes esperas y avisos sin duplicar ni dejar filas antiguas`() = runBlocking {
        ingresar()
        server.enqueue(respuesta(estadoCompleto()))
        repo.sincronizar()
        server.takeRequest()
        assertEquals(2, db.dao().integrantes().size)
        assertEquals(2, db.dao().eventoCanchas().size)
        val aviso = repo.observarDatos().first().notificaciones.single()
        assertEquals(TipoNotificacion.LISTA_ESPERA, aviso.tipo)
        assertEquals(1795940000000L, aviso.creadoEn)
        server.enqueue(respuesta(estadoCompleto()))
        repo.sincronizar()
        server.takeRequest()
        assertEquals(1, repo.observarDatos().first().notificaciones.size)
        server.enqueue(respuesta(estadoCompleto(false)))
        repo.sincronizar()
        assertTrue(db.dao().equipos("42").isEmpty())
        assertTrue(db.dao().integrantes().isEmpty())
        assertTrue(repo.observarDatos().first().esperas.isEmpty())
        assertTrue(repo.observarDatos().first().notificaciones.isEmpty())
    }

    @Test fun `rechazar una escritura de evento equipo o espera no inventa datos locales`() = runBlocking {
        ingresar()
        server.enqueue(respuesta("""{"mensaje":"Horario reservado."}""", 409))
        assertTrue(runCatching { repo.crearEvento("2", EventoFormulario(nombre = "Evento prueba", fecha = Fechas.hoy().plusDays(1).toString(), canchas = setOf("8"))) }.isFailure)
        assertTrue(db.dao().eventos().isEmpty())
        server.enqueue(respuesta("""{"mensaje":"Cupo completo."}""", 409))
        assertTrue(runCatching { repo.crearEquipo("2", EquipoFormulario(eventoId = "42", nombre = "Bravo")) }.isFailure)
        assertTrue(db.dao().equipos("42").isEmpty())
        server.enqueue(respuesta("""{"mensaje":"El horario está libre."}""", 409))
        assertTrue(runCatching { repo.alternarEspera("2", ReservaFormulario("8", fecha = "2026-11-29", horaInicio = 11)) }.isFailure)
        assertTrue(repo.observarDatos().first().esperas.isEmpty())
    }

    @Test fun `un retiro rechazado conserva el equipo y sus integrantes hasta consultar otra respuesta`() = runBlocking {
        ingresar()
        server.enqueue(respuesta(estadoCompleto()))
        repo.sincronizar()
        server.takeRequest()
        server.enqueue(respuesta("""{"mensaje":"Solo el capitán puede retirar."}""", 403))
        assertTrue(runCatching { repo.retirarEquipo("2", db.dao().equipos("42").single()) }.isFailure)
        assertEquals(1, db.dao().equipos("42").size)
        assertEquals(2, db.dao().integrantes().size)
    }

    @Test fun `varias esperas de otras cuentas conservan el orden y no colisionan al ocultar titulares`() = runBlocking {
        ingresar()
        val primera = JSONObject(esperaRemota).put("usuarioId", 0)
        val segunda = JSONObject(esperaRemota).put("id", 81).put("usuarioId", 0).put("creadaEn", 1795940000001L)
        val estado = JSONObject(estadoCompleto(false)).put("esperas", org.json.JSONArray().put(primera).put(segunda))
        server.enqueue(respuesta(estado.toString()))
        repo.sincronizar()
        val lista = db.dao().espera("8", "2026-11-29", 11)
        assertEquals(listOf("80", "81"), lista.map { it.id })
        assertEquals(2, lista.map { it.usuarioId }.toSet().size)
        assertTrue(lista.none { it.usuarioId == "2" })
    }
}
