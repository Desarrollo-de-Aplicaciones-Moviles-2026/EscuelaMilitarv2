package com.example.aplicacinejercito.repository

import com.example.aplicacinejercito.data.ClimaApi
import com.example.aplicacinejercito.model.*
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime

class ClimaRepository(private val api: ClimaApi, private val clock: Clock = Clock.system(Fechas.zona)) {
    suspend fun consultar(): PronosticoClima {
        val respuesta = api.consultar()
        val actual = requireNotNull(respuesta.current) { "Falta el clima actual." }
        val temperatura = requireNotNull(actual.temperatura?.takeIf { it.isFinite() }) { "Falta la temperatura." }
        val hora = LocalDateTime.parse(requireNotNull(actual.time))
        val diario = requireNotNull(respuesta.daily) { "Falta el pronóstico." }
        val fechas = diario.time.orEmpty().take(3)
        require(fechas.isNotEmpty()) { "Faltan las fechas del pronóstico." }
        val dias = fechas.mapIndexed { i, fecha ->
            DiaClima(LocalDate.parse(requireNotNull(fecha)), diario.codigos?.getOrNull(i),
                diario.minimas?.getOrNull(i)?.takeIf { it.isFinite() },
                diario.maximas?.getOrNull(i)?.takeIf { it.isFinite() },
                diario.lluvias?.getOrNull(i)?.takeIf { it in 0..100 })
        }
        return PronosticoClima(temperatura, actual.codigo, actual.viento?.takeIf { it.isFinite() && it >= 0 },
            hora, dias, clock.millis())
    }
}
