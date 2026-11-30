package com.example.aplicacinejercito.data

import com.example.aplicacinejercito.model.*
import java.util.concurrent.TimeUnit
import okhttp3.Credentials
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*

/** Credenciales de demostración en memoria. Se descartan al salir o terminar el proceso. */
class SesionApi {
    @Volatile var autorizacion: String? = null
        private set
    @Volatile var usuarioId: String? = null
        private set
    fun abrir(correo: String, clave: String, id: String) {
        autorizacion = Credentials.basic(correo, clave)
        usuarioId = id
    }
    fun cerrar() { autorizacion = null; usuarioId = null }
}

data class LoginRequest(val correo: String, val password: String)
data class CrearReservaRequest(val canchaId: Long, val fecha: String, val horaInicio: Int, val aceptaNormas: Boolean)
data class RechazarReservaRequest(val motivo: String?)
data class ReprogramarReservaRequest(val fecha: String, val horaInicio: Int)
data class ResolverLoteRequest(val ids: List<Long>, val aprobar: Boolean)
data class ResolucionLoteDto(val reservas: List<ReservaDto>, val procesadas: Int)
data class ArchivarCanchaRequest(val archivar: Boolean)
data class GuardarPoliticasRequest(val politicas: List<PoliticaDto>)
data class EstadoUsuarioRequest(val activo: Boolean)
data class EstadoUsuarioDto(val usuario: UsuarioDto, val reservas: List<ReservaDto>)
data class CanchaRequest(
    val nombre: String, val tipo: String, val capacidad: Int, val estado: String,
    val horaApertura: Int, val horaCierre: Int, val diasActivos: Int,
    val bloquesDisponibles: Int, val observaciones: String
)

data class UsuarioDto(val id: Long, val nombre: String, val correo: String, val rol: String,
    val grado: String, val compania: String, val activo: Boolean) {
    fun modelo() = UsuarioModel(id.toString(), nombre, correo, Grado.valueOf(grado), compania,
        if (rol == "ADMIN") Rol.ADMIN else Rol.USUARIO, activo)
}
data class CanchaDto(val id: Long, val nombre: String, val tipo: String, val capacidad: Int,
    val estado: String, val horaApertura: Int, val horaCierre: Int, val activa: Boolean,
    val diasActivos: Int, val bloquesDisponibles: Int, val observaciones: String? = null) {
    fun modelo() = CanchaModel(id.toString(), nombre, tipo, capacidad, EstadoCancha.valueOf(estado),
        horaApertura, horaCierre, observaciones = observaciones.orEmpty(), activa = activa,
        diasActivos = diasActivos, bloquesDisponibles = bloquesDisponibles)
}
data class ReservaDto(val id: Long, val usuarioId: Long, val canchaId: Long, val fecha: String,
    val horaInicio: Int, val estado: String, val semanaSolicitud: String, val archivada: Boolean = false) {
    fun modelo() = ReservaModel(id.toString(), usuarioId.toString(), canchaId.toString(), fecha,
        horaInicio, EstadoReserva.valueOf(estado), semanaSolicitud, archivada)
}
data class PoliticaDto(val grado: String, val tokensSemana: Int, val anticipacionDias: Int, val requiereAprobacion: Boolean) {
    fun modelo() = PoliticaModel(Grado.valueOf(grado), tokensSemana, anticipacionDias, requiereAprobacion)
}
data class EventoRequest(val titulo: String, val descripcion: String, val disciplina: String,
    val fecha: String, val horaInicio: Int, val horaFin: Int, val cupoEquipos: Int,
    val minimoIntegrantes: Int, val canchaIds: Set<Long>)
data class EquipoRequest(val eventoId: Long, val nombre: String, val integrantes: Set<Long>)
data class CrearEsperaRequest(val canchaId: Long, val fecha: String, val horaInicio: Int)
data class EventoDto(val id: Long, val titulo: String, val descripcion: String, val disciplina: String,
    val fecha: String, val horaInicio: Int, val horaFin: Int, val cupoEquipos: Int,
    val minimoIntegrantes: Int, val activo: Boolean, val canchaIds: List<Long>) {
    fun modelo() = EventoModel(id.toString(), titulo, disciplina, fecha, horaInicio, horaFin, cupoEquipos, minimoIntegrantes, descripcion, activo)
    fun relaciones() = canchaIds.map { EventoCanchaModel(id.toString(), it.toString()) }
}
data class EquipoDto(val id: Long, val eventoId: Long, val capitanId: Long, val nombre: String,
    val compania: String, val integrantes: List<Long>) {
    fun modelo() = EquipoModel(id.toString(), eventoId.toString(), capitanId.toString(), nombre, compania)
    fun miembros() = integrantes.map { IntegranteModel(id.toString(), it.toString()) }
}
data class EsperaDto(val id: Long, val usuarioId: Long, val canchaId: Long, val fecha: String, val horaInicio: Int, val creadaEn: Long) {
    // Spring oculta los titulares ajenos con 0. Una clave distinta por fila conserva la
    // restricción local de una espera por usuario/bloque sin revelar la cuenta real.
    fun modelo() = EsperaModel(id.toString(), if (usuarioId == 0L) "oculto-$id" else usuarioId.toString(),
        canchaId.toString(), fecha, horaInicio, creadaEn)
}
data class NotificacionDto(val id: Long, val usuarioId: Long, val titulo: String, val detalle: String, val creadoEn: Long, val tipo: String) {
    fun modelo() = NotificacionModel(id.toString(), usuarioId.toString(), titulo, detalle, creadoEn, TipoNotificacion.valueOf(tipo))
}
data class EstadoDto(val usuario: UsuarioDto, val usuarios: List<UsuarioDto>, val canchas: List<CanchaDto>,
    val reservas: List<ReservaDto>, val politicas: List<PoliticaDto>, val eventos: List<EventoDto>,
    val equipos: List<EquipoDto>? = null, val esperas: List<EsperaDto>? = null, val notificaciones: List<NotificacionDto>? = null)

