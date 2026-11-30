package com.example.aplicacinejercito.model

import java.time.LocalDate
import java.time.LocalDateTime

data class DiaClima(
    val fecha: LocalDate, val codigo: Int?, val minima: Double?,
    val maxima: Double?, val probabilidadLluvia: Int?
)
data class PronosticoClima(
    val temperatura: Double, val codigo: Int?, val viento: Double?,
    val horaDatos: LocalDateTime, val dias: List<DiaClima>, val consultadoEn: Long
)
data class ClimaUiState(
    val cargando: Boolean = false, val pronostico: PronosticoClima? = null, val error: String? = null
)

/** Códigos WMO publicados por Open-Meteo. Los nuevos códigos tienen una etiqueta de respaldo. */
fun descripcionClima(codigo: Int?): String = when (codigo) {
    0 -> "Despejado"
    1 -> "Mayormente despejado"
    2 -> "Parcialmente nublado"
    3 -> "Nublado"
    45, 48 -> "Niebla"
    51, 53, 55 -> "Llovizna"
    56, 57 -> "Llovizna helada"
    61 -> "Lluvia débil"
    63 -> "Lluvia moderada"
    65 -> "Lluvia intensa"
    66, 67 -> "Lluvia helada"
    71, 73, 75, 77, 85, 86 -> "Nieve"
    80, 81, 82 -> "Chubascos"
    95, 96, 97, 99 -> "Tormenta"
    else -> "Sin descripción"
}
