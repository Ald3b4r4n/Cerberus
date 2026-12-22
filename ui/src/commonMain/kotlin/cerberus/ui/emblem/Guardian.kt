package cerberus.ui.emblem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import cerberus.ui.theme.Cerberus

/** Cada cabeça vigia uma parte: acordada quando a camada está ativa, dormindo quando não está. */
data class Watch(val left: Boolean, val center: Boolean, val right: Boolean) {
    val awake: Int get() = listOf(left, center, right).count { it }
}

enum class Mood { CALM, SCANNING, ALARM }

private class EmblemShapes {
    private fun parse(d: String) = PathParser().parsePathString(d).toPath().apply { fillType = PathFillType.EvenOdd }
    val left = parse(EmblemPaths.LEFT_HEAD)
    val center = parse(EmblemPaths.CENTER_HEAD)
    val right = parse(EmblemPaths.RIGHT_HEAD)
    val body = parse(EmblemPaths.BODY)
    val leftEye = parse(EmblemPaths.LEFT_EYE)
    val centerEyes = parse(EmblemPaths.CENTER_EYES)
    val rightEye = parse(EmblemPaths.RIGHT_EYE)
}

const val EMBLEM_RATIO = EmblemPaths.WIDTH / EmblemPaths.HEIGHT

@Composable
fun Guardian(watch: Watch, mood: Mood, description: String, modifier: Modifier = Modifier) {
    val shapes = remember { EmblemShapes() }
    val c = Cerberus.colors
    val awakeColor = if (mood == Mood.ALARM) c.dangerFill else c.accent
    val eyeColor = c.eye

    @Composable
    fun head(awake: Boolean) = animateColorAsState(if (awake) awakeColor else c.asleep, tween(500))

    @Composable
    fun eyes(awake: Boolean) = animateFloatAsState(if (awake) 1f else 0f, tween(500, easing = FastOutSlowInEasing))

    val left by head(watch.left)
    val center by head(watch.center)
    val right by head(watch.right)
    val body by head(watch.awake > 0)
    val leftEye by eyes(watch.left)
    val centerEyes by eyes(watch.center)
    val rightEye by eyes(watch.right)

    // Durante a análise os olhares se revezam; no alarme, piscam juntos.
    val moving = mood != Mood.CALM
    val phase = if (moving) {
        rememberInfiniteTransition().animateFloat(
            0f, 1f,
            infiniteRepeatable(tween(if (mood == Mood.SCANNING) 2400 else 1100, easing = LinearEasing), RepeatMode.Restart),
        )
    } else null

    Canvas(modifier.aspectRatio(EMBLEM_RATIO).semantics { contentDescription = description }) {
        val k = size.width / EmblemPaths.WIDTH
        scale(k, k, pivot = Offset.Zero) {
            drawPath(shapes.body, body)
            drawPath(shapes.left, left)
            drawPath(shapes.right, right)
            drawPath(shapes.center, center)
            fun glow(turn: Int): Float = when (mood) {
                Mood.CALM -> 1f
                Mood.SCANNING -> {
                    val d = ((phase!!.value * 3f - turn + 3f) % 3f)
                    if (d < 1f) 1f else 0.28f
                }
                Mood.ALARM -> 0.45f + 0.55f * kotlin.math.abs(1f - 2f * phase!!.value)
            }
            drawEyes(shapes.leftEye, eyeColor, leftEye * glow(0))
            drawEyes(shapes.centerEyes, eyeColor, centerEyes * glow(1))
            drawEyes(shapes.rightEye, eyeColor, rightEye * glow(2))
        }
    }
}

private fun DrawScope.drawEyes(path: Path, color: Color, strength: Float) {
    if (strength <= 0.01f) return
    drawPath(path, color, alpha = strength.coerceIn(0f, 1f))
}

/** Emblema pequeno e estático, para cabeçalhos. */
@Composable
fun EmblemMark(modifier: Modifier = Modifier, color: Color = Cerberus.colors.accent) {
    val shapes = remember { EmblemShapes() }
    Canvas(modifier.aspectRatio(EMBLEM_RATIO)) {
        val k = size.width / EmblemPaths.WIDTH
        scale(k, k, pivot = Offset.Zero) {
            listOf(shapes.body, shapes.left, shapes.right, shapes.center).forEach { drawPath(it, color) }
        }
    }
}
