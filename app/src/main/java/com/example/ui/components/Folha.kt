package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R

/** Fotos da folha da Prefeitura que vêm dentro do app. */
fun folhaRecurso(nome: String): Int? = when (nome.trim()) {
    "folha_0091_mapa" -> R.drawable.folha_0091_mapa
    "folha_0091_ficha" -> R.drawable.folha_0091_ficha
    "folha_0033_mapa" -> R.drawable.folha_0033_mapa
    "folha_0033_ficha" -> R.drawable.folha_0033_ficha
    else -> null
}

fun folhasDoSetor(folhas: String): List<Int> = folhas.split(",").mapNotNull { folhaRecurso(it) }

/** Mostra a folha em tela cheia, com zoom de pinça. */
@Composable
fun FolhaDialog(recurso: Int, onFechar: () -> Unit) {
    var escala by remember { mutableFloatStateOf(1f) }
    var desloc by remember { mutableStateOf(Offset.Zero) }
    val estado = rememberTransformableState { zoom, pan, _ ->
        escala = (escala * zoom).coerceIn(1f, 6f)
        desloc += pan
    }
    Dialog(onDismissRequest = onFechar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            Image(
                painter = painterResource(recurso),
                contentDescription = "Folha do setor",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = escala, scaleY = escala, translationX = desloc.x, translationY = desloc.y)
                    .transformable(estado)
            )
            FilledIconButton(
                onClick = onFechar,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .size(52.dp)
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Fechar")
            }
            Text(
                "Use dois dedos para ampliar",
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(24.dp)
            )
        }
    }
}
