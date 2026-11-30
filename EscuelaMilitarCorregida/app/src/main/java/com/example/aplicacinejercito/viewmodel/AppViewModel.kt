package com.example.aplicacinejercito.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.repository.ClimaRepository
import com.example.aplicacinejercito.repository.DeportesRepository
import com.example.aplicacinejercito.repository.PreferenciasRepository
import com.example.aplicacinejercito.repository.ReglaNegocioException
import com.example.aplicacinejercito.repository.SesionInvalidaException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal fun mensajeError(error: Exception): String = if (error is ReglaNegocioException)
    error.message ?: "Revisa los datos." else "No fue posible completar la operación. Vuelve a intentarlo."

/** Instancia compartida por las pantallas del NavHost, como se muestra en clases. */
class AppViewModel(private val repository: DeportesRepository, private val preferencias: PreferenciasRepository) : ViewModel() {
    private val usuarioId = MutableStateFlow<String?>(null)
    private val ahora = MutableStateFlow(System.currentTimeMillis())
    private val avisoConexion = MutableStateFlow<String?>(null)
    private val _estado = MutableStateFlow(AppUiState())
    val estado = _estado.asStateFlow()
    private var carga: Job? = null

    init {
        cargar()
        viewModelScope.launch { while (isActive) { delay(60_000); ahora.value = System.currentTimeMillis() } }
    }
    fun cargar() {
        carga?.cancel()
        _estado.update { it.copy(cargando = true, error = null) }
        carga = viewModelScope.launch {
            try {
                repository.inicializar()
                combine(repository.observarDatos(), usuarioId, preferencias.preferencias, ahora, avisoConexion) { datos, id, prefs, tiempo, aviso ->
                    AppUiState(cargando = false, usuario = datos.usuarios.firstOrNull { it.id == id && it.activo }, datos = datos, preferencias = prefs, ahora = tiempo, avisoConexion = aviso)
                }.collect { _estado.value = it }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _estado.update { it.copy(cargando = false, error = "No fue posible abrir los datos locales. Puedes reintentar.") } }
        }
    }
    suspend fun actualizarReservas() {
        try { repository.sincronizar(); avisoConexion.value = null }
        catch (e: CancellationException) { throw e }
        catch (e: SesionInvalidaException) {
            repository.cerrarSesion()
            usuarioId.value = null
            avisoConexion.value = e.message
        }
        catch (e: Exception) { avisoConexion.value = "No se pudo actualizar. Se muestran los últimos datos recibidos. Revisa la conexión o vuelve a iniciar sesión." }
    }
    fun ingresar(usuario: UsuarioModel) { avisoConexion.value = null; usuarioId.value = usuario.id }
    fun cerrarSesion() { repository.cerrarSesion(); usuarioId.value = null; avisoConexion.value = null }
    fun cambiarTema(oscuro: Boolean) = guardarPreferencia { preferencias.cambiarTema(oscuro) }
    fun cambiarNotificaciones(activos: Boolean) {
        val id = usuarioId.value ?: return
        guardarPreferencia { preferencias.cambiarNotificaciones(id, activos) }
    }
    fun cambiarTipoNotificacion(tipo: TipoNotificacion, activo: Boolean) {
        val id = usuarioId.value ?: return
        guardarPreferencia { preferencias.cambiarTipo(id, tipo, activo) }
    }
    fun guardarFoto(uri: String) {
        val id = usuarioId.value ?: return
        guardarPreferencia { preferencias.guardarFoto(id, uri) }
    }
    fun limpiarError() { _estado.update { it.copy(error = null) } }
    private fun guardarPreferencia(operacion: suspend () -> Unit) {
        viewModelScope.launch {
            try { operacion() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _estado.update { it.copy(error = "No se pudo guardar la preferencia.") } }
        }
    }
}

class AppViewModelFactory(private val repository: DeportesRepository, private val preferencias: PreferenciasRepository,
    private val clima: ClimaRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
        AppViewModel::class.java -> AppViewModel(repository, preferencias)
        ClimaViewModel::class.java -> ClimaViewModel(clima)
        LoginViewModel::class.java -> LoginViewModel(repository)
        CadeteViewModel::class.java -> CadeteViewModel(repository)
        AdminViewModel::class.java -> AdminViewModel(repository)
        else -> throw IllegalArgumentException("ViewModel desconocido: ${modelClass.name}")
    } as T
}
