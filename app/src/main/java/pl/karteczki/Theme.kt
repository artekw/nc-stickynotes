package pl.karteczki

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalTextApi::class)
private fun font(res: Int, weight: Int, style: FontStyle = FontStyle.Normal) =
    Font(res, FontWeight(weight), style, variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

private val Sans = FontFamily(
    font(R.font.dm_sans, 400), font(R.font.dm_sans, 500), font(R.font.dm_sans, 600), font(R.font.dm_sans, 700),
    font(R.font.dm_sans_italic, 400, FontStyle.Italic), font(R.font.dm_sans_italic, 700, FontStyle.Italic),
)
private val Serif = FontFamily(font(R.font.playfair, 700))

private val Type = Typography().run {
    fun TextStyle.sans() = copy(fontFamily = Sans)
    Typography(
        displaySmall = TextStyle(fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 40.sp),
        headlineSmall = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
        titleLarge = titleLarge.sans(), titleMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
        titleSmall = titleSmall.sans(), bodyLarge = TextStyle(fontFamily = Sans, fontSize = 17.sp, lineHeight = 27.sp),
        bodyMedium = TextStyle(fontFamily = Sans, fontSize = 14.sp, lineHeight = 20.sp), bodySmall = bodySmall.sans(),
        labelLarge = labelLarge.sans(), labelMedium = labelMedium.sans().copy(fontSize = 13.sp), labelSmall = labelSmall.sans(),
    )
}

private val Ink = Color(0xFF2D3142)
val Light = lightColorScheme(
    primary = Color(0xFFC4572A), onPrimary = Color.White, secondaryContainer = Color(0xFFDFE5EC), onSecondaryContainer = Ink,
    background = Color(0xFFF0F4F8), onBackground = Ink, surface = Color.White, onSurface = Ink, onSurfaceVariant = Color(0xFF4F5D75),
    surfaceVariant = Color(0xFFE3E8EE), surfaceContainerLow = Color(0xFFF0F4F8), surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
    outline = Color(0xFF788497), outlineVariant = Color(0xFFD8DEE6), inverseSurface = Ink, inverseOnSurface = Color(0xFFF5F6F8),
    inversePrimary = Color(0xFFF39A70),
)
val Dark = darkColorScheme(
    primary = Color(0xFFEF8354), onPrimary = Color(0xFF1C1D21), secondaryContainer = Color(0xFF2B2D33), onSecondaryContainer = Color(0xFFEAEAEA),
    background = Color(0xFF111214), onBackground = Color(0xFFEAEAEA), surface = Color(0xFF1C1D21), onSurface = Color(0xFFEAEAEA),
    onSurfaceVariant = Color(0xFF9CA8B8), surfaceVariant = Color(0xFF26272C), surfaceContainerLow = Color(0xFF16171A),
    surfaceContainer = Color(0xFF1C1D21), surfaceContainerHigh = Color(0xFF222328), outline = Color(0xFF6B7482), outlineVariant = Color(0xFF34353A),
    inverseSurface = Color(0xFFE4E6EB), inverseOnSurface = Color(0xFF111214), inversePrimary = Color(0xFFA8440F),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) =
    MaterialTheme(if (isSystemInDarkTheme()) Dark else Light, typography = Type, content = content)

val THEMES = listOf("" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark)

/** Motyw z ustawień podmieniamy w konfiguracji okna, więc obejmuje też paski systemowe i wybór daty. */
abstract class ThemedActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val night = when (base.getSharedPreferences("ui", Context.MODE_PRIVATE).getString("theme", "")) {
            "light" -> Configuration.UI_MODE_NIGHT_NO
            "dark" -> Configuration.UI_MODE_NIGHT_YES
            else -> return
        }
        applyOverrideConfiguration(Configuration().apply {
            fontScale = 0f // 0 = bez zmiany; inaczej zniknąłby rozmiar czcionki z ustawień telefonu
            uiMode = night
        })
    }
}

private const val LINES = -1
private const val WAVES = -2

/** Tło notatki; [id] trafia do pliku. [pattern] to ikona do powielenia albo LINES / WAVES. */
class NoteColor(val id: String, @param:StringRes val name: Int, val light: Long, val dark: Long, @param:DrawableRes val pattern: Int = 0)

