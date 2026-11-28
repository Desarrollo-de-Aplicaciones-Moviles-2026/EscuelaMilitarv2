package com.example.aplicacinejercito

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.aplicacinejercito.data.AlmacenRemoto
import com.example.aplicacinejercito.data.AppDatabase
import com.example.aplicacinejercito.data.Sincronizacion
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.repository.DeportesRepository
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Servidor simulado: guarda filas JSON por tabla, igual que las tablas remotas. */
private class AlmacenEnMemoria : AlmacenRemoto {
    val tablas = mutableMapOf<String, MutableMap<String, JSONObject>>()

    override suspend fun leerDesde(tabla: String, desde: Long): List<JSONObject> =
        (tablas[tabla]?.values ?: emptyList()).filter { it.getLong("actualizadoEn") >= desde }
            .sortedBy { it.getLong("actualizadoEn") }
            .map { JSONObject(it.toString()) }

    override suspend fun guardar(tabla: String, filas: List<JSONObject>, claves: List<String>) {
        val destino = tablas.getOrPut(tabla) { mutableMapOf() }
        filas.forEach { f -> destino[claves.joinToString("|") { f.getString(it) }] = JSONObject(f.toString()) }
    }

    override suspend fun eliminar(tabla: String, valores: Map<String, String>) {
        tablas[tabla]?.remove(valores.values.joinToString("|"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class SincronizacionTest {
    private val clock = Clock.fixed(Instant.parse("2026-10-28T12:00:00Z"), Fechas.zona)
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    /** Base en memoria con los disparadores de sincronización, como en la app real. */
    private fun nuevaBase(): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) { Sincronizacion.instalar(db) }
            }).build()

    @Test fun dosTelefonosComparteDemostracionYCambiosYBorrados() = runBlocking {
        val remoto = AlmacenEnMemoria()
        val a = nuevaBase()
        val b = nuevaBase()
        try {
            val repoA = DeportesRepository(a, clock, remoto)
            val repoB = DeportesRepository(b, clock, remoto)

            // El primer teléfono siembra los datos de demostración y los sube.
            repoA.sincronizar(); repoA.inicializar(); repoA.sincronizar()
            // El segundo baja lo que ya existe; no crea datos propios.
            repoB.sincronizar(); repoB.inicializar(); repoB.sincronizar()
            assertEquals(repoA.observarDatos().first().usuarios.size, repoB.observarDatos().first().usuarios.size)
            assertEquals(a.dao().reservas().size, b.dao().reservas().size)
            assertEquals(EstadoReserva.PENDIENTE, b.dao().reserva("demo3")?.estado)

            // Un cambio en A aparece en B.
            repoA.resolverSolicitud("admin", "demo3", true)
            repoA.sincronizar(); repoB.sincronizar()
            assertEquals(EstadoReserva.CONFIRMADA, b.dao().reserva("demo3")?.estado)

            // Un borrado en A (lista de espera) desaparece también en B.
            a.openHelper.writableDatabase.execSQL("INSERT INTO espera (id, usuarioId, canchaId, fecha, horaInicio, creadaEn) VALUES ('e1', 'ml', 'tenis', '2026-10-29', 11, 1)")
            repoA.sincronizar(); repoB.sincronizar()
            assertNotNull(b.dao().espera("tenis", "2026-10-29", 11).firstOrNull { it.id == "e1" })
            a.dao().eliminarEspera("e1")
            repoA.sincronizar(); repoB.sincronizar()
            assertTrue(b.dao().espera("tenis", "2026-10-29", 11).none { it.id == "e1" })
        } finally {
            a.close(); b.close()
        }
    }

    @Test fun sinServidorLaAppSigueFuncionandoConDatosLocales() = runBlocking {
        val base = nuevaBase()
        try {
            val repo = DeportesRepository(base, clock, null)
            assertFalse(repo.sincronizar())
            repo.inicializar()
            assertEquals(5, base.dao().reservas().count { it.estado == EstadoReserva.PENDIENTE })
        } finally { base.close() }
    }
}
