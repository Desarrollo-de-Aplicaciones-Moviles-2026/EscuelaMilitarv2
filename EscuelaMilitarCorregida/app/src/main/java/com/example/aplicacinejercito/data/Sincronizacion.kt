package com.example.aplicacinejercito.data

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/** Proyecto Supabase de la app. La clave es publicable: se usa sin login, con reglas RLS en el servidor. */
object ConfigSupabase {
    const val URL = "https://lxabfkbpavdteynwabgt.supabase.co"
    const val CLAVE_PUBLICABLE = "sb_publishable_ssjV0vgRlDlrl8o6hkJSKg_SlTZHtg5"
}

/** Tabla local que se replica: clave primaria y columnas que viajan al servidor. */
internal data class TablaSync(
    val nombre: String,
    val clave: List<String>,
    val columnas: List<String>,
    val booleanas: Set<String> = emptySet()
)

/** Acceso a las tablas remotas. La implementación real usa la API REST de Supabase. */
interface AlmacenRemoto {
    /** Filas con actualizadoEn >= desde, en orden de cambio. */
    suspend fun leerDesde(tabla: String, desde: Long): List<JSONObject>
    /** Inserta o reemplaza por las columnas de [claves]. */
    suspend fun guardar(tabla: String, filas: List<JSONObject>, claves: List<String>)
    suspend fun eliminar(tabla: String, valores: Map<String, String>)
}

/** Sincronización de Room con Supabase. Los cambios locales se registran con disparadores SQLite. */
internal object Sincronizacion {
    const val TABLA_BORRADOS = "borrados"
    private const val SEPARADOR = "|"
    private const val AHORA = "CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)"

    val tablas = listOf(
        TablaSync("usuarios", listOf("id"), listOf("id", "nombre", "correo", "grado", "compania", "rol", "activo"), setOf("activo")),
        TablaSync("canchas", listOf("id"), listOf("id", "nombre", "tipo", "capacidad", "estado", "horaApertura", "horaCierre",
            "observaciones", "activa", "diasActivos", "bloquesDisponibles"), setOf("activa")),
        TablaSync("reservas", listOf("id"), listOf("id", "usuarioId", "canchaId", "fecha", "horaInicio", "estado", "semanaSolicitud")),
        TablaSync("politicas", listOf("grado"), listOf("grado", "tokensSemana", "anticipacionDias", "requiereAprobacion"), setOf("requiereAprobacion")),
        TablaSync("eventos", listOf("id"), listOf("id", "nombre", "disciplina", "fecha", "horaInicio", "horaFin", "cupoEquipos",
            "minimoIntegrantes", "descripcion", "activo"), setOf("activo")),
        TablaSync("evento_canchas", listOf("eventoId", "canchaId"), listOf("eventoId", "canchaId")),
        TablaSync("equipos", listOf("id"), listOf("id", "eventoId", "capitanId", "nombre", "compania")),
        TablaSync("equipo_integrantes", listOf("equipoId", "usuarioId"), listOf("equipoId", "usuarioId")),
        TablaSync("espera", listOf("id"), listOf("id", "usuarioId", "canchaId", "fecha", "horaInicio", "creadaEn")),
        TablaSync("notificaciones", listOf("id"), listOf("id", "usuarioId", "titulo", "detalle", "creadoEn", "tipo")),
    )
    private val porNombre = tablas.associateBy { it.nombre }