val COLORS = listOf(
    NoteColor("", R.string.color_none, 0xFFFFFFFF, 0xFF1C1D21),
    NoteColor("red", R.string.color_red, 0xFFFFE8E4, 0xFF431F1D),
    NoteColor("orange", R.string.color_orange, 0xFFFFEAD6, 0xFF42270F),
    NoteColor("yellow", R.string.color_yellow, 0xFFFFF3CA, 0xFF372A08),
    NoteColor("green", R.string.color_green, 0xFFE0F7E4, 0xFF19331F),
    NoteColor("teal", R.string.color_teal, 0xFFDAF7F6, 0xFF083332),
    NoteColor("blue", R.string.color_blue, 0xFFE0F3FF, 0xFF102F47),
    NoteColor("indigo", R.string.color_indigo, 0xFFECEEFF, 0xFF27274A),
    NoteColor("purple", R.string.color_purple, 0xFFFAEAFD, 0xFF36223B),
    NoteColor("pink", R.string.color_pink, 0xFFFFE8F3, 0xFF432032),
    NoteColor("brown", R.string.color_brown, 0xFFFAEDE5, 0xFF38271E),
)
val PATTERNS = listOf(
    NoteColor("lines", R.string.pattern_lines, 0xFFE0F3FF, 0xFF102F47, LINES),
    NoteColor("waves", R.string.pattern_waves, 0xFFE0F7E4, 0xFF19331F, WAVES),
    NoteColor("travel", R.string.pattern_travel, 0xFFDAF7F6, 0xFF083332, R.drawable.ic_plane),
    NoteColor("shopping", R.string.pattern_shopping, 0xFFFFE8E4, 0xFF431F1D, R.drawable.ic_shopping_bag),
)

/** Odcienie liczone z tła i koloru tekstu, więc pasują do każdego koloru w obu motywach. */
class Tones(val bg: Color, val text: Color, val pattern: Int) {
    val muted = lerp(text, bg, 0.28f)
    val border = lerp(bg, text, 0.13f)
    val chip = lerp(bg, text, 0.06f)
    val drawing = lerp(bg, text, 0.09f)
}

@Composable
fun tones(id: String) = noteTones(id, isSystemInDarkTheme())

fun noteTones(id: String, dark: Boolean): Tones {
    val c = (COLORS + PATTERNS).find { it.id == id } ?: COLORS[0]
    return Tones(Color(if (dark) c.dark else c.light), (if (dark) Dark else Light).onSurface, c.pattern)
}

@Composable
fun Modifier.noteBackground(t: Tones, step: Dp = 60.dp): Modifier {
    val icon = if (t.pattern > 0) painterResource(t.pattern) else null
    return background(t.bg).drawBehind {
        val s = step.toPx()
        val line = 1.dp.toPx()
        if (t.pattern != 0) clipRect {
            for (row in 0..(size.height / s * 2).toInt()) {
                val y = row * s / 2
                if (icon != null) {
                    val side = s * 0.38f
                    for (col in 0..(size.width / s).toInt()) translate(col * s + if (row % 2 == 0) s * 0.1f else s * 0.6f, y + s * 0.1f) {
                        with(icon) { draw(Size(side, side), colorFilter = ColorFilter.tint(t.drawing)) }
                    }
                } else if (t.pattern == LINES) {
                    drawLine(t.drawing, Offset(0f, y), Offset(size.width, y), line)
                } else if (row % 2 == 0) {
                    val wave = Path().apply {
                        moveTo(0f, y)
                        for (col in 0..(size.width / s).toInt()) {
                            relativeQuadraticTo(s / 4, -s / 5, s / 2, 0f)
                            relativeQuadraticTo(s / 4, s / 5, s / 2, 0f)
                        }
                    }
                    drawPath(wave, t.drawing, style = Stroke(line * 2))
                }
            }
        }
    }
}

@Composable
fun Glyph(@DrawableRes res: Int, description: String?, tint: Color = MaterialTheme.colorScheme.onSurface, size: Dp = 24.dp) =
    Icon(painterResource(res), description, Modifier.size(size), tint)

@Composable
fun CheckMark(checked: Boolean, color: Color, size: Dp) {
    val shape = RoundedCornerShape(size * 0.28f)
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(size).then(if (checked) Modifier.background(accent, shape) else Modifier.border(size * 0.085f, color, shape)),
        Alignment.Center,
    ) { if (checked) Glyph(R.drawable.ic_check, null, MaterialTheme.colorScheme.onPrimary, size * 0.7f) }
}

/** Stały kolor "#" dla etykiety, wyliczany z nazwy. */
@Composable
fun labelColor(label: String): Color {
    val hue = (label.hashCode() and 0xFFFF) % 360f
    return if (isSystemInDarkTheme()) Color.hsl(hue, 0.6f, 0.72f) else Color.hsl(hue, 0.55f, 0.38f)
}
