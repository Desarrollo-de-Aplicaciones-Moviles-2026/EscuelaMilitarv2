package com.example.aplicacinejercito.ui

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.aplicacinejercito.data.DatosDemostracion
import com.example.aplicacinejercito.model.DatosApp
import com.example.aplicacinejercito.model.EstadoReserva
import com.example.aplicacinejercito.model.Fechas
import com.example.aplicacinejercito.model.RechazoFormulario
import com.example.aplicacinejercito.model.ReservaModel
import com.example.aplicacinejercito.model.SolicitudesUiState
import com.example.aplicacinejercito.ui.components.ContenidoRechazo
import com.example.aplicacinejercito.ui.screens.SolicitudesScreen
import com.example.aplicacinejercito.ui.theme.AplicacinEjercitoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Pruebas de interfaz de la bandeja de solicitudes del administrador. Corren en un emulador o teléfono. */
@RunWith(AndroidJUnit4::class)
class SolicitudesScreenTest {
    @get:Rule val compose = createComposeRule()

    private val semana = Fechas.semana(Fechas.hoy())
    private val dia = Fechas.hoy().plusDays(3).toString()
    private val datos = DatosApp(
        usuarios = DatosDemostracion.usuarios,
        canchas = DatosDemostracion.canchas,
        reservas = listOf(
            ReservaModel("s1", "dm", "estadio", dia, 10, EstadoReserva.PENDIENTE, semana),
            ReservaModel("s2", "vs", "tenis", dia, 17, EstadoReserva.PENDIENTE, semana),
            ReservaModel("s3", "ml", "tenis", dia, 9, EstadoReserva.PENDIENTE, semana),
            ReservaModel("s4", "vs", "estadio", dia, 15, EstadoReserva.CONFIRMADA, semana)
        )
    )

    private var aprobarLlamado = 0

    private fun mostrarPantalla() {
        compose.setContent {
            AplicacinEjercitoTheme {
                Surface {
                    var filtros by remember { mutableStateOf(SolicitudesUiState()) }
                    SolicitudesScreen(
                        datos = datos,
                        filtros = filtros,
                        cargando = false,
                        cambiar = { cambio -> filtros = cambio(filtros) },
                        aprobar = { aprobarLlamado++ },
                        abrirRechazo = { filtros = filtros.copy(rechazo = RechazoFormulario()) },
                        cambiarRechazo = { cambio -> filtros = filtros.copy(rechazo = filtros.rechazo?.let(cambio)) },
                        cerrarRechazo = { filtros = filtros.copy(rechazo = null) },
                        confirmarRechazo = { filtros = filtros.copy(rechazo = null) }
                    )
                }
            }
        }
    }

    @Test
    fun muestraPestanasGradosYContadores() {
        mostrarPantalla()
        compose.onNodeWithText("Por revisar (3)").assertExists()
        compose.onNodeWithText("Procesadas (1)").assertExists()
        compose.onNodeWithText("Todos (3)").assertExists()
        compose.onNodeWithText("Tenientes (1)").assertExists()
        compose.onNodeWithText("Cabos (1)").assertExists()
        compose.onNodeWithText("Cadetes (1)").assertExists()
    }

    @Test
    fun tocarLaTarjetaSeleccionaLaSolicitud() {
        mostrarPantalla()
        compose.onNodeWithText("0 seleccionadas").assertExists()
        compose.onNodeWithText("Estadio").performClick()
        compose.onNodeWithText("1 seleccionadas").assertExists()
    }

    @Test
    fun seleccionarTodasYAprobarEnviaLaAccion() {
        mostrarPantalla()
        compose.onNodeWithText("Seleccionar todas").performClick()
        compose.onNodeWithText("3 seleccionadas").assertExists()
        compose.onNodeWithText("Aprobar").assertIsEnabled().performClick()
        assertEquals(1, aprobarLlamado)
    }

    @Test
    fun laPestanaProcesadasNoMuestraAcciones() {
        mostrarPantalla()
        compose.onNodeWithText("Procesadas (1)").performClick()
        compose.onNodeWithText("Aprobar").assertDoesNotExist()
        compose.onNodeWithText("Rechazar").assertDoesNotExist()
    }

    @Test
    fun rechazarAbreElMenuDeMotivo() {
        mostrarPantalla()
        compose.onNodeWithText("Estadio").performClick()
        compose.onNodeWithText("Rechazar").performClick()
        compose.onNodeWithText("Rechazar 1 solicitud").assertExists()
        compose.onNodeWithText("Instalación en mantenimiento").assertExists()
    }
}

/** Pruebas del menú de motivo, sin la hoja: se renderiza el contenido directamente. */
@RunWith(AndroidJUnit4::class)
class ContenidoRechazoTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun otroMuestraElCampoDeTextoYCancelarLoCierra() {
        var cancelado = false
        compose.setContent {
            AplicacinEjercitoTheme {
                Surface {
                    var formulario by remember { mutableStateOf(RechazoFormulario()) }
                    ContenidoRechazo(
                        cantidad = 2,
                        formulario = formulario,
                        cargando = false,
                        cambiar = { cambio -> formulario = cambio(formulario) },
                        cancelar = { cancelado = true },
                        confirmar = {}
                    )
                }
            }
        }
        compose.onNodeWithText("Escribe el motivo").assertDoesNotExist()
        compose.onNodeWithText("Otro").performClick()
        compose.onNodeWithText("Escribe el motivo").assertExists()
        compose.onNodeWithText("Cancelar").performClick()
        assertTrue(cancelado)
    }
}