    /** Crea disparadores y tablas auxiliares. Es idempotente: se ejecuta al abrir la base. */
    fun instalar(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_estado (id INTEGER PRIMARY KEY CHECK (id = 1), pausado INTEGER NOT NULL DEFAULT 0, inicializado INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("INSERT OR IGNORE INTO sync_estado (id, pausado, inicializado) VALUES (1, 0, 0)")
        db.execSQL("CREATE TABLE IF NOT EXISTS cambios (tabla TEXT NOT NULL, clave TEXT NOT NULL, ts INTEGER NOT NULL, borrado INTEGER NOT NULL, PRIMARY KEY (tabla, clave))")
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_pull (tabla TEXT NOT NULL PRIMARY KEY, ultimo INTEGER NOT NULL)")
        for (t in tablas) {
            val n = t.nombre
            db.execSQL("CREATE TRIGGER IF NOT EXISTS sync_${n}_alta AFTER INSERT ON \"$n\" WHEN (SELECT pausado FROM sync_estado) = 0 " +
                "BEGIN INSERT OR REPLACE INTO cambios (tabla, clave, ts, borrado) VALUES ('$n', ${expresionClave(t, "NEW")}, $AHORA, 0); END")
            db.execSQL("CREATE TRIGGER IF NOT EXISTS sync_${n}_modif AFTER UPDATE ON \"$n\" WHEN (SELECT pausado FROM sync_estado) = 0 " +
                "BEGIN INSERT OR REPLACE INTO cambios (tabla, clave, ts, borrado) VALUES ('$n', ${expresionClave(t, "NEW")}, $AHORA, 0); END")
            db.execSQL("CREATE TRIGGER IF NOT EXISTS sync_${n}_baja AFTER DELETE ON \"$n\" WHEN (SELECT pausado FROM sync_estado) = 0 " +
                "BEGIN INSERT OR REPLACE INTO cambios (tabla, clave, ts, borrado) VALUES ('$n', ${expresionClave(t, "OLD")}, $AHORA, 1); END")
        }
        val inicializado = db.query("SELECT inicializado FROM sync_estado").use { it.moveToFirst() && it.getInt(0) == 1 }
        if (!inicializado) {
            // Primera vez: todo lo que ya existe en el teléfono queda pendiente de subir.
            for (t in tablas) {
                db.execSQL("INSERT OR IGNORE INTO cambios (tabla, clave, ts, borrado) SELECT '${t.nombre}', ${expresionClave(t, null)}, $AHORA, 0 FROM \"${t.nombre}\"")
            }
            db.execSQL("UPDATE sync_estado SET inicializado = 1")
        }
    }

    suspend fun sincronizar(db: SupportSQLiteDatabase, almacen: AlmacenRemoto) {
        subir(db, almacen)
        bajar(db, almacen)
    }

    private data class Pendiente(val tabla: String, val clave: String, val ts: Long, val borrado: Boolean)

    private suspend fun subir(db: SupportSQLiteDatabase, almacen: AlmacenRemoto) {
        val pendientes = db.query("SELECT tabla, clave, ts, borrado FROM cambios ORDER BY ts").use { c ->
            buildList { while (c.moveToNext()) add(Pendiente(c.getString(0), c.getString(1), c.getLong(2), c.getInt(3) == 1)) }
        }
        pendientes.groupBy { it.tabla }.forEach { (nombre, grupo) ->
            val spec = porNombre.getValue(nombre)
            val filas = grupo.filter { !it.borrado }.mapNotNull { p -> leerFila(db, spec, p.clave)?.put("actualizadoEn", p.ts) }
            if (filas.isNotEmpty()) almacen.guardar(nombre, filas, spec.clave)
            grupo.filter { it.borrado }.forEach { p ->
                almacen.eliminar(nombre, valoresClave(spec, p.clave))
                almacen.guardar(TABLA_BORRADOS, listOf(JSONObject().put("tabla", nombre).put("clave", p.clave).put("actualizadoEn", p.ts)), listOf("tabla", "clave"))
            }
            grupo.forEach { p -> db.execSQL("DELETE FROM cambios WHERE tabla = ? AND clave = ? AND ts = ?", arrayOf<Any?>(p.tabla, p.clave, p.ts)) }
        }
    }

    private suspend fun bajar(db: SupportSQLiteDatabase, almacen: AlmacenRemoto) {
        val borrados = almacen.leerDesde(TABLA_BORRADOS, ultimo(db, TABLA_BORRADOS))
        sinDisparadores(db) {
            borrados.forEach { b -> porNombre[b.getString("tabla")]?.let { spec -> eliminarLocal(db, spec, b.getString("clave")) } }
        }
        guardarUltimo(db, TABLA_BORRADOS, borrados.maxOfOrNull { it.getLong("actualizadoEn") } ?: ultimo(db, TABLA_BORRADOS))
        for (spec in tablas) {
            val desde = ultimo(db, spec.nombre)
            val filas = almacen.leerDesde(spec.nombre, desde)
            sinDisparadores(db) {
                // Lo que este teléfono cambió y aún no subió tiene prioridad sobre el servidor.
                filas.filterNot { pendiente(db, spec, claveDe(spec, it)) }.forEach { aplicarFila(db, spec, it) }
            }
            guardarUltimo(db, spec.nombre, filas.maxOfOrNull { it.getLong("actualizadoEn") } ?: desde)
        }
    }

    /** Ejecuta [bloque] sin registrar cambios: se usa al aplicar datos que vienen del servidor. */
    private fun <T> sinDisparadores(db: SupportSQLiteDatabase, bloque: () -> T): T {
        db.execSQL("UPDATE sync_estado SET pausado = 1")
        try { return bloque() } finally { db.execSQL("UPDATE sync_estado SET pausado = 0") }
    }

    private fun expresionClave(t: TablaSync, prefijo: String?): String =
        t.clave.joinToString(" || '$SEPARADOR' || ") { if (prefijo == null) "\"$it\"" else "$prefijo.\"$it\"" }

    private fun valoresClave(spec: TablaSync, clave: String): Map<String, String> =
        spec.clave.zip(clave.split(SEPARADOR)).toMap()

    private fun claveDe(spec: TablaSync, fila: JSONObject): String = spec.clave.joinToString(SEPARADOR) { fila.getString(it) }

    private fun leerFila(db: SupportSQLiteDatabase, spec: TablaSync, clave: String): JSONObject? {
        val valores = valoresClave(spec, clave)
        val donde = spec.clave.joinToString(" AND ") { "\"$it\" = ?" }
        val columnas = spec.columnas.joinToString(", ") { "\"$it\"" }
        val args: Array<Any?> = spec.clave.map<String, Any?> { valores.getValue(it) }.toTypedArray()
        return db.query("SELECT $columnas FROM \"${spec.nombre}\" WHERE $donde", args).use { c ->
            if (!c.moveToFirst()) return@use null
            val fila = JSONObject()
            spec.columnas.forEachIndexed { i, col ->
                fila.put(col, when {
                    col in spec.booleanas -> c.getLong(i) != 0L
                    c.getType(i) == Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                    else -> c.getString(i)
                })
            }
            fila
        }
    }

    private fun aplicarFila(db: SupportSQLiteDatabase, spec: TablaSync, fila: JSONObject) {
        val columnas = spec.columnas.joinToString(", ") { "\"$it\"" }
        val marcas = spec.columnas.joinToString(", ") { "?" }
        val valores: Array<Any?> = spec.columnas.map { col ->
            val v = fila.get(col)
            when {
                col in spec.booleanas -> if (v as Boolean) 1L else 0L
                v is Number -> v.toLong()
                else -> v.toString()
            }
        }.toTypedArray()
        db.execSQL("INSERT OR REPLACE INTO \"${spec.nombre}\" ($columnas) VALUES ($marcas)", valores)
    }

    private fun eliminarLocal(db: SupportSQLiteDatabase, spec: TablaSync, clave: String) {
        val valores = valoresClave(spec, clave)
        val donde = spec.clave.joinToString(" AND ") { "\"$it\" = ?" }
        db.execSQL("DELETE FROM \"${spec.nombre}\" WHERE $donde", spec.clave.map<String, Any?> { valores.getValue(it) }.toTypedArray())
    }

    private fun pendiente(db: SupportSQLiteDatabase, spec: TablaSync, clave: String): Boolean =
        db.query("SELECT 1 FROM cambios WHERE tabla = ? AND clave = ?", arrayOf<Any?>(spec.nombre, clave)).use { it.moveToFirst() }

    private fun ultimo(db: SupportSQLiteDatabase, tabla: String): Long =
        db.query("SELECT ultimo FROM sync_pull WHERE tabla = ?", arrayOf<Any?>(tabla)).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    private fun guardarUltimo(db: SupportSQLiteDatabase, tabla: String, valor: Long) {
        db.execSQL("INSERT OR REPLACE INTO sync_pull (tabla, ultimo) VALUES (?, ?)", arrayOf<Any?>(tabla, valor))
    }
}

/** Cliente REST de Supabase. Sin login: la seguridad depende de las reglas RLS del servidor. */
class SupabaseRest(private val url: String = ConfigSupabase.URL, private val clave: String = ConfigSupabase.CLAVE_PUBLICABLE) : AlmacenRemoto {
    override suspend fun leerDesde(tabla: String, desde: Long): List<JSONObject> {
        val arreglo = JSONArray(peticion("GET", "$tabla?actualizadoEn=gte.$desde&order=actualizadoEn.asc", null, null))
        return List(arreglo.length()) { arreglo.getJSONObject(it) }
    }

