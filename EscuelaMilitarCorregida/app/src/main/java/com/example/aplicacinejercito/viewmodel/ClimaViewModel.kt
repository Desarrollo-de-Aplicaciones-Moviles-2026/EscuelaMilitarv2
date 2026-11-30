package com.example.aplicacinejercito.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.aplicacinejercito.model.ClimaUiState
import com.example.aplicacinejercito.model.Fechas
import com.example.aplicacinejercito.repository.ClimaRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import retrofit2.HttpException
import java.io.IOException
import java.time.Clock

class ClimaViewModel(private val repository: ClimaRepository, private val clock: Clock = Clock.system(Fechas.zona)) : ViewModel() {
    private val _estado = MutableStateFlow(ClimaUiState())
    val estado = _estado.asStateFlow()
    private val consulta = Mutex()

    suspend fun actualizar(forzar: Boolean = false) {
        if (!consulta.tryLock()) return
        try {
            val anterior = _estado.value
            val edad = anterior.pronostico?.let { clock.millis() - it.consultadoEn }
            if (!forzar && anterior.error == null && edad != null && edad in 0 until INTERVALO_MS) return
            _estado.update { it.copy(cargando = true, error = null) }
            try {
                _estado.value = ClimaUiState(pronostico = repository.consultar())
            } catch (e: CancellationException) {
                _estado.update { it.copy(cargando = false) }
                throw e
            } catch (e: Exception) {
                val mensaje = when (e) {
                    is HttpException -> "El servicio de clima no está disponible. Inténtalo más tarde."
                    is IOException -> "No se pudo consultar el clima. Revisa tu conexión a internet."
                    else -> "No se recibieron datos válidos de clima. Vuelve a intentarlo."
                }
                _estado.update { it.copy(cargando = false, error = mensaje) }
            }
        } finally { consulta.unlock() }
    }
    fun reintentar() { viewModelScope.launch { actualizar(forzar = true) } }

    companion object { const val INTERVALO_MS = 15 * 60 * 1000L }
}
