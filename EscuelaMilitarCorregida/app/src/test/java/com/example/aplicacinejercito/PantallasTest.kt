package com.example.aplicacinejercito

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.compose.*
import com.example.aplicacinejercito.data.DatosDemostracion
import com.example.aplicacinejercito.model.*
import com.example.aplicacinejercito.navigation.Rutas
import com.example.aplicacinejercito.ui.components.*
import com.example.aplicacinejercito.ui.screens.*
import com.example.aplicacinejercito.ui.theme.AplicacinEjercitoTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PantallasTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val usuario = DatosDemostracion.usuarios.first { it.id == "vs" }
    private val datos = DatosApp(usuarios = DatosDemostracion.usuarios, canchas = DatosDemostracion.canchas,
        politicas = DatosDemostracion.politicas, eventos = DatosDemostracion.eventos(Fechas.hoy()), eventoCanchas = DatosDemostracion.eventoCanchas)
    private fun captura(nombre: String) {
        compose.waitForIdle()
        compose.runOnIdle {
            val vista = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(vista.width, vista.height, Bitmap.Config.ARGB_8888)
            vista.draw(Canvas(bitmap))
            val archivo = File("build/capturas-pruebas/$nombre.png")
            archivo.parentFile?.mkdirs()
            archivo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
    @Test fun solicitudesTienenExpiradasYRechazoDirectoSinEtiquetaPendiente() {
        var rechazos = 0
        var limpiezas = 0
        val base = ReservaModel("r", "ml", "tenis", Fechas.hoy().plusDays(1).toString(), 11, EstadoReserva.PENDIENTE, Fechas.semana(Fechas.hoy()))
        compose.setContent { AplicacinEjercitoTheme { Surface {
            var filtros by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(SolicitudesUiState()) }
            SolicitudesScreen(datos.copy(reservas = listOf(base, base.copy(id = "exp", estado = EstadoReserva.EXPIRADA))), filtros, false,
                { filtros = it(filtros) }, {}, { rechazos++ }, { limpiezas++ })
        } } }
        compose.onNodeWithText("Pendiente", substring = false).assertDoesNotExist()
        compose.onNodeWithText("Estado", substring = false).assertDoesNotExist()
        compose.onNodeWithText("Seleccionar todas").performClick()
        compose.onNodeWithText("Rechazar", substring = false).performClick()
        assertEquals(1, rechazos)
        compose.onNodeWithText("Escribe el motivo").assertDoesNotExist()
        captura("solicitudes-pendientes")
        compose.onNodeWithText("Expiradas (1)").performClick()
        compose.onNodeWithText("Aprobar", substring = false).assertDoesNotExist()
        compose.onNodeWithText("Limpiar", substring = false).performClick()
        assertEquals(1, limpiezas)
        captura("solicitudes-expiradas")
    }
    @Test fun inicioAdminCuentaInstalacionesHabilitadasFueraDelHorarioDeApertura() {
        val noche = Fechas.hoy().atTime(23, 0).atZone(Fechas.zona).toInstant().toEpochMilli()
        val base = datos.canchas.first()
        val canchas = listOf(base, base.copy(id = "segunda"),
            base.copy(id = "mantencion", estado = EstadoCancha.MANTENIMIENTO),
            base.copy(id = "cerrada", estado = EstadoCancha.NO_DISPONIBLE),
            base.copy(id = "archivada", activa = false))
        compose.setContent { AplicacinEjercitoTheme { Surface {
            AdminScreen(AppUiState(datos = datos.copy(canchas = canchas), ahora = noche), {}, {}, {})
        } } }
        compose.onNode(hasText("Disponibles") and hasText("2")).assertExists()
        compose.onNode(hasText("Ocupadas") and hasText("0")).assertExists()
        compose.onNode(hasText("En mantenimiento") and hasText("1")).assertExists()
        compose.onNode(hasText("No disponibles") and hasText("1")).assertExists()
        captura("inicio-admin-fuera-horario")
    }
    @Test fun calendarioSemanalMuestraOtrosDiasYNavegaEntreSemanas() {
        var abierto = ""
        val lunes = java.time.LocalDate.parse(Fechas.semana(Fechas.hoy()))
        val otroDia = if (Fechas.hoy() == lunes) lunes.plusDays(1) else lunes
        val evento = EventoModel("semanal", "Competencia de la semana", "Tenis", otroDia.toString(), 10, 12, 4, 1)
        compose.setContent { AplicacinEjercitoTheme { Surface {
            val reserva = ReservaModel("agenda", usuario.id, "pista", otroDia.toString(), 13, EstadoReserva.CONFIRMADA, Fechas.semana(Fechas.hoy()))
            CalendarioScreen(datos.copy(eventos = listOf(evento), reservas = listOf(reserva)), {}, detalleEvento = { abierto = it })
        } } }
        compose.onNodeWithText("Competencia de la semana", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Semana", substring = false).performClick()
        compose.onNodeWithText("Competencia de la semana", substring = true).assertExists()
        captura("calendario-semanal")
        compose.onNodeWithText("Competencia de la semana", substring = true).performClick()
        assertEquals("semanal", abierto)
        compose.onNodeWithContentDescription("Semana siguiente").performClick()
        compose.onNodeWithText("Competencia de la semana", substring = true).assertDoesNotExist()
        compose.onNodeWithText("No hay actividades en esta semana.").assertExists()
    }
    @Test fun accesoConLetraAmpliadaConservaLosBotonesYElIngreso() {
        var f by androidx.compose.runtime.mutableStateOf(LoginUiState())
        var ingresos = 0
        compose.setContent { AplicacinEjercitoTheme { Surface {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                LoginScreen(f, { f = f.copy(correo = it) }, { f = f.copy(clave = it) }, { ingresos++ }, false, true)
            }
        } } }
        compose.onNodeWithContentDescription("Escuela Militar").assertExists()
        captura("login-emblema-letra-130")
        compose.onNodeWithText("Rellenar cadete").performScrollTo().performClick()
        assertEquals("m.leiva@escuelamilitar.cl", f.correo)
        compose.onNodeWithText("Ingresar").performScrollTo().performClick()
        assertEquals(1, ingresos)
    }
    @Test fun detalleConLetraAmpliadaConservaAccionesDeUsuarioYAdministracion() {
        var esAdmin by androidx.compose.runtime.mutableStateOf(false)
        var equiposCreados = 0
        var ediciones = 0
        var eliminaciones = 0
        val e = EventoModel("detalle", "Encuentro de atletismo", "Atletismo", Fechas.hoy().plusDays(4).toString(), 8, 10, 4, 2)
        val vista = datos.copy(eventos = listOf(e), eventoCanchas = listOf(EventoCanchaModel(e.id, "pista")))
        compose.setContent { AplicacinEjercitoTheme { Surface {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                DetalleEventoScreen(e, vista, if (esAdmin) usuario.copy(rol = Rol.ADMIN) else usuario, false,
                    { equiposCreados++ }, {}, {}, { ediciones++ }, { eliminaciones++ })
            }
        } } }
        captura("detalle-evento-usuario-letra-130")
        compose.onNodeWithText("Eliminar evento").assertDoesNotExist()
        compose.onNodeWithText("Crear mi equipo").performScrollTo().performClick()
        assertEquals(1, equiposCreados)
        compose.runOnIdle { esAdmin = true }
        compose.onNodeWithText("Encuentro de atletismo").performScrollTo()
        captura("detalle-evento-admin-letra-130")
        compose.onNodeWithText("Editar evento").performScrollTo().performClick()
        assertEquals(1, ediciones)
        compose.onNodeWithText("Eliminar evento").performScrollTo().performClick()
        assertEquals(0, eliminaciones)
        compose.onNodeWithText("Eliminar", substring = false).performClick()
        assertEquals(1, eliminaciones)
    }
    @Test fun nuevaReservaMuestraBloquesYNoPideParticipantes() {
        compose.setContent { AplicacinEjercitoTheme { Surface {
            NuevaReservaScreen(ReservaFormulario(fecha = Fechas.hoy().plusDays(1).toString()), datos, DatosDemostracion.politicas.first(), {}, {})
        } } }
        compose.onNodeWithText("Cantidad de participantes").assertDoesNotExist()
        compose.onNodeWithText("08:00 – 09:00").assertExists()
        compose.onNodeWithText("17:00 – 18:00").assertExists()
        captura("nueva-reserva")
    }
    @Test fun pendienteSoloPermiteAprobarORechazarSinMotivos() {
        var rechazada = false
        val reserva = ReservaModel("r", "vs", "pista", Fechas.hoy().plusDays(1).toString(), 9, EstadoReserva.PENDIENTE, Fechas.semana(Fechas.hoy()))
        compose.setContent { AplicacinEjercitoTheme { Surface {
            DetalleReservaScreen(reserva, datos, true, false, {}, {}, { rechazada = true })
        } } }
        compose.onNodeWithText("Cancelar reserva").assertDoesNotExist()
        compose.onNodeWithText("Modificar fecha y hora").assertDoesNotExist()
        compose.onNodeWithText("Rechazar solicitud").performClick()
        assertTrue(rechazada)
        compose.onNodeWithText("Motivo obligatorio").assertDoesNotExist()
        captura("solicitud-pendiente")
    }
    @Test fun barraInferiorRegresaALaRaizDeCadaSeccion() {
        compose.setContent {
            AplicacinEjercitoTheme {
                val nav = rememberNavController()
                AppScaffold(nav, AppUiState(usuario = usuario, datos = datos), false, false, SnackbarHostState()) {
                    NavHost(nav, Rutas.INICIO) {
                        composable(Rutas.INICIO) { Text("Raíz de inicio") }
                        composable(Rutas.EVENTOS) { Column { Text("Raíz de eventos"); Button(onClick = { nav.navigate(Rutas.detalleEvento("e1")) }) { Text("Abrir detalle de prueba") } } }
                        composable(Rutas.DETALLE_EVENTO) { Text("Contenido del detalle") }
                        composable(Rutas.RESERVAS) { Text("Raíz de reservas") }
                        composable(Rutas.CALENDARIO) { Text("Raíz de agenda") }
                        composable(Rutas.PERFIL) { Text("Raíz de perfil") }
                    }
                }
            }
        }
        compose.onNodeWithText("Eventos", substring = false).performClick()
        compose.onNodeWithText("Abrir detalle de prueba").performClick()
        compose.onNodeWithText("Contenido del detalle").assertIsDisplayed()
        compose.onNodeWithText("Reservas", substring = false).performClick()
        compose.onNodeWithText("Eventos", substring = false).performClick()
        compose.onNodeWithText("Raíz de eventos").assertIsDisplayed()
        compose.onNodeWithText("Contenido del detalle").assertDoesNotExist()
    }
    @Test fun titularPuedeRetirarPendienteTrasConfirmar() {
        var cancelada = false
        val reserva = ReservaModel("r", usuario.id, "pista", Fechas.hoy().plusDays(1).toString(), 9, EstadoReserva.PENDIENTE, Fechas.semana(Fechas.hoy()))
        compose.setContent { AplicacinEjercitoTheme { Surface {
            DetalleReservaScreen(reserva, datos, false, false, { cancelada = true })
        } } }
        compose.onNodeWithText("Cancelar solicitud").performScrollTo().performClick()
        assertFalse(cancelada)
        compose.onNodeWithText("Confirmar", substring = false).performClick()
        assertTrue(cancelada)
        captura("cancelar-pendiente")
    }
    @Test fun filtroPorCompaniaConservaIntegrantesDeOtrasCompanias() {
        val capitan = usuario.copy(compania = "Alfa")
        val invitado = capitan.copy(id = "invitado", nombre = "Invitado Bravo", compania = "Bravo")
        val otro = capitan.copy(id = "otro", nombre = "Invitado Charlie", compania = "Charlie")
        var resultado = EquipoFormulario(eventoId = "filtro", integrantes = setOf(capitan.id))
        val e = EventoModel("filtro", "Copa por compañías", "Tenis", Fechas.hoy().plusDays(1).toString(), 10, 12, 4, 2)
        compose.setContent { AplicacinEjercitoTheme { Surface {
            var f by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(resultado) }
            CrearEquipoScreen(f, e, datos.copy(usuarios = listOf(capitan, invitado, otro)), capitan, AccionUiState(),
                { cambio -> f = cambio(f); resultado = f }, {})
        } } }
        compose.onNodeWithText("Todas", substring = false).performClick()
        compose.onNodeWithText("Bravo", substring = false).performClick()
        compose.onNodeWithText("Invitado Charlie", substring = false).assertDoesNotExist()
        compose.onNodeWithText("Invitado Bravo", substring = false).performClick()
        compose.onNodeWithText("Integrantes (2)").assertExists()
        compose.onNodeWithText("Bravo", substring = false).performClick()
        compose.onNodeWithText("Todas", substring = false).performClick()
        compose.onNodeWithText("Invitado Bravo", substring = false).assertIsOn()
        assertEquals(setOf(capitan.id, invitado.id), resultado.integrantes)
        captura("equipo-filtro-compania")
    }
    @Test fun inicioOrdenaEventosYAbreElEventoElegido() {
        var eventoId = ""
        compose.setContent { AplicacinEjercitoTheme {
            val proxima = ReservaModel("proxima", "vs", "pista", Fechas.hoy().plusDays(1).toString(), 9, EstadoReserva.CONFIRMADA, Fechas.semana(Fechas.hoy()))
            val estado = AppUiState(usuario = usuario, datos = datos.copy(reservas = listOf(proxima)))
            val nav = rememberNavController()
            AppScaffold(nav, estado, false, false, SnackbarHostState()) {
                CadeteScreen(estado, {}, {}, {}, { eventoId = it }, {})
            }
        } }
        compose.onNodeWithText("Campeonato interescuelas de atletismo").performScrollTo().performClick()
        assertEquals("e2", eventoId)
        compose.onNodeWithText("Tienes 4 de 5 tokens disponibles esta semana").performScrollTo()
        captura("inicio-eventos")
    }
    @Test fun reportesMuestranDatosFiltradosYGraficos() {
        val r = ReservaModel("r", "vs", "pista", Fechas.hoy().toString(), 9, EstadoReserva.CONFIRMADA, Fechas.semana(Fechas.hoy()))
        compose.setContent { AplicacinEjercitoTheme { Surface { ReportesScreen(datos.copy(reservas = listOf(r, r.copy(id = "r2", usuarioId = "dm", canchaId = "estadio", estado = EstadoReserva.PENDIENTE), r.copy(id = "r3", usuarioId = "ml", canchaId = "tenis"))), ReporteFiltros(), {}) } } }
        compose.onNodeWithText("Distribución por estado").performScrollTo().assertIsDisplayed()
        captura("reportes")
        compose.onNodeWithText("Instalaciones con más solicitudes").performScrollTo().assertIsDisplayed()
        captura("reportes-instalaciones")
    }
    @Test fun administradorSeleccionaBloquesIndividuales() {
        compose.setContent { AplicacinEjercitoTheme { Surface {
            var formulario by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(CanchaFormulario(nombre = "Cancha de Tenis N.° 1", tipo = "Cancha de tenis")) }
            EditarCanchaScreen(formulario, AccionUiState(), { cambio -> formulario = cambio(formulario) }, {})
        } } }
        compose.onNodeWithText("11:00 – 12:00").performScrollTo().performClick().assertIsNotSelected()
        compose.onNodeWithText("17:00 – 18:00").assertIsSelected()
        captura("horarios-instalacion")
    }
    @Test fun instalacionSePuedeFiltrarPorEstado() {
        val prueba = datos.copy(canchas = listOf(datos.canchas.first(), datos.canchas[1].copy(estado = EstadoCancha.MANTENIMIENTO)))
        compose.setContent { AplicacinEjercitoTheme { Surface { InstalacionesScreen(prueba, {}, {}) } } }
        compose.onNodeWithText("Todos").performClick()
        val opciones = compose.onAllNodesWithText("Mantenimiento")
        opciones[opciones.fetchSemanticsNodes().lastIndex].performClick()
        compose.onNodeWithText("Pista Atlética").assertDoesNotExist()
        compose.onNodeWithText("Sala de Musculación").assertExists()
    }

    @Test fun climaMuestraTemperaturasLluviaYFuenteEnInicio() {
        val hoy = Fechas.hoy()
        val datosClima = PronosticoClima(24.5, 2, 12.0, hoy.atTime(12, 0),
            listOf(DiaClima(hoy, 2, 12.0, 26.0, 0), DiaClima(hoy.plusDays(1), 61, 13.0, 20.0, 80),
                DiaClima(hoy.plusDays(2), 3, null, null, null)), System.currentTimeMillis())
        var actualizaciones = 0
        compose.setContent { AplicacinEjercitoTheme { Surface { Pagina {
            TarjetaClima(ClimaUiState(pronostico = datosClima)) { actualizaciones++ }
        } } } }
        compose.onNodeWithText("Clima en Santiago").assertExists()
        compose.onNodeWithText("Lluvia 0%").assertDoesNotExist()
        captura("clima-compacto")
        compose.onNodeWithText("Ver pronóstico").performClick()
        compose.onNodeWithText("Lluvia 0%").assertExists()
        compose.onNodeWithText("Lluvia 80%").assertExists()
        compose.onNodeWithText("Lluvia sin dato").assertExists()
        compose.onNodeWithText("Datos: Open-Meteo").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Actualizar clima").performScrollTo().performClick()
        assertEquals(1, actualizaciones)
        captura("clima-inicio")
    }
    @Test fun climaConErrorConservaDatosYMuestraReintento() {
        val clima = PronosticoClima(20.0, 0, null, Fechas.hoy().atTime(10, 0), emptyList(), 1L)
        var reintentos = 0
        compose.setContent { AplicacinEjercitoTheme { Surface { Pagina {
            TarjetaClima(ClimaUiState(pronostico = clima, error = "Sin conexión a internet.")) { reintentos++ }
        } } } }
        compose.onNodeWithText("20,0 °C · Despejado").assertExists()
        compose.onNodeWithText("Se muestran los últimos datos recibidos.").assertExists()
        compose.onNodeWithText("Reintentar clima").performScrollTo().performClick()
        assertEquals(1, reintentos)
        captura("clima-error")
    }
}
