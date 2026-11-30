package com.example.aplicacinejercito.model

// Reglas de filtrado de la bandeja de solicitudes. Sin estado de UI ni dependencias de Android.
// clave: valor de SolicitudesUiState.grado; etiqueta: texto del chip en plural.
data class ConteoGrado(val clave: String, val etiqueta: String, val cantidad: Int)

object SolicitudesModel {
    const val TODOS = "Todos"

    fun pendiente(reserva: ReservaModel): Boolean = reserva.estado == EstadoReserva.PENDIENTE && !reserva.archivada

    fun contarPendientes(datos: DatosApp): Int = datos.reservas.count(::pendiente)

    fun contarProcesadas(datos: DatosApp): Int = datos.reservas.count { pertenece(it, BandejaSolicitudes.PROCESADAS) }
    fun contarExpiradas(datos: DatosApp): Int = datos.reservas.count { pertenece(it, BandejaSolicitudes.EXPIRADAS) }

    private fun pertenece(r: ReservaModel, bandeja: BandejaSolicitudes): Boolean = !r.archivada && when (bandeja) {
        BandejaSolicitudes.PENDIENTES -> pendiente(r)
        BandejaSolicitudes.PROCESADAS -> r.estado in listOf(EstadoReserva.CONFIRMADA, EstadoReserva.RECHAZADA, EstadoReserva.CANCELADA)
        BandejaSolicitudes.EXPIRADAS -> r.estado == EstadoReserva.EXPIRADA
    }

    fun filtrar(datos: DatosApp, filtros: SolicitudesUiState): List<ReservaModel> =
        datos.reservas
            .filter { pertenece(it, filtros.bandeja) }
            .filter { filtros.grado == TODOS || gradoDe(datos, it)?.etiqueta == filtros.grado }
            .sortedWith(compareBy({ it.fecha }, { it.horaInicio }))

    // Conteo por grado sobre la pestaña activa, para mostrar en los filtros.
    fun contarPorGrado(datos: DatosApp, bandeja: BandejaSolicitudes): List<ConteoGrado> {
        val base = datos.reservas.filter { pertenece(it, bandeja) }
        return listOf(ConteoGrado(TODOS, "Todos", base.size)) + Grado.entries.map { grado ->
            ConteoGrado(grado.etiqueta, grado.etiqueta + "s", base.count { gradoDe(datos, it) == grado })
        }
    }

    fun gradoDe(datos: DatosApp, reserva: ReservaModel): Grado? =
        datos.usuarios.firstOrNull { it.id == reserva.usuarioId }?.grado

    fun conflictoDeHorario(reservas: List<ReservaModel>): Boolean =
        reservas.groupBy { Triple(it.canchaId, it.fecha, it.horaInicio) }.values.any { it.size > 1 }

    const val MENSAJE_CONFLICTO = "No puedes aprobar dos solicitudes de la misma instalación, fecha y horario. Ajusta la selección."

    // Solo las pendientes pueden aprobarse o rechazarse en lote.
    fun seleccionables(reservas: List<ReservaModel>): Set<String> =
        reservas.filter(::pendiente).map { it.id }.toSet()
}
