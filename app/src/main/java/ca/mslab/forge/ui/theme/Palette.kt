package ca.mslab.forge.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Cohesive CIELAB tonal colour families (Settings › Appearance › Colour).
 * Every role derives from one tone map ([ForgeRoleMap]) with shared contrast targets
 * across all palettes in both light and dark modes.
 */
enum class ForgePalette(
    val label: String,
    val tagline: String,
    internal val neutralHue: Double,
    internal val neutralChroma: Double,
    internal val accentHue: Double,
    internal val accentChroma: Double,
    internal val secondHue: Double,
    internal val secondChroma: Double,
) {
    Solstice("Solstice", "Volcanic charcoal & antique bronze", 58.0, 3.2, 52.0, 38.0, 56.0, 10.0),
    Obsidian("Obsidian", "Matte gallery carbon & brushed silver", 240.0, 1.0, 0.0, 0.0, 240.0, 1.5),
    Nocturne("Nocturne", "Smoky midnight slate & muted sapphire", 262.0, 4.5, 266.0, 28.0, 262.0, 10.0),
    Sage("Sage", "Mineral pine-slate & calm celadon", 164.0, 3.8, 166.0, 26.0, 164.0, 9.0),
    Iris("Iris", "Violet ink & lilac", 304.0, 5.0, 307.0, 43.0, 280.0, 15.0),
    Lagoon("Lagoon", "Deep teal & sea glass", 213.0, 5.0, 208.0, 35.0, 180.0, 13.0),
    Rose("Rose", "Plum & dusty pink", 345.0, 4.5, 355.0, 38.0, 328.0, 14.0),
    Honey("Honey", "Warm clay & golden ochre", 87.0, 5.0, 88.0, 49.0, 65.0, 15.0);

    companion object {
        fun of(value: String?): ForgePalette = when (value?.lowercase()) {
            "solstice", "ember" -> Solstice
            "obsidian", "graphite" -> Obsidian
            "nocturne", "ink" -> Nocturne
            "sage" -> Sage
            else -> entries.firstOrNull {
                it.name.equals(value, ignoreCase = true) || it.label.equals(value, ignoreCase = true)
            } ?: Solstice
        }
    }
}

/** Semantic status colors used by state pills, git stats, diffs, and rich output. */
@Immutable
data class ForgeStatusColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val info: Color,
    val infoContainer: Color,
    val neutral: Color,
    val neutralContainer: Color,
    val failed: Color,
    val failedContainer: Color,
    val diffAdded: Color,
    val diffRemoved: Color,
    val diffHunk: Color,
)

/** Surfaces specific to the conversation transcript and chrome frame. */
@Immutable
data class ForgeTranscriptColors(
    val codeBackground: Color,
    val codeText: Color,
    val userBubble: Color,
    val onUserBubble: Color,
    val rule: Color,
    val reply: Color,
    val chrome: Color,
)

/** Pure-Kotlin CIE LCh(ab) tonal helper (D65) with sRGB chroma gamut clipping and WCAG contrast math. */
object ForgeTones {
    fun lch(l: Double, c: Double, h: Double): Long {
        toRgb(l, c, h)?.let { return it }
        var lo = 0.0
        var hi = c
        var best = toRgb(l, 0.0, h)!!
        repeat(18) {
            val mid = (lo + hi) / 2
            val rgb = toRgb(l, mid, h)
            if (rgb != null) { best = rgb; lo = mid } else hi = mid
        }
        return best
    }

    private fun toRgb(l: Double, c: Double, h: Double): Long? {
        val a = c * cos(Math.toRadians(h))
        val b = c * sin(Math.toRadians(h))
        val fy = (l + 16) / 116
        val fx = fy + a / 500
        val fz = fy - b / 200
        fun inv(t: Double) = if (t.pow(3) > 0.008856) t.pow(3) else (116 * t - 16) / 903.3
        val x = 0.95047 * inv(fx)
        val y = if (l > 8.0) fy.pow(3) else l / 903.3
        val z = 1.08883 * inv(fz)
        val r = 3.2404542 * x - 1.5371385 * y - 0.4985314 * z
        val g = -0.9692660 * x + 1.8760108 * y + 0.0415560 * z
        val bl = 0.0556434 * x - 0.2040259 * y + 1.0572252 * z
        val eps = 1e-4
        if (listOf(r, g, bl).any { it < -eps || it > 1 + eps }) return null
        fun gamma(v: Double): Int {
            val u = v.coerceIn(0.0, 1.0)
            val s = if (u <= 0.0031308) 12.92 * u else 1.055 * u.pow(1 / 2.4) - 0.055
            return (s * 255 + 0.5).toInt().coerceIn(0, 255)
        }
        return 0xFF000000L or (gamma(r).toLong() shl 16) or (gamma(g).toLong() shl 8) or gamma(bl).toLong()
    }