interface DeportesApi {
    @POST("api/v1/auth/login") suspend fun login(@Body request: LoginRequest): UsuarioDto
    @GET("api/v1/estado") suspend fun estado(): EstadoDto
    @PUT("api/v1/politicas/grados") suspend fun guardarPoliticas(@Body request: GuardarPoliticasRequest): List<PoliticaDto>
    @PATCH("api/v1/usuarios/{id}/estado") suspend fun cambiarEstadoUsuario(@Path("id") id: Long, @Body request: EstadoUsuarioRequest): EstadoUsuarioDto
    @POST("api/v1/canchas") suspend fun crearCancha(@Body request: CanchaRequest): CanchaDto
    @PUT("api/v1/canchas/{id}") suspend fun actualizarCancha(@Path("id") id: Long, @Body request: CanchaRequest): CanchaDto
    @PATCH("api/v1/canchas/{id}/archivo") suspend fun archivarCancha(@Path("id") id: Long, @Body request: ArchivarCanchaRequest): CanchaDto
    @POST("api/v1/eventos") suspend fun crearEvento(@Body request: EventoRequest): EventoDto
    @PUT("api/v1/eventos/{id}") suspend fun actualizarEvento(@Path("id") id: Long, @Body request: EventoRequest): EventoDto
    @DELETE("api/v1/eventos/{id}") suspend fun eliminarEvento(@Path("id") id: Long)
    @PATCH("api/v1/eventos/{id}/cancelar") suspend fun cancelarEvento(@Path("id") id: Long): EventoDto
    @POST("api/v1/equipos") suspend fun crearEquipo(@Body request: EquipoRequest): EquipoDto
    @DELETE("api/v1/equipos/{id}") suspend fun retirarEquipo(@Path("id") id: Long)
    @POST("api/v1/esperas") suspend fun unirseEspera(@Body request: CrearEsperaRequest): EsperaDto
    @DELETE("api/v1/esperas/{id}") suspend fun salirEspera(@Path("id") id: Long)
    @POST("api/v1/reservas") suspend fun solicitar(@Body request: CrearReservaRequest): ReservaDto
    @POST("api/v1/reservas/resolver-lote") suspend fun resolverLote(@Body request: ResolverLoteRequest): ResolucionLoteDto
    @POST("api/v1/reservas/expiradas/archivar") suspend fun archivarExpiradas(): List<ReservaDto>
    @PATCH("api/v1/reservas/{id}/aprobar") suspend fun aprobar(@Path("id") id: Long): ReservaDto
    @PATCH("api/v1/reservas/{id}/rechazar") suspend fun rechazar(@Path("id") id: Long, @Body request: RechazarReservaRequest): ReservaDto
    @PATCH("api/v1/reservas/{id}/cancelar") suspend fun cancelar(@Path("id") id: Long): ReservaDto
    @PATCH("api/v1/reservas/{id}/reprogramar") suspend fun reprogramar(@Path("id") id: Long, @Body request: ReprogramarReservaRequest): ReservaDto
}

fun crearDeportesApi(url: String, sesion: SesionApi): DeportesApi {
    val cliente = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        // Una mutación sin respuesta queda pendiente de consultar; no se reenvía automáticamente.
        .retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false)
        .addInterceptor { cadena ->
            val request = cadena.request().newBuilder()
            sesion.autorizacion?.let { request.header("Authorization", it) }
            cadena.proceed(request.build())
        }.build()
    val retrofit = Retrofit.Builder().baseUrl(url).client(cliente).addConverterFactory(GsonConverterFactory.create()).build()
    val servicio = retrofit.create(DeportesApi::class.java)
    // Render Free puede arrancar al primer ingreso. Solo el login espera ese inicio;
    // las reservas mantienen sus límites y no se reenvían automáticamente.
    val clienteInicio = cliente.newBuilder().readTimeout(180, TimeUnit.SECONDS).callTimeout(185, TimeUnit.SECONDS).build()
    val inicio = retrofit.newBuilder().client(clienteInicio).build().create(DeportesApi::class.java)
    // La primera lectura carga los mapeos de Hibernate en la instancia pequeña.
    val clienteConsulta = cliente.newBuilder().readTimeout(30, TimeUnit.SECONDS).callTimeout(40, TimeUnit.SECONDS).build()
    val consulta = retrofit.newBuilder().client(clienteConsulta).build().create(DeportesApi::class.java)
    return object : DeportesApi by servicio {
        override suspend fun login(request: LoginRequest): UsuarioDto = inicio.login(request)
        override suspend fun estado(): EstadoDto = consulta.estado()
    }
}
