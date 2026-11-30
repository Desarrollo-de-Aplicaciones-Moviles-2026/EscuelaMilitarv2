package com.example.aplicacinejercito.model

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.Ignore
import androidx.room.PrimaryKey

enum class EstadoReserva(val etiqueta: String) {
    PENDIENTE("Pendiente"), CONFIRMADA("Confirmada"), RECHAZADA("Rechazada"), CANCELADA("Cancelada"), EXPIRADA("Expirada")
}

@Entity(tableName = "reservas", indices = [Index(value = ["canchaId", "fecha", "horaInicio"])])
data class ReservaModel(
    @PrimaryKey val id: String,
    val usuarioId: String,
    val canchaId: String,
    val fecha: String,
    val horaInicio: Int,
    val estado: EstadoReserva,
    val semanaSolicitud: String,
    @ColumnInfo(defaultValue = "0") val archivada: Boolean = false
) {
    @get:Ignore
    val ocupaHorario: Boolean get() = estado == EstadoReserva.CONFIRMADA
    @get:Ignore
    val activa: Boolean get() = estado == EstadoReserva.PENDIENTE || estado == EstadoReserva.CONFIRMADA
}