    fun luminance(argb: Long): Double {
        fun lin(c: Long): Double {
            val v = c / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin((argb shr 16) and 0xFF) +
            0.7152 * lin((argb shr 8) and 0xFF) +
            0.0722 * lin(argb and 0xFF)
    }

    fun contrast(a: Long, b: Long): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }
}

data class ForgeRoles(
    val surface: Long,
    val surfaceLowest: Long,
    val surfaceLow: Long,
    val surfaceContainer: Long,
    val surfaceHigh: Long,
    val surfaceHighest: Long,
    val onSurface: Long,
    val onSurfaceVariant: Long,
    val outline: Long,
    val outlineVariant: Long,
    val primary: Long,
    val onPrimary: Long,
    val primaryContainer: Long,
    val onPrimaryContainer: Long,
    val secondaryContainer: Long,
    val onSecondaryContainer: Long,
    val tertiary: Long,
    val onTertiary: Long,
    val tertiaryContainer: Long,
    val onTertiaryContainer: Long,
    val inverseSurface: Long,
    val inverseOnSurface: Long,
    val info: Long,
    val infoContainer: Long,
    val warning: Long,
    val warningContainer: Long,
    val success: Long,
    val successContainer: Long,
    val failed: Long,
    val failedContainer: Long,
    val neutral: Long,
    val neutralContainer: Long,
    val reply: Long,
    val chrome: Long,
    val dark: Boolean,
)

object ForgeRoleMap {
    fun roles(f: ForgePalette, dark: Boolean): ForgeRoles {
        val n = { t: Double -> ForgeTones.lch(t, f.neutralChroma, f.neutralHue) }
        val nv = { t: Double -> ForgeTones.lch(t, f.neutralChroma * 1.8, f.neutralHue) }
        val mono = f == ForgePalette.Obsidian
        val a = { t: Double -> if (mono) n(t) else ForgeTones.lch(t, f.accentChroma, f.accentHue) }
        val s = { t: Double -> ForgeTones.lch(t, f.secondChroma, f.secondHue) }
        val third = { t: Double, c: Double -> ForgeTones.lch(t, c, 165.0) }
        fun status(h: Double, c: Double) =
            if (dark) ForgeTones.lch(80.0, c, h) to ForgeTones.lch(24.0, c * 0.45, h)
            else ForgeTones.lch(38.0, c, h) to ForgeTones.lch(92.0, c * 0.35, h)
        val (info, infoC) = status(258.0, 42.0)
        val (warn, warnC) = if (dark) ForgeTones.lch(80.0, 54.0, 78.0) to ForgeTones.lch(24.0, 22.0, 78.0)
        else ForgeTones.lch(38.0, 54.0, 78.0) to ForgeTones.lch(92.0, 20.0, 78.0)
        val (ok, okC) = status(148.0, 40.0)
        val (bad, badC) = status(24.0, 50.0)
        return if (dark) ForgeRoles(
            surface = n(5.5), surfaceLowest = n(3.0), surfaceLow = n(8.5), surfaceContainer = n(11.0),
            surfaceHigh = n(15.0), surfaceHighest = n(19.5),
            onSurface = n(94.0), onSurfaceVariant = nv(75.0), outline = nv(55.0), outlineVariant = nv(24.0),
            primary = a(if (mono) 92.0 else 76.0), onPrimary = a(if (mono) 8.0 else 16.0),
            primaryContainer = if (mono) n(26.0) else ForgeTones.lch(26.0, f.accentChroma * 0.42, f.accentHue),
            onPrimaryContainer = a(93.0),
            secondaryContainer = s(24.0), onSecondaryContainer = s(92.0),
            tertiary = third(78.0, 28.0), onTertiary = third(14.0, 20.0),
            tertiaryContainer = third(22.0, 14.0), onTertiaryContainer = third(90.0, 20.0),
            inverseSurface = n(92.0), inverseOnSurface = n(12.0),
            info = info, infoContainer = infoC,
            warning = warn, warningContainer = warnC,
            success = ok, successContainer = okC,
            failed = bad, failedContainer = badC,
            neutral = nv(75.0), neutralContainer = n(17.0),
            reply = n(13.0), chrome = n(8.0), dark = true,
        ) else ForgeRoles(
            surface = n(98.0), surfaceLowest = n(100.0), surfaceLow = n(96.0), surfaceContainer = n(94.0),
            surfaceHigh = n(92.0), surfaceHighest = n(89.0),
            onSurface = n(12.0), onSurfaceVariant = nv(36.0), outline = nv(54.0), outlineVariant = nv(86.0),
            primary = a(if (mono) 14.0 else 42.0), onPrimary = a(100.0),
            primaryContainer = if (mono) n(88.0) else ForgeTones.lch(89.0, f.accentChroma * 0.32, f.accentHue),
            onPrimaryContainer = a(18.0),
            secondaryContainer = s(88.0), onSecondaryContainer = s(14.0),
            tertiary = third(40.0, 30.0), onTertiary = third(100.0, 0.0),
            tertiaryContainer = third(90.0, 14.0), onTertiaryContainer = third(16.0, 20.0),
            inverseSurface = n(20.0), inverseOnSurface = n(95.0),
            info = info, infoContainer = infoC,
            warning = warn, warningContainer = warnC,
            success = ok, successContainer = okC,
            failed = bad, failedContainer = badC,
            neutral = nv(36.0), neutralContainer = n(92.0),
            reply = n(92.5), chrome = n(95.5), dark = false,
        )
    }

