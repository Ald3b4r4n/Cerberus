package cerberus.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Ícones do Cerberus: traço único de 1,75 em grade de 24, com cantos retos como incisões. */
enum class Glyph(private vararg val paths: String) {
    GUARD("M12 21 L4.5 15.5 V5 L12 3 L19.5 5 V15.5 Z", "M8.5 11.5 L11 14 L15.5 9"),
    SCAN("M10.5 4 A6.5 6.5 0 1 1 10.5 17 A6.5 6.5 0 1 1 10.5 4", "M15.3 15.3 L20.5 20.5"),
    /** Ânfora: o que é perigoso fica lacrado dentro dela. */
    AMPHORA("M9 3.5 H15", "M10 3.5 V8 C7 9.5 6 12 7 15 C8 18 10 19.5 10 21 H14 C14 19.5 16 18 17 15 C18 12 17 9.5 14 8 V3.5", "M10 5.5 H7 V9.5", "M14 5.5 H17 V9.5"),
    /** Portão: a passagem que o cão vigia. */
    GATE("M4 21 V8 L12 3 L20 8 V21", "M4 21 H20", "M8.5 21 V11 H15.5 V21", "M12 11 V21"),
    POWER("M12 3.5 V11.5", "M7.2 6.6 A8 8 0 1 0 16.8 6.6"),
    ENGINE("M4 6 H20", "M4 12 H20", "M4 18 H20", "M8 4 V8", "M15 10 V14", "M10 16 V20"),
    SETTINGS("M12 8.7 A3.3 3.3 0 1 1 12 15.3 A3.3 3.3 0 1 1 12 8.7", "M12 3 V5.5", "M12 18.5 V21", "M3 12 H5.5", "M18.5 12 H21", "M5.6 5.6 L7.4 7.4", "M16.6 16.6 L18.4 18.4", "M18.4 5.6 L16.6 7.4", "M7.4 16.6 L5.6 18.4"),
    FOLDER("M3.5 19 V5.5 H9.5 L11.5 8 H20.5 V19 Z"),
    FILE("M6 3.5 H14 L18.5 8 V20.5 H6 Z", "M14 3.5 V8 H18.5"),
    APPS("M4 4 H10 V10 H4 Z", "M14 4 H20 V10 H14 Z", "M4 14 H10 V20 H4 Z", "M14 14 H20 V20 H14 Z"),
    CHECK("M5 12.5 L10 17.5 L19.5 7"),
    ALERT("M12 3.5 L21.5 20 H2.5 Z", "M12 9.5 V14", "M12 16.6 V17.2"),
    CLOSE("M6 6 L18 18", "M18 6 L6 18"),
    TRASH("M4 6.5 H20", "M9 6.5 V4 H15 V6.5", "M6.5 6.5 L7.5 20.5 H16.5 L17.5 6.5", "M10.3 10.5 V16.5", "M13.7 10.5 V16.5"),
    RESTORE("M4.5 5 V10 H9.5", "M4.8 10 A8 8 0 1 1 4.2 14"),
    REFRESH("M20 5 V10 H15", "M19.5 10 A8 8 0 1 0 20 13.5"),
    DOWNLOAD("M12 4 V15", "M7 10.5 L12 15.5 L17 10.5", "M4.5 20 H19.5"),
    STOP("M6.5 6.5 H17.5 V17.5 H6.5 Z"),
    CHEVRON("M9 5.5 L15.5 12 L9 18.5"),
    BACK("M15 5.5 L8.5 12 L15 18.5"),
    BLOCK("M12 3.5 A8.5 8.5 0 1 1 12 20.5 A8.5 8.5 0 1 1 12 3.5", "M6.2 6.2 L17.8 17.8"),
    INFO("M12 3.5 A8.5 8.5 0 1 1 12 20.5 A8.5 8.5 0 1 1 12 3.5", "M12 11 V16.5", "M12 7.6 V8.2"),
    PHONE("M7 3.5 H17 V20.5 H7 Z", "M11 17.5 H13"),
    COMPUTER("M3.5 4.5 H20.5 V16 H3.5 Z", "M12 16 V20", "M8 20 H16"),
    GLOBE("M12 3.5 A8.5 8.5 0 1 1 12 20.5 A8.5 8.5 0 1 1 12 3.5", "M3.8 12 H20.2", "M12 3.8 C7.5 8.5 7.5 15.5 12 20.2", "M12 3.8 C16.5 8.5 16.5 15.5 12 20.2"),
    CODE("M8.5 6.5 L3 12 L8.5 17.5", "M15.5 6.5 L21 12 L15.5 17.5"),
    BRIEFCASE("M3.5 8 H20.5 V19.5 H3.5 Z", "M9 8 V4.5 H15 V8", "M3.5 13 H20.5"),
    EXTERNAL("M10 5 H19 V14", "M19 5 L6 18"),
    ;

    val vector: ImageVector by lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(
                    PathParser().parsePathString(it).toNodes(),
                    stroke = SolidColor(Color.Black), strokeLineWidth = 1.75f,
                    strokeLineCap = StrokeCap.Square, strokeLineJoin = StrokeJoin.Miter,
                )
            }
        }.build()
    }
}

@Composable
fun Glyph(glyph: Glyph, modifier: Modifier = Modifier, size: Dp = 20.dp, tint: Color = LocalContentColor.current, description: String? = null) =
    Icon(glyph.vector, description, modifier.size(size), tint)
