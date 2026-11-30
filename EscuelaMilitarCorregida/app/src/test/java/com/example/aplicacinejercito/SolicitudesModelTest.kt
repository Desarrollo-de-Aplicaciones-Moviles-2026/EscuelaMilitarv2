package com.example.aplicacinejercito

import com.example.aplicacinejercito.model.*
import org.junit.Assert.*
import org.junit.Test

class SolicitudesModelTest {
    private val cadete = UsuarioModel("u", "Martín", "m.leiva@escuelamilitar.cl")
    private val teniente = UsuarioModel("v", "Valentina", "v.soto@escuelamilitar.cl", grado = Grado.TENIENTE)
    private val base = ReservaModel("r1", "u", "c1", "2026-11-29", 11, EstadoReserva.PENDIENTE, "2026-11-23")
    private val datos = DatosApp(usuarios = listOf(cadete, teniente), reservas = listOf(base,
        base.copy(id = "r2", usuarioId = "v", horaInicio = 9),
        base.copy(id = "r3", estado = EstadoReserva.CONFIRMADA, fecha = "2026-11-28"),
        base.copy(id = "r4", usuarioId = "v", estado = EstadoReserva.RECHAZADA, fecha = "2026-11-27"),
        base.copy(id = "r5", usuarioId = "desconocido", estado = EstadoReserva.CANCELADA)))
    @Test fun `bandeja filtra estado y grado conserva orden y solo selecciona pendientes`() {
        assertEquals(2, SolicitudesModel.contarPendientes(datos))
        assertEquals(3, SolicitudesModel.contarProcesadas(datos))
        assertEquals(listOf("r2", "r1"), SolicitudesModel.filtrar(datos, SolicitudesUiState()).map { it.id })
        assertEquals(listOf("r2"), SolicitudesModel.filtrar(datos, SolicitudesUiState(grado = "Teniente")).map { it.id })
        assertEquals(listOf("r4", "r3", "r5"), SolicitudesModel.filtrar(datos, SolicitudesUiState(bandeja = BandejaSolicitudes.PROCESADAS)).map { it.id })
        assertNull(SolicitudesModel.gradoDe(datos, datos.reservas.last()))
        val conteos = SolicitudesModel.contarPorGrado(datos, BandejaSolicitudes.PENDIENTES).associate { it.clave to it.cantidad }
        assertEquals(mapOf("Todos" to 2, "Cadete" to 1, "Cabo" to 0, "Teniente" to 1), conteos)
        assertEquals(3, SolicitudesModel.contarPorGrado(datos, BandejaSolicitudes.PROCESADAS).first().cantidad)
        assertEquals(setOf("r1", "r2"), SolicitudesModel.seleccionables(datos.reservas))
    }
    @Test fun `expiradas se separan de procesadas y limpiar oculta solo las archivadas`() {
        val nuevas = datos.copy(reservas = datos.reservas + listOf(base.copy(id = "e1", estado = EstadoReserva.EXPIRADA),
            base.copy(id = "e2", estado = EstadoReserva.EXPIRADA, archivada = true)))
        assertEquals(1, SolicitudesModel.contarExpiradas(nuevas))
        assertEquals(3, SolicitudesModel.contarProcesadas(nuevas))
        val filtros = SolicitudesUiState(bandeja = BandejaSolicitudes.EXPIRADAS)
        assertEquals(listOf("e1"), SolicitudesModel.filtrar(nuevas, filtros).map { it.id })
        assertEquals(1, SolicitudesModel.contarPorGrado(nuevas, filtros.bandeja).first().cantidad)
        assertTrue(SolicitudesModel.seleccionables(SolicitudesModel.filtrar(nuevas, filtros)).isEmpty())
    }
    @Test fun `conflicto exige misma instalacion fecha y hora`() {
        assertTrue(SolicitudesModel.conflictoDeHorario(listOf(base, base.copy(id = "otra", usuarioId = "v"))))
        assertFalse(SolicitudesModel.conflictoDeHorario(listOf(base, base.copy(id = "otra", canchaId = "c2"))))
        assertFalse(SolicitudesModel.conflictoDeHorario(listOf(base, base.copy(id = "otra", horaInicio = 12))))
        assertFalse(SolicitudesModel.conflictoDeHorario(listOf(base, base.copy(id = "otra", fecha = "2026-11-30"))))
    }
    @Test fun `semana empieza el lunes y cruza mes y ano con siete dias consecutivos`() {
        val dias = CalendarioModel.diasSemana(java.time.LocalDate.parse("2027-01-01"))
        assertEquals(java.time.LocalDate.parse("2026-12-28"), dias.first())
        assertEquals(java.time.LocalDate.parse("2027-01-03"), dias.last())
        assertEquals(7, dias.size)
        assertEquals(dias, CalendarioModel.diasSemana(dias.last()))
    }
}
