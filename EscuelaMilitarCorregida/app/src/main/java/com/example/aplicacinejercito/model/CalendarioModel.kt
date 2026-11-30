package com.example.aplicacinejercito.model

import java.time.LocalDate

object CalendarioModel {
    fun diasSemana(fecha: LocalDate): List<LocalDate> {
        val lunes = LocalDate.parse(Fechas.semana(fecha))
        return (0L..6L).map(lunes::plusDays)
    }
}
