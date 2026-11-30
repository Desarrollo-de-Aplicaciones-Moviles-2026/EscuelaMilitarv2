package com.example.aplicacinejercito

import com.example.aplicacinejercito.data.crearClimaApi
import com.example.aplicacinejercito.repository.ClimaRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Prueba optativa de conectividad. En la verificación del APK se habilita explícitamente. */
class ClimaApiRealTest {
    @Test fun `Open Meteo real entrega clima actual y tres dias mediante Retrofit`() = runBlocking {
        assumeTrue("Define PROBAR_CLIMA_REAL=true para consultar el servicio externo.", System.getenv("PROBAR_CLIMA_REAL") == "true")
        val clima = ClimaRepository(crearClimaApi()).consultar()
        assertTrue(clima.temperatura.isFinite())
        assertEquals(3, clima.dias.size)
        assertEquals(3, clima.dias.map { it.fecha }.toSet().size)
        assertTrue(clima.dias.all { it.minima != null && it.maxima != null && it.minima <= it.maxima })
        assertTrue(clima.dias.all { it.probabilidadLluvia == null || it.probabilidadLluvia in 0..100 })
        println("Open-Meteo real: ${clima.horaDatos}, ${clima.temperatura} °C, ${clima.dias.size} días, sin credenciales.")
    }
}
