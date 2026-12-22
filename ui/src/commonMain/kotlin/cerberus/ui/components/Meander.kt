package cerberus.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cerberus.ui.theme.Cerberus

/** Barra de andamento em forma de grega: o desenho vai sendo preenchido. `null` = total ainda desconhecido. */
@Composable
fun MeanderProgress(fraction: Float?, modifier: Modifier = Modifier, step: Dp = 5.dp, color: Color = Cerberus.colors.accent) {
    val track = Cerberus.colors.outline
    val shown by animateFloatAsState(fraction ?: 0f, tween(350))
    val sweep = if (fraction == null) {
        rememberInfiniteTransition().animateFloat(-0.3f, 1f, infiniteRepeatable(tween(1700, easing = LinearEasing)))
    } else null
    val info = if (fraction == null) ProgressBarRangeInfo.Indeterminate else ProgressBarRangeInfo(fraction, 0f..1f)
    Canvas(modifier.fillMaxWidth().height(step * 3 + step / 2).semantics { progressBarRangeInfo = info }) {
        val path = meander(step.toPx())
        val stroke = Stroke(step.toPx() / 2, cap = StrokeCap.Square, join = StrokeJoin.Miter)
        drawPath(path, track, style = stroke)
        val from = sweep?.let { size.width * it.value } ?: 0f
        val to = sweep?.let { size.width * (it.value + 0.3f) } ?: (size.width * shown)
        clipRect(left = from.coerceAtLeast(0f), right = to.coerceIn(0f, size.width)) { drawPath(path, color, style = stroke) }
    }
}

/** Faixa de grega como ornamento, sem papel de andamento. */
@Composable
fun MeanderBand(modifier: Modifier = Modifier, step: Dp = 5.dp, color: Color = Cerberus.colors.accent) =
    Canvas(modifier.fillMaxWidth().height(step * 3 + step / 2)) {
        drawPath(meander(step.toPx()), color, style = Stroke(step.toPx() / 2, cap = StrokeCap.Square, join = StrokeJoin.Miter))
    }

private fun DrawScope.meander(g: Float): Path = Path().apply {
    val inset = g / 4
    val period = g * 3
    val count = ((size.width - inset * 2) / period).toInt()
    // Centraliza para as pontas ficarem iguais dos dois lados.
    val x0 = (size.width - count * period + g) / 2
    fun y(row: Int) = inset + row * g
    for (i in 0 until count) {
        val x = x0 + i * period
        moveTo(x, y(3)); lineTo(x, y(0)); lineTo(x + 2 * g, y(0)); lineTo(x + 2 * g, y(2)); lineTo(x + g, y(2)); lineTo(x + g, y(1))
    }
    moveTo(x0, y(3)); lineTo(x0 + count * period - g, y(3))
}
