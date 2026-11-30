package com.example.aplicacinejercito

import com.example.aplicacinejercito.data.crearClimaApi
import com.example.aplicacinejercito.model.descripcionClima
import com.example.aplicacinejercito.repository.ClimaRepository
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class ClimaRepositoryTest {
    private lateinit var servidor: MockWebServer
    private lateinit var repo: ClimaRepository
    private val clock = Clock.fixed(Instant.parse("2026-11-28T21:30:00Z"), ZoneId.of("America/Santiago"))
    private val respuesta = """{
        "current":{"time":"2026-11-28T18:30","temperature_2m":26.4,"weather_code":2,"wind_speed_10m":12.5},
        "daily":{"time":["2026-11-28","2026-11-29","2026-11-30"],"weather_code":[3,61,95],
        "temperature_2m_max":[31.0,30.3,29.7],"temperature_2m_min":[17.2,15.9,18.0],"precipitation_probability_max":[0,8,80]}
    }"""
    @Before fun preparar() {
        servidor = MockWebServer().apply { start() }
        repo = ClimaRepository(crearClimaApi(servidor.url("/").toString()), clock)
    }
    @After fun cerrar() { servidor.shutdown() }
    private fun responder(json: String) { servidor.enqueue(MockResponse().setBody(json).setHeader("Content-Type", "application/json")) }

    @Test fun `Retrofit pide Santiago tres dias y hora de Chile sin credenciales de la app`() = runBlocking {
        responder(respuesta)
        val clima = repo.consultar()
        val peticion = servidor.takeRequest()
        assertEquals("GET", peticion.method)
        val url = peticion.requestUrl!!
        assertEquals("/v1/forecast", url.encodedPath)
        assertEquals("-33.45", url.queryParameter("latitude"))
        assertEquals("-70.67", url.queryParameter("longitude"))
        assertEquals("3", url.queryParameter("forecast_days"))
        assertEquals("America/Santiago", url.queryParameter("timezone"))
        assertEquals("celsius", url.queryParameter("temperature_unit"))
        assertEquals("kmh", url.queryParameter("wind_speed_unit"))
        assertTrue(url.queryParameter("daily")!!.contains("precipitation_probability_max"))
        assertNull(peticion.getHeader("Authorization"))
        assertEquals(26.4, clima.temperatura, 0.001)
        assertEquals("Parcialmente nublado", descripcionClima(clima.codigo))
        assertEquals(3, clima.dias.size)
        assertEquals(0, clima.dias[0].probabilidadLluvia)
        assertEquals("2026-11-29", clima.dias[1].fecha.toString())
        assertEquals(30.3, clima.dias[1].maxima!!, 0.001)
        assertEquals("Tormenta", descripcionClima(clima.dias[2].codigo))
        assertEquals(clock.millis(), clima.consultadoEn)
    }
    @Test fun `ceros son datos validos y valores diarios ausentes no se convierten en cero`() = runBlocking {
        responder("""{"current":{"time":"2026-11-28T18:30","temperature_2m":0,"weather_code":0,"wind_speed_10m":0},
            "daily":{"time":["2026-11-28","2026-11-29"],"weather_code":[999,null],"temperature_2m_max":[10],"temperature_2m_min":[0,null],"precipitation_probability_max":[0,101]}}""")
        val clima = repo.consultar()
        assertEquals(0.0, clima.temperatura, 0.0)
        assertEquals(0.0, clima.viento!!, 0.0)
        assertEquals("Despejado", descripcionClima(clima.codigo))
        assertEquals("Sin descripción", descripcionClima(clima.dias[0].codigo))
        assertEquals(0, clima.dias[0].probabilidadLluvia)
        assertNull(clima.dias[1].maxima)
        assertNull(clima.dias[1].minima)
        assertNull(clima.dias[1].probabilidadLluvia)
    }
    @Test fun `respuestas incompletas o fechas invalidas no fabrican un clima exitoso`() = runBlocking {
        listOf("{}", respuesta.replace("26.4", "null"), respuesta.replace("2026-11-29", "fecha-invalida"),
            respuesta.replace("2026-11-28T18:30", "hora-invalida")).forEach {
            responder(it)
            assertTrue(runCatching { repo.consultar() }.isFailure)
        }
    }
}
