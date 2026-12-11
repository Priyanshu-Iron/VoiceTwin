package com.voicetwin.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Top-bar back arrow, drawn (no icon library), announced as "Back". */
@Composable
fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = "Back" }) {
        Canvas(Modifier.size(22.dp)) {
            val w = 2.dp.toPx()
            val y = size.height / 2
            drawLine(Twin.Paper, Offset(size.width * 0.15f, y), Offset(size.width * 0.9f, y), w, StrokeCap.Round)
            drawLine(Twin.Paper, Offset(size.width * 0.15f, y), Offset(size.width * 0.48f, size.height * 0.18f), w, StrokeCap.Round)
            drawLine(Twin.Paper, Offset(size.width * 0.15f, y), Offset(size.width * 0.48f, size.height * 0.82f), w, StrokeCap.Round)
        }
    }
}
