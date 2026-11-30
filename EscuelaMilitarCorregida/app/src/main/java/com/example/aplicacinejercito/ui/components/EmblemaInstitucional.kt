package com.example.aplicacinejercito.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.aplicacinejercito.R

@Composable
fun EmblemaInstitucional(tinte: Color) {
    // El recurso original tiene fondo negro. El filtro nativo lo hace transparente
    // y muestra la torre y el águila en el color del encabezado, sin alterar el archivo.
    val filtro = remember(tinte) {
        ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
            0f, 0f, 0f, 0f, tinte.red * 255f,
            0f, 0f, 0f, 0f, tinte.green * 255f,
            0f, 0f, 0f, 0f, tinte.blue * 255f,
            1.25f, 0f, 0f, 0f, 0f
        )))
    }
    Image(painterResource(R.drawable.emblema_escuela_militar), "Escuela Militar",
        modifier = Modifier.size(64.dp), colorFilter = filtro)
}