    data class Check(val name: String, val fg: Long, val bg: Long, val target: Double) {
        val ratio: Double get() = ForgeTones.contrast(fg, bg)
        val pass: Boolean get() = ratio >= target
    }

    fun audit(r: ForgeRoles): List<Check> = listOf(
        Check("Body text on canvas", r.onSurface, r.surface, 7.0),
        Check("Body text on reply", r.onSurface, r.reply, 7.0),
        Check("Body text on chrome", r.onSurface, r.chrome, 7.0),
        Check("Secondary text on canvas", r.onSurfaceVariant, r.surface, 4.5),
        Check("Secondary text on raised", r.onSurfaceVariant, r.surfaceHighest, 4.5),
        Check("Accent text on canvas", r.primary, r.surface, 4.5),
        Check("Button label on accent", r.onPrimary, r.primary, 4.5),
        Check("User bubble text", r.onPrimaryContainer, r.primaryContainer, 4.5),
        Check("Selected tab label", r.onSecondaryContainer, r.secondaryContainer, 4.5),
        Check("Info on canvas", r.info, r.surface, 4.5),
        Check("Info on chip", r.info, r.infoContainer, 4.5),
        Check("Warning on canvas", r.warning, r.surface, 4.5),
        Check("Warning on chip", r.warning, r.warningContainer, 4.5),
        Check("Success on canvas", r.success, r.surface, 4.5),
        Check("Success on chip", r.success, r.successContainer, 4.5),
        Check("Failed on canvas", r.failed, r.surface, 4.5),
        Check("Failed on chip", r.failed, r.failedContainer, 4.5),
        Check("Divider vs canvas", r.outlineVariant, r.surface, 1.25),
        Check("Control outline vs canvas", r.outline, r.surface, 3.0),
    )
}

internal object ForgePalettes {
    private fun c(v: Long) = Color(v)

