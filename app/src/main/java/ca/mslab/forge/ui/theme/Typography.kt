@file:OptIn(ExperimentalTextApi::class)

package ca.mslab.forge.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import ca.mslab.forge.R

private fun variableFont(res: Int, vararg weights: Int): FontFamily = FontFamily(
    weights.map { w ->
        Font(res, weight = FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    },
)

private val SoraFamily = FontFamily(
    Font(R.font.sora_regular, FontWeight.W400),
    Font(R.font.sora_regular, FontWeight.W500),
    Font(R.font.sora_semibold, FontWeight(560)),
    Font(R.font.sora_semibold, FontWeight.W600),
    Font(R.font.sora_bold, FontWeight(650)),
    Font(R.font.sora_bold, FontWeight.W700),
    Font(R.font.sora_extrabold, FontWeight.W800),
)
private val SpaceGroteskFamily = variableFont(R.font.space_grotesk, 400, 500, 560, 650, 700)
private val SourceSansFamily = variableFont(R.font.source_sans_3, 400, 500, 560, 650, 700)
private val DmSansFamily = variableFont(R.font.dm_sans, 400, 500, 560, 650, 700)
private val HankenFamily = FontFamily(
    Font(R.font.hanken_grotesk, FontWeight.W400),
    Font(R.font.hanken_grotesk, FontWeight.W500),
    Font(R.font.hanken_grotesk, FontWeight(560)),
    Font(R.font.hanken_grotesk, FontWeight.W600),
    Font(R.font.hanken_grotesk, FontWeight(650)),
    Font(R.font.hanken_grotesk, FontWeight.W700),
)
private val SourceSerifFamily = variableFont(R.font.source_serif_4, 400, 500, 600, 700)

/** Monospace for code, branches, commands, diffs, IDs, and telemetry. */
val ForgeCodeFont: FontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.W400),
    Font(R.font.jetbrains_mono, FontWeight.W500),
    Font(R.font.jetbrains_mono, FontWeight.W600),
)

/** Text size in percent (90–120% in 2% steps), layered on top of Android's font scale. */
@JvmInline
value class ForgeTextSize(val percent: Int) {
    val scale: Float get() = percent / 100f
    val label: String get() = "$percent%"

    companion object {
        const val MIN = 90
        const val MAX = 120
        const val STEP = 2
        val Default = ForgeTextSize(100)

        fun of(saved: Int): ForgeTextSize = ForgeTextSize(saved.coerceIn(MIN, MAX))
    }
}

/** Typeface selection; Sora is Forge Aura's unified geometric architectural default. */
enum class ForgeBodyFace(val label: String, val detail: String, internal val optical: Float) {
    Sora("Sora", "Unified geometric architectural voice everywhere", 0.96f),
    SourceSans("Source Sans 3", "Calm, narrow, very readable at length", 1.04f),
    DmSans("DM Sans", "Rounder and friendlier, a touch wider", 1.0f),
    SpaceGrotesk("Space Grotesk", "Editorial tech display character throughout", 1.0f),
    Hanken("Hanken Grotesk", "Classic Forge neutral grotesk", 1.0f),
    SourceSerif("Source Serif 4", "Book-style serif for labels and long replies", 1.03f),
    System("System sans", "The familiar Android sans serif", 1.0f);

    internal val family: FontFamily get() = when (this) {
        Sora -> SoraFamily
        SourceSans -> SourceSansFamily
        DmSans -> DmSansFamily
        SpaceGrotesk -> SpaceGroteskFamily
        Hanken -> HankenFamily
        SourceSerif -> SourceSerifFamily
        System -> FontFamily.SansSerif
    }

    companion object {
        fun of(saved: String?): ForgeBodyFace =
            entries.firstOrNull { it.name.equals(saved, ignoreCase = true) || it.label.equals(saved, ignoreCase = true) } ?: Sora
    }
}

/** List row density; both keep full 48 dp touch targets. */
enum class ForgeDensity(val label: String, val rowVerticalPadding: Dp) {
    Comfortable("Comfortable", 11.dp),
    Compact("Compact", 7.dp);

    companion object {
        fun of(saved: String?): ForgeDensity =
            entries.firstOrNull { it.name.equals(saved, ignoreCase = true) } ?: Comfortable
    }
}

private fun TextStyle.scaled(k: Float): TextStyle =
    if (k == 1f) this else copy(fontSize = fontSize * k, lineHeight = lineHeight * k)

internal fun forgeReplyStyle(body: TextStyle, face: ForgeBodyFace, serif: Boolean, replySize: ForgeTextSize): TextStyle =
    (if (serif) body.copy(
        fontFamily = SourceSerifFamily,
        letterSpacing = 0.em,
        fontSize = body.fontSize * (1.03f / face.optical),
        lineHeight = body.lineHeight * 1.04f,
    ) else body.copy(lineHeight = body.lineHeight * 1.04f)).scaled(replySize.scale)

internal fun forgeTypographyFor(face: ForgeBodyFace, scale: Float = 1f): Typography {
    val display = if (face == ForgeBodyFace.Sora) SoraFamily else SpaceGroteskFamily
    val body = face.family
    val o = face.optical
    val medium = FontWeight(560)
    val strong = FontWeight(650)
    fun head(size: Double, line: Double, track: Double) = TextStyle(
        fontFamily = display, fontWeight = strong,
        fontSize = (size * scale).sp, lineHeight = (line * scale).sp, letterSpacing = track.em,
    )
    fun text(size: Double, line: Double, weight: FontWeight = FontWeight.W400, track: Double = 0.0) = TextStyle(
        fontFamily = body, fontWeight = weight,
        fontSize = (size * o * scale).sp, lineHeight = (line * o * scale).sp, letterSpacing = track.em,
    )
    return Typography(
        displayLarge = head(42.0, 48.0, -0.025),
        displayMedium = head(38.0, 44.0, -0.02),
        displaySmall = head(34.0, 40.0, -0.02),
        headlineLarge = head(30.0, 36.0, -0.02),
        headlineMedium = head(26.0, 32.0, -0.015),
        headlineSmall = head(22.0, 28.0, -0.01),
        titleLarge = head(20.0, 26.0, -0.01),
        titleMedium = text(16.5, 22.0, strong),
        titleSmall = text(15.0, 20.5, medium),
        bodyLarge = text(16.0, 24.0),
        bodyMedium = text(14.5, 21.0),
        bodySmall = text(13.5, 19.0),
        labelLarge = text(14.0, 19.5, medium),
        labelMedium = text(12.5, 17.0, medium, 0.01),
        labelSmall = text(11.5, 15.0, medium, 0.04),
    )
}

@Immutable
data class ForgeMonoTypography(
    val code: TextStyle = TextStyle(fontFamily = ForgeCodeFont, fontWeight = FontWeight.W400, fontSize = 13.sp, lineHeight = 19.5.sp),
    val meta: TextStyle = TextStyle(fontFamily = ForgeCodeFont, fontWeight = FontWeight.W500, fontSize = 11.5.sp, lineHeight = 15.5.sp),
    val chip: TextStyle = TextStyle(fontFamily = ForgeCodeFont, fontWeight = FontWeight.W500, fontSize = 12.sp, lineHeight = 16.sp),
) {
    fun scaled(k: Float): ForgeMonoTypography = if (k == 1f) this else ForgeMonoTypography(code.scaled(k), meta.scaled(k), chip.scaled(k))
}