    override suspend fun guardar(tabla: String, filas: List<JSONObject>, claves: List<String>) {
        peticion("POST", "$tabla?on_conflict=${claves.joinToString(",")}", JSONArray(filas).toString(), "resolution=merge-duplicates,return=minimal")
    }

    override suspend fun eliminar(tabla: String, valores: Map<String, String>) {
        val filtro = valores.entries.joinToString("&") { "${it.key}=eq.${URLEncoder.encode(it.value, "UTF-8")}" }
        peticion("DELETE", "$tabla?$filtro", null, "return=minimal")
    }

    private fun peticion(metodo: String, ruta: String, cuerpo: String?, preferencia: String?): String {
        val conexion = (URL("$url/rest/v1/$ruta").openConnection() as HttpURLConnection).apply {
            requestMethod = metodo
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("apikey", clave)
            setRequestProperty("Accept", "application/json")
            if (preferencia != null) setRequestProperty("Prefer", preferencia)
            if (cuerpo != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            }
        }
        try {
            val codigo = conexion.responseCode
            val flujo = if (codigo < 400) conexion.inputStream else conexion.errorStream
            val texto = flujo?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (codigo >= 400) throw IOException("Supabase respondió $codigo: $texto")
            return texto
        } finally {
            conexion.disconnect()
        }
    }
}