    fun scheme(palette: ForgePalette, dark: Boolean): ColorScheme {
        val r = ForgeRoleMap.roles(palette, dark)
        return if (dark) darkColorScheme(
            primary = c(r.primary), onPrimary = c(r.onPrimary),
            primaryContainer = c(r.primaryContainer), onPrimaryContainer = c(r.onPrimaryContainer),
            secondary = c(r.onSurfaceVariant), onSecondary = c(r.surface),
            secondaryContainer = c(r.secondaryContainer), onSecondaryContainer = c(r.onSecondaryContainer),
            tertiary = c(r.tertiary), onTertiary = c(r.onTertiary),
            tertiaryContainer = c(r.tertiaryContainer), onTertiaryContainer = c(r.onTertiaryContainer),
            background = c(r.surface), onBackground = c(r.onSurface),
            surface = c(r.surface), onSurface = c(r.onSurface),
            surfaceVariant = c(r.surfaceHigh), onSurfaceVariant = c(r.onSurfaceVariant),
            surfaceContainerLowest = c(r.surfaceLowest), surfaceContainerLow = c(r.surfaceLow),
            surfaceContainer = c(r.surfaceContainer), surfaceContainerHigh = c(r.surfaceHigh),
            surfaceContainerHighest = c(r.surfaceHighest), surfaceBright = c(r.surfaceHighest), surfaceDim = c(r.surface),
            outline = c(r.outline), outlineVariant = c(r.outlineVariant),
            error = c(r.failed), onError = c(r.surface),
            errorContainer = c(r.failedContainer), onErrorContainer = c(r.onSurface),
            inverseSurface = c(r.inverseSurface), inverseOnSurface = c(r.inverseOnSurface),
            inversePrimary = c(r.primaryContainer), scrim = Color.Black,
        ) else lightColorScheme(
            primary = c(r.primary), onPrimary = c(r.onPrimary),
            primaryContainer = c(r.primaryContainer), onPrimaryContainer = c(r.onPrimaryContainer),
            secondary = c(r.onSurfaceVariant), onSecondary = c(r.surface),
            secondaryContainer = c(r.secondaryContainer), onSecondaryContainer = c(r.onSecondaryContainer),
            tertiary = c(r.tertiary), onTertiary = c(r.onTertiary),
            tertiaryContainer = c(r.tertiaryContainer), onTertiaryContainer = c(r.onTertiaryContainer),
            background = c(r.surface), onBackground = c(r.onSurface),
            surface = c(r.surface), onSurface = c(r.onSurface),
            surfaceVariant = c(r.surfaceHigh), onSurfaceVariant = c(r.onSurfaceVariant),
            surfaceContainerLowest = c(r.surfaceLowest), surfaceContainerLow = c(r.surfaceLow),
            surfaceContainer = c(r.surfaceContainer), surfaceContainerHigh = c(r.surfaceHigh),
            surfaceContainerHighest = c(r.surfaceHighest), surfaceBright = c(r.surfaceLowest), surfaceDim = c(r.surfaceHighest),
            outline = c(r.outline), outlineVariant = c(r.outlineVariant),
            error = c(r.failed), onError = c(r.surface),
            errorContainer = c(r.failedContainer), onErrorContainer = c(r.onSurface),
            inverseSurface = c(r.inverseSurface), inverseOnSurface = c(r.inverseOnSurface),
            inversePrimary = c(r.primaryContainer), scrim = Color.Black,
        )
    }

    fun status(palette: ForgePalette, dark: Boolean): ForgeStatusColors {
        val r = ForgeRoleMap.roles(palette, dark)
        return ForgeStatusColors(
            success = c(r.success), successContainer = c(r.successContainer),
            warning = c(r.warning), warningContainer = c(r.warningContainer),
            info = c(r.info), infoContainer = c(r.infoContainer),
            neutral = c(r.neutral), neutralContainer = c(r.neutralContainer),
            failed = c(r.failed), failedContainer = c(r.failedContainer),
            diffAdded = if (dark) Color(0x3346B373) else Color(0x332F7A4F),
            diffRemoved = if (dark) Color(0x33FF6B7D) else Color(0x33C8394D),
            diffHunk = if (dark) Color(0x335C8FD6) else Color(0x222F64A8),
        )
    }

    fun transcript(palette: ForgePalette, dark: Boolean, scheme: ColorScheme): ForgeTranscriptColors {
        val r = ForgeRoleMap.roles(palette, dark)
        return ForgeTranscriptColors(
            codeBackground = scheme.surfaceContainerHighest,
            codeText = scheme.onSurface,
            userBubble = scheme.primaryContainer,
            onUserBubble = scheme.onPrimaryContainer,
            rule = scheme.outlineVariant,
            reply = c(r.reply),
            chrome = c(r.chrome),
        )
    }
}
