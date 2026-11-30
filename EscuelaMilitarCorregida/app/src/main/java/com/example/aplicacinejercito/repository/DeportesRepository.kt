package com.example.aplicacinejercito.repository

import androidx.room.withTransaction
import com.example.aplicacinejercito.data.*
import com.example.aplicacinejercito.data.AppDatabase
import com.example.aplicacinejercito.data.DatosDemostracion
import com.example.aplicacinejercito.model.*
import java.time.Clock
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException
import java.io.IOException
import org.json.JSONObject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

open class ReglaNegocioException(message: String) : IllegalArgumentException(message)
class SesionInvalidaException(message: String) : ReglaNegocioException(message)

/** Única entrada a los datos. Cada operación verifica sus reglas dentro de una transacción. */
class DeportesRepository(
    private val db: AppDatabase,
    private val clock: Clock = Clock.system(Fechas.zona),
    private val api: DeportesApi? = null,
    private val sesion: SesionApi = SesionApi()
) {
    private val dao = db.dao()
    // Evita que una consulta iniciada antes de aprobar sobrescriba la respuesta de la aprobación.
    private val intercambio = Mutex()
    private fun id() = UUID.randomUUID().toString()
    private fun exigir(condicion: Boolean, mensaje: String) { if (!condicion) throw ReglaNegocioException(mensaje) }
    private suspend fun usuarioActivo(id: String): UsuarioModel = dao.usuario(id)?.takeIf { it.activo }
        ?: throw ReglaNegocioException("La cuenta no está activa.")
    private suspend fun administrador(id: String) {
        exigir(usuarioActivo(id).rol == Rol.ADMIN, "Esta acción requiere una cuenta administradora.")
    }
    private suspend fun notificacion(usuarioId: String, titulo: String, detalle: String, tipo: TipoNotificacion) {
        dao.insertarNotificacion(NotificacionModel(id(), usuarioId, titulo, detalle, clock.millis(), tipo))
    }

    /** Room contiene las respuestas de Spring. Nunca se suben cambios locales ni se reserva sin conexión. */
    suspend fun sincronizar(): Boolean {
        val servicio = api ?: return false
        if (sesion.usuarioId == null) return false
        return intercambio.withLock {
            aplicarEstado(llamadaApi { servicio.estado() })
            true
        }
    }

    fun cerrarSesion() { sesion.cerrar() }

    private suspend fun aplicarEstado(estado: EstadoDto) = db.withTransaction {
        dao.vaciarReservas(); dao.vaciarUsuarios(); dao.vaciarCanchas(); dao.vaciarPoliticas()
        dao.vaciarEventoCanchas(); dao.vaciarEventos()
        dao.vaciarIntegrantes(); dao.vaciarEquipos(); dao.vaciarEsperas(); dao.vaciarNotificaciones()
        dao.guardarUsuarios(estado.usuarios.map { it.modelo() })
        dao.guardarCanchas(estado.canchas.map { it.modelo() })
        dao.guardarPoliticas(estado.politicas.map { it.modelo() })
        dao.guardarReservas(estado.reservas.map { it.modelo() })
        dao.insertarEventos(estado.eventos.map { it.modelo() })
        dao.insertarEventoCanchas(estado.eventos.flatMap { it.relaciones() })
        estado.equipos.orEmpty().forEach { dao.guardarEquipo(it.modelo()); dao.insertarIntegrantes(it.miembros()) }
        estado.esperas.orEmpty().forEach { dao.guardarEspera(it.modelo()) }
        estado.notificaciones.orEmpty().forEach { dao.insertarNotificacion(it.modelo()) }
    }

    private suspend fun guardarReservaRemota(operacion: suspend () -> ReservaDto): ReservaModel = intercambio.withLock {
        val reserva = llamadaApi(operacion).modelo()
        db.withTransaction { dao.guardarReserva(reserva) }
        reserva
    }

    private suspend fun guardarCanchaRemota(operacion: suspend () -> CanchaDto) = intercambio.withLock {
        val cancha = llamadaApi(operacion).modelo()
        db.withTransaction { dao.guardarCancha(cancha) }
    }

    private suspend fun <T> llamadaApi(operacion: suspend () -> T): T = try { operacion() }
        catch (e: CancellationException) { throw e }
        catch (e: HttpException) {
            val mensaje = runCatching { JSONObject(e.response()?.errorBody()?.string().orEmpty()).optString("mensaje") }.getOrNull()
            if (e.code() == 401) throw SesionInvalidaException(mensaje?.takeIf { it.isNotBlank() }
                ?: "La sesión ya no tiene acceso. Vuelve a ingresar con una cuenta activa.")
            throw ReglaNegocioException(mensaje?.takeIf { it.isNotBlank() }
                ?: if (e.code() == 401) "Vuelve a iniciar sesión con una cuenta activa." else "La API no pudo completar la operación (${e.code()}).")
        } catch (e: IOException) {
            throw ReglaNegocioException("No se recibió respuesta del servidor. Revisa la conexión y consulta el estado antes de volver a enviar.")
        }

    private fun remotoId(id: String) = id.toLongOrNull() ?: throw ReglaNegocioException("Actualiza los datos e inténtalo nuevamente.")

    suspend fun inicializar() {
        if (api != null) return
        inicializarDemostracionLocal()
    }

    // Se conserva el modo local para las pruebas de reglas y persistencia anteriores.
    private suspend fun inicializarDemostracionLocal() = db.withTransaction {
        if (dao.cantidadUsuarios() == 0) {
            dao.insertarUsuarios(DatosDemostracion.usuarios)
            dao.insertarCanchas(DatosDemostracion.canchas)
            dao.guardarPoliticas(DatosDemostracion.politicas)
            val hoy = Fechas.hoy(clock)
            dao.insertarEventos(DatosDemostracion.eventos(hoy))
            dao.insertarEventoCanchas(DatosDemostracion.eventoCanchas)
            val fecha = hoy.plusDays(1).toString()
            dao.insertarReserva(ReservaModel("demo1", "vs", "pista", fecha, 9, EstadoReserva.CONFIRMADA, Fechas.semana(hoy)))
            dao.insertarReserva(ReservaModel("demo2", "dm", "estadio", fecha, 10, EstadoReserva.PENDIENTE, Fechas.semana(hoy)))
            notificacion(DatosDemostracion.ADMIN_ID, "Solicitud pendiente", "Diego Morales solicitó el Estadio para ${Fechas.etiqueta(fecha)} a las 10:00.", TipoNotificacion.SOLICITUDES)
        }
        // Solicitudes de muestra que aún no existen. Así también llegan a instalaciones con datos previos;
        // las ya aprobadas o rechazadas conservan su id y no vuelven a crearse.
        val hoy = Fechas.hoy(clock)
        DatosDemostracion.solicitudesPendientes(hoy).filter { dao.reserva(it.id) == null }.forEach { r ->
            dao.insertarReserva(r)
            val cancha = DatosDemostracion.canchas.first { it.id == r.canchaId }
            val titular = DatosDemostracion.usuarios.first { it.id == r.usuarioId }
            notificacion(DatosDemostracion.ADMIN_ID, "Solicitud pendiente", "${titular.nombre} solicitó ${cancha.nombre} para ${Fechas.etiqueta(r.fecha)} a las ${"%02d:00".format(r.horaInicio)}.", TipoNotificacion.SOLICITUDES)
        }
    }

    fun observarDatos(): Flow<DatosApp> {
        val reservas = combine(dao.observarUsuarios(), dao.observarCanchas(), dao.observarReservas(), dao.observarPoliticas()) { usuarios, canchas, reservas, politicas ->
            DatosApp(usuarios = usuarios, canchas = canchas, reservas = reservas, politicas = politicas)
        }
        val competencias = combine(dao.observarEventos(), dao.observarEventoCanchas(), dao.observarEquipos(), dao.observarIntegrantes()) { eventos, relaciones, equipos, integrantes ->
            DatosApp(eventos = eventos, eventoCanchas = relaciones, equipos = equipos, integrantes = integrantes)
        }
        val notificaciones = combine(dao.observarEsperas(), dao.observarNotificaciones()) { esperas, notificaciones -> DatosApp(esperas = esperas, notificaciones = notificaciones) }
        return combine(reservas, competencias, notificaciones) { r, c, a ->
            r.copy(eventos = c.eventos, eventoCanchas = c.eventoCanchas, equipos = c.equipos,
                integrantes = c.integrantes, esperas = a.esperas, notificaciones = a.notificaciones)
        }
    }

    suspend fun autenticar(correo: String, clave: String): UsuarioModel {
        exigir(ValidadorLogin.validar(correo, clave) == LoginErrores(), "Revisa los campos de acceso.")
        if (api != null) return intercambio.withLock {
            sesion.cerrar()
            try {
                val normalizado = correo.trim().lowercase(Locale.ROOT)
                val usuario = llamadaApi { api.login(LoginRequest(normalizado, clave)) }.modelo()
                sesion.abrir(normalizado, clave, usuario.id)
                aplicarEstado(llamadaApi { api.estado() })
                usuario
            } catch (e: Exception) { sesion.cerrar(); throw e }
        }
        // Modo local de las pruebas anteriores.
        val usuario = dao.usuarioPorCorreo(correo.trim().lowercase(Locale.ROOT))
        exigir(usuario != null && clave == DatosDemostracion.CLAVE, "Correo o contraseña de demostración incorrectos.")
        exigir(usuario!!.activo, "Esta cuenta está archivada. Contacta a la administración.")
        return usuario
    }

    suspend fun solicitarReserva(usuarioId: String, formulario: ReservaFormulario): String = if (api != null) {
        guardarReservaRemota { api.solicitar(CrearReservaRequest(remotoId(formulario.canchaId), formulario.fecha,
            formulario.horaInicio, formulario.aceptaNormas)) }.id
    } else db.withTransaction {
        expirarPendientes()
        val usuario = usuarioActivo(usuarioId)
        val cancha = dao.cancha(formulario.canchaId) ?: throw ReglaNegocioException("Selecciona una instalación.")
        val politica = dao.politica(usuario.grado) ?: throw ReglaNegocioException("No hay una política para tu grado.")
        val error = ReglasReserva.errorSolicitud(usuario, cancha, politica, formulario, dao.reservas(), dao.eventos(), dao.eventoCanchas(), clock)
        exigir(error == null, error ?: "No fue posible reservar.")
        val nuevaId = id()
        val estado = if (politica.requiereAprobacion) EstadoReserva.PENDIENTE else EstadoReserva.CONFIRMADA
        dao.insertarReserva(ReservaModel(nuevaId, usuario.id, cancha.id, formulario.fecha, formulario.horaInicio,
            estado, Fechas.semana(Fechas.hoy(clock))))
        if (estado == EstadoReserva.CONFIRMADA) rechazarCompetidoras(dao.reserva(nuevaId)!!)
        notificacion(usuarioId, if (estado == EstadoReserva.PENDIENTE) "Solicitud enviada" else "Reserva confirmada", "${cancha.nombre} · ${Fechas.etiqueta(formulario.fecha)} · ${Fechas.horario(formulario.horaInicio)}", TipoNotificacion.SOLICITUDES)
        if (estado == EstadoReserva.PENDIENTE) notificacion(DatosDemostracion.ADMIN_ID, "Nueva solicitud", "${usuario.nombre} · ${cancha.nombre}", TipoNotificacion.SOLICITUDES)
        nuevaId
    }

    suspend fun resolverSolicitudes(adminId: String, ids: Set<String>, aprobar: Boolean): Int {
        exigir(ids.isNotEmpty() && ids.size <= 100, "Selecciona entre 1 y 100 solicitudes distintas.")
        if (aprobar) exigir(!SolicitudesModel.conflictoDeHorario(dao.reservas().filter { it.id in ids }), SolicitudesModel.MENSAJE_CONFLICTO)
        if (api != null) return intercambio.withLock {
            val resultado = llamadaApi { api.resolverLote(ResolverLoteRequest(ids.map(::remotoId), aprobar)) }
            db.withTransaction { dao.guardarReservas(resultado.reservas.map { it.modelo() }) }
            resultado.procesadas
        }
        return db.withTransaction {
            administrador(adminId)
            ids.forEach { resolverSolicitud(adminId, it, aprobar) }
            ids.size
        }
    }

    suspend fun archivarExpiradas(adminId: String): Int = if (api != null) intercambio.withLock {
        val archivadas = llamadaApi { api.archivarExpiradas() }
        db.withTransaction { dao.guardarReservas(archivadas.map { it.modelo() }) }
        archivadas.size
    } else db.withTransaction {
        administrador(adminId)
        expirarPendientes()
        val expiradas = dao.reservas().filter { it.estado == EstadoReserva.EXPIRADA && !it.archivada }
        dao.guardarReservas(expiradas.map { it.copy(archivada = true) })
        expiradas.size
    }

    private suspend fun expirarPendientes() {
        dao.reservas().filter { it.estado == EstadoReserva.PENDIENTE && !Fechas.futuro(it.fecha, it.horaInicio, clock) }
            .forEach { dao.guardarReserva(it.copy(estado = EstadoReserva.EXPIRADA)) }
    }

    private suspend fun rechazarCompetidoras(confirmada: ReservaModel) {
        dao.reservas().filter { it.id != confirmada.id && it.estado == EstadoReserva.PENDIENTE &&
            it.canchaId == confirmada.canchaId && it.fecha == confirmada.fecha && it.horaInicio == confirmada.horaInicio }
            .forEach {
                dao.guardarReserva(it.copy(estado = EstadoReserva.RECHAZADA))
                notificacion(it.usuarioId, "Solicitud rechazada", "Se confirmó otra solicitud para la misma instalación y horario. El token se liberó.", TipoNotificacion.SOLICITUDES)
            }
    }

    suspend fun cancelarReserva(actorId: String, reservaId: String) = if (api != null) {
        guardarReservaRemota { api.cancelar(remotoId(reservaId)) }; Unit
    } else db.withTransaction {
        val actor = usuarioActivo(actorId)
        val reserva = dao.reserva(reservaId) ?: throw ReglaNegocioException("No se encontró la reserva.")
        exigir(actor.rol == Rol.ADMIN || actor.id == reserva.usuarioId, "Solo puedes cancelar tus propias reservas.")
        exigir(reserva.activa && Fechas.futuro(reserva.fecha, reserva.horaInicio, clock), "Solo se cancelan solicitudes pendientes o reservas confirmadas futuras.")
        val eraPendiente = reserva.estado == EstadoReserva.PENDIENTE
        dao.guardarReserva(reserva.copy(estado = EstadoReserva.CANCELADA))
        notificacion(reserva.usuarioId, if (eraPendiente) "Solicitud cancelada" else "Reserva cancelada", "El token se libera en la semana en que se solicitó.", if (eraPendiente) TipoNotificacion.SOLICITUDES else TipoNotificacion.RESERVAS)
        if (actor.rol == Rol.USUARIO) notificacion(DatosDemostracion.ADMIN_ID, "Reserva cancelada por el titular", "El bloque de ${reserva.fecha} quedó libre.", TipoNotificacion.RESERVAS)
        promoverEspera(reserva.canchaId, reserva.fecha, reserva.horaInicio)
    }

    suspend fun resolverSolicitud(adminId: String, reservaId: String, aprobar: Boolean, motivo: String? = null) = if (api != null) {
        guardarReservaRemota { if (aprobar) api.aprobar(remotoId(reservaId)) else api.rechazar(remotoId(reservaId), RechazarReservaRequest(motivo)) }; Unit
    } else db.withTransaction {
        administrador(adminId)
        expirarPendientes()
        exigir(motivo == null || (motivo.isNotBlank() && motivo.length <= 200), "El motivo del rechazo no es válido.")
        val reserva = dao.reserva(reservaId) ?: throw ReglaNegocioException("No se encontró la solicitud.")
        exigir(reserva.estado == EstadoReserva.PENDIENTE, "La solicitud ya fue procesada.")
        exigir(Fechas.futuro(reserva.fecha, reserva.horaInicio, clock), "La solicitud expiró. Actualiza la bandeja.")
        if (aprobar) {
            usuarioActivo(reserva.usuarioId)
            val cancha = dao.cancha(reserva.canchaId)
            exigir(cancha?.activa == true && cancha.estado == EstadoCancha.HABILITADA, "La instalación no está habilitada.")
            exigir(cancha!!.permite(reserva.fecha, reserva.horaInicio), "La instalación está cerrada en ese bloque.")
            exigir(!ReglasReserva.bloqueadoPorEvento(reserva.canchaId, reserva.fecha, reserva.horaInicio, dao.eventos(), dao.eventoCanchas()), "El bloque está ocupado por un evento.")
            exigir(dao.reservas().none { it.id != reserva.id && it.canchaId == reserva.canchaId && it.fecha == reserva.fecha &&
                it.horaInicio == reserva.horaInicio && it.ocupaHorario }, "Ya existe una reserva confirmada para esa instalación, fecha y horario.")
        }
        dao.guardarReserva(reserva.copy(estado = if (aprobar) EstadoReserva.CONFIRMADA else EstadoReserva.RECHAZADA))
        if (aprobar) rechazarCompetidoras(reserva)
        notificacion(reserva.usuarioId, if (aprobar) "Reserva confirmada" else "Solicitud rechazada", if (aprobar) "Tu solicitud fue aprobada." else if (motivo == null) "Tu solicitud fue rechazada. El token se liberó." else "Tu solicitud fue rechazada. Motivo: ${motivo.trim()}. El token se liberó.", TipoNotificacion.SOLICITUDES)
        if (!aprobar) promoverEspera(reserva.canchaId, reserva.fecha, reserva.horaInicio)
    }

    suspend fun reprogramarReserva(adminId: String, reservaId: String, fecha: String, hora: Int) = if (api != null) {
        guardarReservaRemota { api.reprogramar(remotoId(reservaId), ReprogramarReservaRequest(fecha, hora)) }; Unit
    } else db.withTransaction {
        administrador(adminId)
        val r = dao.reserva(reservaId) ?: throw ReglaNegocioException("No se encontró la reserva.")
        exigir(r.activa && Fechas.futuro(r.fecha, r.horaInicio, clock), "Solo se modifican reservas futuras activas.")
        val usuario = usuarioActivo(r.usuarioId)
        val cancha = dao.cancha(r.canchaId) ?: throw ReglaNegocioException("Instalación no encontrada.")
        val politica = dao.politica(usuario.grado) ?: throw ReglaNegocioException("Política no encontrada.")
        val f = ReservaFormulario(r.canchaId, fecha = fecha, horaInicio = hora, aceptaNormas = true)
        val error = ReglasReserva.errorSolicitud(usuario, cancha, politica.copy(tokensSemana = Int.MAX_VALUE), f,
            dao.reservas().filter { it.id != r.id }, dao.eventos(), dao.eventoCanchas(), clock)
        exigir(error == null, error ?: "No se pudo cambiar el bloque.")
        dao.guardarReserva(r.copy(fecha = fecha, horaInicio = hora))
        if (r.estado == EstadoReserva.CONFIRMADA) rechazarCompetidoras(r.copy(fecha = fecha, horaInicio = hora))
        if (fecha != r.fecha || hora != r.horaInicio) promoverEspera(r.canchaId, r.fecha, r.horaInicio)
        notificacion(r.usuarioId, "Reserva modificada", "Nuevo bloque: ${Fechas.etiqueta(fecha)} · ${Fechas.horario(hora)}", TipoNotificacion.RESERVAS)
    }

    suspend fun alternarEspera(usuarioId: String, f: ReservaFormulario): String = if (api != null) intercambio.withLock {
        val propiaId = sesion.usuarioId ?: throw SesionInvalidaException("Vuelve a iniciar sesión.")
        val anterior = dao.espera(f.canchaId, f.fecha, f.horaInicio).firstOrNull { it.usuarioId == propiaId }
        if (anterior != null) {
            llamadaApi { api.salirEspera(remotoId(anterior.id)) }
            db.withTransaction { dao.eliminarEspera(anterior.id) }
            "Saliste de la lista de espera."
        } else {
            val espera = llamadaApi { api.unirseEspera(CrearEsperaRequest(remotoId(f.canchaId), f.fecha, f.horaInicio)) }
            db.withTransaction { dao.guardarEspera(espera.modelo()) }
            "Te uniste a la lista de espera. No se consume un token hasta obtener el cupo."
        }
    } else db.withTransaction {
        val usuario = usuarioActivo(usuarioId)
        exigir(usuario.rol == Rol.USUARIO, "La administración no participa en la lista de espera.")
        val lista = dao.espera(f.canchaId, f.fecha, f.horaInicio)
        val anterior = lista.firstOrNull { it.usuarioId == usuarioId }
        if (anterior != null) {
            dao.eliminarEspera(anterior.id)
            "Saliste de la lista de espera."
        } else {
            val politica = dao.politica(usuario.grado) ?: throw ReglaNegocioException("No existe una política para tu grado.")
            val cancha = dao.cancha(f.canchaId) ?: throw ReglaNegocioException("Instalación no encontrada.")
            val errores = ReglasReserva.validarFormulario(f, Fechas.hoy(clock), politica.anticipacionDias, exigirNormas = false)
            exigir(errores == ReservaErrores(), errores.fecha ?: "Revisa la solicitud.")
            exigir(cancha.activa && cancha.estado == EstadoCancha.HABILITADA && cancha.permite(f.fecha, f.horaInicio), "La instalación está cerrada en este bloque.")
            exigir(Fechas.futuro(f.fecha, f.horaInicio, clock), "El bloque ya comenzó.")
            exigir(!ReglasReserva.bloqueadoPorEvento(cancha.id, f.fecha, f.horaInicio, dao.eventos(), dao.eventoCanchas()), "Un evento institucional bloquea este horario.")
            val reservas = dao.reservas()
            exigir(reservas.any { it.canchaId == f.canchaId && it.fecha == f.fecha && it.horaInicio == f.horaInicio && it.ocupaHorario }, "El horario está libre; puedes reservarlo directamente.")
            exigir(reservas.none { it.usuarioId == usuarioId && it.fecha == f.fecha && it.horaInicio == f.horaInicio && it.activa }, "Ya tienes una reserva en este horario.")
            // Orden estricto incluso si dos ingresos tienen la misma marca de milisegundo.
            val orden = maxOf(clock.millis(), (lista.lastOrNull()?.creadaEn ?: 0L) + 1L)
            dao.insertarEspera(EsperaModel(id(), usuarioId, f.canchaId, f.fecha, f.horaInicio, orden))
            "Te uniste a la lista de espera. No se consume un token hasta obtener el cupo."
        }
    }

    private suspend fun promoverEspera(canchaId: String, fecha: String, hora: Int) {
        if (!Fechas.futuro(fecha, hora, clock)) return
        if (dao.reservas().any { it.canchaId == canchaId && it.fecha == fecha && it.horaInicio == hora && it.activa }) return
        val cancha = dao.cancha(canchaId) ?: return
        for (espera in dao.espera(canchaId, fecha, hora)) {
            val usuario = dao.usuario(espera.usuarioId)
            val politica = usuario?.let { dao.politica(it.grado) }
            val f = ReservaFormulario(canchaId, fecha = fecha, horaInicio = hora, aceptaNormas = true)
            val error = if (usuario == null || politica == null) "Cuenta no disponible." else
                ReglasReserva.errorSolicitud(usuario, cancha, politica, f, dao.reservas(), dao.eventos(), dao.eventoCanchas(), clock)
            dao.eliminarEspera(espera.id)
            if (error == null && usuario != null && politica != null) {
                dao.insertarReserva(ReservaModel(id(), usuario.id, canchaId, fecha, hora,
                    if (politica.requiereAprobacion) EstadoReserva.PENDIENTE else EstadoReserva.CONFIRMADA, Fechas.semana(Fechas.hoy(clock))))
                notificacion(usuario.id, "Cupo asignado desde lista de espera", "${cancha.nombre} · ${Fechas.etiqueta(fecha)} · ${Fechas.horario(hora)}. Se consumió un token.", TipoNotificacion.LISTA_ESPERA)
                notificacion(DatosDemostracion.ADMIN_ID, "Cupo liberado asignado", "${usuario.nombre} recibió el cupo de ${cancha.nombre}.", TipoNotificacion.LISTA_ESPERA)
                break
            } else notificacion(espera.usuarioId, "Lista de espera procesada", "No fue posible asignarte el cupo: $error", TipoNotificacion.LISTA_ESPERA)
        }
    }

    suspend fun guardarCancha(adminId: String, f: CanchaFormulario) = if (api != null) {
        val errores = ValidadorCancha.validar(f)
        exigir(errores == CanchaErrores(), errores.nombre ?: errores.capacidad ?: errores.horario ?: "Revisa la instalación.")
        val request = CanchaRequest(f.nombre.trim(), f.tipo, f.capacidad.toInt(), f.estado.name,
            f.apertura.toInt(), f.cierre.toInt(), Horarios.mascara(f.dias.map { it - 1 }.toSet()),
            Horarios.mascara(f.bloques), f.observaciones.trim())
        guardarCanchaRemota {
            if (f.id.isBlank()) api.crearCancha(request) else api.actualizarCancha(remotoId(f.id), request)
        }
    } else db.withTransaction {
        administrador(adminId)
        val errores = ValidadorCancha.validar(f)
        exigir(errores == CanchaErrores(), errores.nombre ?: errores.capacidad ?: errores.horario ?: "Revisa la instalación.")
        val anterior = f.id.takeIf { it.isNotBlank() }?.let { dao.cancha(it) }
        val futuras = dao.reservas().filter { it.canchaId == f.id && it.activa && Fechas.futuro(it.fecha, it.horaInicio, clock) }
        val relaciones = dao.eventoCanchas()
        val eventos = dao.eventos().filter { e -> e.activo && Fechas.futuro(e.fecha, e.horaInicio, clock) && relaciones.any { it.eventoId == e.id && it.canchaId == f.id } }
        exigir(f.estado == EstadoCancha.HABILITADA || (futuras.isEmpty() && eventos.isEmpty()), "Cancela o reprograma primero las reservas y eventos futuros de esta instalación.")
        val propuesta = CanchaModel(f.id.ifBlank { id() }, f.nombre.trim(), f.tipo, f.capacidad.toInt(), f.estado,
            f.apertura.toInt(), f.cierre.toInt(), f.observaciones.trim(), anterior?.activa ?: true,
            Horarios.mascara(f.dias.map { it - 1 }.toSet()), Horarios.mascara(f.bloques))
        exigir(futuras.all { propuesta.permite(it.fecha, it.horaInicio) }, "El nuevo horario deja reservas fuera de los bloques permitidos.")
        exigir(eventos.all { e -> (e.horaInicio until e.horaFin).all { propuesta.permite(e.fecha, it) } }, "El nuevo horario interfiere con un evento futuro.")
        dao.guardarCancha(propuesta)
    }

    suspend fun archivarCancha(adminId: String, canchaId: String, archivar: Boolean) = if (api != null) {
        guardarCanchaRemota { api.archivarCancha(remotoId(canchaId), ArchivarCanchaRequest(archivar)) }
    } else db.withTransaction {
        administrador(adminId)
        val cancha = dao.cancha(canchaId) ?: throw ReglaNegocioException("No se encontró la instalación.")
        if (archivar) {
            exigir(dao.reservas().none { it.canchaId == canchaId && it.activa && Fechas.futuro(it.fecha, it.horaInicio, clock) }, "Hay reservas futuras. Cancélalas antes de archivar.")
            val relaciones = dao.eventoCanchas()
            exigir(dao.eventos().none { e -> e.activo && Fechas.futuro(e.fecha, e.horaInicio, clock) && relaciones.any { it.eventoId == e.id && it.canchaId == canchaId } }, "Hay un evento futuro en esta instalación.")
        }
        dao.guardarCancha(cancha.copy(activa = !archivar))
    }

    suspend fun guardarPoliticas(adminId: String, politicas: List<PoliticaModel>) = if (api != null) {
        intercambio.withLock {
            val respuesta = llamadaApi { api.guardarPoliticas(GuardarPoliticasRequest(politicas.map {
                PoliticaDto(it.grado.name, it.tokensSemana, it.anticipacionDias, it.requiereAprobacion)
            })) }
            db.withTransaction { dao.guardarPoliticas(respuesta.map { it.modelo() }) }
        }
    } else db.withTransaction {
        administrador(adminId)
        exigir(politicas.map { it.grado }.toSet() == Grado.entries.toSet(), "Debes definir una política para cada grado.")
        exigir(politicas.all { it.tokensSemana in 1..20 && it.anticipacionDias in 1..30 }, "Usa entre 1 y 20 tokens y entre 1 y 30 días de anticipación.")
        dao.guardarPoliticas(politicas)
    }

    suspend fun cambiarEstadoUsuario(adminId: String, usuarioId: String, activo: Boolean) = if (api != null) {
        intercambio.withLock {
            val respuesta = llamadaApi { api.cambiarEstadoUsuario(remotoId(usuarioId), EstadoUsuarioRequest(activo)) }
            db.withTransaction {
                dao.guardarUsuario(respuesta.usuario.modelo())
                dao.guardarReservas(respuesta.reservas.map { it.modelo() })
            }
        }
    } else db.withTransaction {
        administrador(adminId)
        val usuario = dao.usuario(usuarioId) ?: throw ReglaNegocioException("Usuario no encontrado.")
        exigir(usuario.rol == Rol.USUARIO, "Esta pantalla solo administra cuentas de usuarios.")
        dao.guardarUsuario(usuario.copy(activo = activo))
        if (!activo) {
            dao.reservas().filter { it.usuarioId == usuarioId && it.activa && Fechas.futuro(it.fecha, it.horaInicio, clock) }.forEach { r ->
                dao.guardarReserva(r.copy(estado = EstadoReserva.CANCELADA))
                promoverEspera(r.canchaId, r.fecha, r.horaInicio)
            }
        }
        notificacion(usuarioId, if (activo) "Cuenta restaurada" else "Cuenta archivada", "La administración cambió el estado de tu cuenta.", TipoNotificacion.CUENTA)
    }

    private suspend fun guardarEventoRemoto(operacion: suspend () -> EventoDto) = intercambio.withLock {
        val evento = llamadaApi(operacion)
        db.withTransaction {
            dao.guardarEvento(evento.modelo())
            dao.eliminarEventoCanchas(evento.id.toString())
            dao.insertarEventoCanchas(evento.relaciones())
        }
    }

    suspend fun crearEvento(adminId: String, f: EventoFormulario) = guardarEvento(adminId, f.copy(id = ""))

    suspend fun actualizarEvento(adminId: String, f: EventoFormulario) {
        exigir(f.id.isNotBlank(), "Selecciona un evento para editar.")
        guardarEvento(adminId, f)
    }

    private suspend fun guardarEvento(adminId: String, f: EventoFormulario) = if (api != null) {
        val errores = ValidadorEvento.validar(f, Fechas.hoy(clock))
        exigir(errores == EventoErrores(), errores.nombre ?: errores.fecha ?: errores.horario ?: errores.equipos ?: errores.instalaciones ?: "Revisa el evento.")
        val request = EventoRequest(f.nombre.trim(), f.descripcion.trim(), f.disciplina,
            f.fecha, f.inicio.toInt(), f.fin.toInt(), f.cupos.toInt(), f.minimo.toInt(), f.canchas.map { remotoId(it) }.toSet())
        guardarEventoRemoto { if (f.id.isBlank()) api.crearEvento(request) else api.actualizarEvento(remotoId(f.id), request) }
    } else db.withTransaction {
        administrador(adminId)
        if (f.id.isNotBlank()) {
            val actual = dao.evento(f.id) ?: throw ReglaNegocioException("Evento no encontrado.")
            exigir(actual.activo && Fechas.futuro(actual.fecha, actual.horaInicio, clock), "Solo se editan eventos futuros activos.")
            val equipos = dao.equipos(f.id)
            exigir((f.cupos.toIntOrNull() ?: 0) >= equipos.size, "El cupo no puede ser menor que los equipos ya inscritos.")
            exigir(equipos.all { e -> dao.integrantes().count { it.equipoId == e.id } >= (f.minimo.toIntOrNull() ?: 0) }, "El nuevo mínimo deja equipos inscritos sin suficientes integrantes.")
        }
        val errores = ValidadorEvento.validar(f, Fechas.hoy(clock))
        exigir(errores == EventoErrores(), errores.nombre ?: errores.fecha ?: errores.horario ?: errores.equipos ?: errores.instalaciones ?: "Revisa el evento.")
        val inicio = f.inicio.toInt()
        val fin = f.fin.toInt()
        exigir(Fechas.futuro(f.fecha, inicio, clock), "El horario de inicio ya pasó.")
        val reservas = dao.reservas()
        val eventos = dao.eventos().filter { it.id != f.id }
        val relaciones = dao.eventoCanchas()
        for (canchaId in f.canchas) {
            val cancha = dao.cancha(canchaId) ?: throw ReglaNegocioException("Instalación no encontrada.")
            exigir(cancha.activa && cancha.estado == EstadoCancha.HABILITADA, "${cancha.nombre} no está disponible.")
            exigir((inicio until fin).all { cancha.permite(f.fecha, it) }, "El evento queda fuera del horario de ${cancha.nombre}.")
            exigir(reservas.none { it.canchaId == canchaId && it.fecha == f.fecha && it.activa && it.horaInicio in inicio until fin }, "Hay reservas en ${cancha.nombre}. Reprográmalas antes de crear el evento.")
            exigir((inicio until fin).none { ReglasReserva.bloqueadoPorEvento(canchaId, f.fecha, it, eventos, relaciones) }, "Otro evento ocupa ${cancha.nombre} en ese horario.")
        }
        val eventoId = f.id.ifBlank { id() }
        dao.guardarEvento(EventoModel(eventoId, f.nombre.trim(), f.disciplina, f.fecha, inicio, fin, f.cupos.toInt(), f.minimo.toInt(), f.descripcion.trim()))
        dao.eliminarEventoCanchas(eventoId)
        dao.insertarEventoCanchas(f.canchas.map { EventoCanchaModel(eventoId, it) })
        if (f.id.isBlank()) dao.usuarios().filter { it.activo }.forEach { notificacion(it.id, "Nuevo evento", "${f.nombre.trim()} · ${Fechas.etiqueta(f.fecha)}", TipoNotificacion.EVENTOS) }
        else dao.equipos(eventoId).forEach { notificacion(it.capitanId, "Evento actualizado", "${f.nombre.trim()} · ${Fechas.etiqueta(f.fecha)}", TipoNotificacion.EVENTOS) }
    }

    private suspend fun quitarEventoLocal(id: String) {
        dao.equipos(id).forEach { dao.eliminarIntegrantes(it.id); dao.eliminarEquipo(it.id) }
        dao.eliminarEventoCanchas(id)
        dao.eliminarEvento(id)
    }

    suspend fun eliminarEvento(adminId: String, id: String) = if (api != null) intercambio.withLock {
        llamadaApi { api.eliminarEvento(remotoId(id)) }
        db.withTransaction { quitarEventoLocal(id) }
    } else db.withTransaction {
        administrador(adminId)
        val evento = dao.evento(id) ?: throw ReglaNegocioException("Evento no encontrado.")
        dao.equipos(id).forEach { notificacion(it.capitanId, "Evento eliminado", evento.nombre, TipoNotificacion.EVENTOS) }
        quitarEventoLocal(id)
    }

    suspend fun cancelarEvento(adminId: String, eventoId: String) = if (api != null) {
        guardarEventoRemoto { api.cancelarEvento(remotoId(eventoId)) }
    } else db.withTransaction {
        administrador(adminId)
        val evento = dao.evento(eventoId) ?: throw ReglaNegocioException("Evento no encontrado.")
        exigir(evento.activo && Fechas.futuro(evento.fecha, evento.horaInicio, clock), "Solo se cancelan eventos futuros activos.")
        dao.guardarEvento(evento.copy(activo = false))
        dao.equipos(eventoId).forEach { notificacion(it.capitanId, "Evento cancelado", evento.nombre, TipoNotificacion.EVENTOS) }
    }

    suspend fun crearEquipo(usuarioId: String, f: EquipoFormulario) = if (api != null) intercambio.withLock {
        val equipo = llamadaApi { api.crearEquipo(EquipoRequest(remotoId(f.eventoId), f.nombre.trim(), f.integrantes.map { remotoId(it) }.toSet())) }
        db.withTransaction {
            dao.guardarEquipo(equipo.modelo())
            dao.eliminarIntegrantes(equipo.id.toString())
            dao.insertarIntegrantes(equipo.miembros())
        }
    } else db.withTransaction {
        val usuario = usuarioActivo(usuarioId)
        exigir(usuario.rol == Rol.USUARIO, "Solo los usuarios pueden inscribir un equipo.")
        val evento = dao.evento(f.eventoId) ?: throw ReglaNegocioException("Selecciona un evento.")
        exigir(evento.activo && Fechas.futuro(evento.fecha, evento.horaInicio, clock), "Las inscripciones están cerradas.")
        exigir(f.nombre.trim().length >= 3, "El nombre del equipo debe tener al menos 3 caracteres.")
        val miembros = f.integrantes + usuarioId
        exigir(miembros.size >= evento.minimoIntegrantes, "El equipo necesita al menos ${evento.minimoIntegrantes} integrantes.")
        val equipos = dao.equipos(evento.id)
        exigir(equipos.size < evento.cupoEquipos, "El evento ya completó su cupo de equipos.")
        exigir(equipos.none { it.nombre.equals(f.nombre.trim(), ignoreCase = true) }, "Ya existe un equipo con ese nombre en el evento.")
        val idsEquipos = equipos.map { it.id }.toSet()
        exigir(dao.integrantes().none { it.equipoId in idsEquipos && it.usuarioId in miembros }, "Un integrante ya está inscrito en otro equipo de este evento.")
        for (miembroId in miembros) {
            val miembro = usuarioActivo(miembroId)
            exigir(miembro.rol == Rol.USUARIO, "Todos los integrantes deben ser usuarios activos.")
        }
        val equipoId = id()
        val companias = miembros.map { usuarioActivo(it).compania }.distinct()
        dao.insertarEquipo(EquipoModel(equipoId, evento.id, usuario.id, f.nombre.trim(), if (companias.size == 1) usuario.compania else "Mixta"))
        dao.insertarIntegrantes(miembros.map { IntegranteModel(equipoId, it) })
        notificacion(usuario.id, "Equipo inscrito", "${f.nombre.trim()} · ${evento.nombre}", TipoNotificacion.EVENTOS)
    }

    suspend fun retirarEquipo(actorId: String, equipo: EquipoModel) = if (api != null) intercambio.withLock {
        llamadaApi { api.retirarEquipo(remotoId(equipo.id)) }
        db.withTransaction { dao.eliminarIntegrantes(equipo.id); dao.eliminarEquipo(equipo.id) }
    } else db.withTransaction {
        val actor = usuarioActivo(actorId)
        val actual = dao.equipos(equipo.eventoId).firstOrNull { it.id == equipo.id } ?: throw ReglaNegocioException("El equipo ya fue retirado.")
        exigir(actor.rol == Rol.ADMIN || actual.capitanId == actor.id, "Solo el capitán o la administración puede retirar el equipo.")
        val evento = dao.evento(actual.eventoId) ?: throw ReglaNegocioException("Evento no encontrado.")
        exigir(Fechas.futuro(evento.fecha, evento.horaInicio, clock), "La competencia ya comenzó.")
        dao.eliminarIntegrantes(actual.id)
        dao.eliminarEquipo(actual.id)
        notificacion(actual.capitanId, "Equipo retirado", actual.nombre, TipoNotificacion.EVENTOS)
    }
}
