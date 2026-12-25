package ca.mslab.forge.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle

@Immutable
data class ForgeThemeState(
    val palette: ForgePalette,
    val status: ForgeStatusColors,
    val transcript: ForgeTranscriptColors,
    val mono: ForgeMonoTypography,
    val replyText: TextStyle,
    val isDark: Boolean,
    val reducedMotion: Boolean,
    val density: ForgeDensity,
    val backdrop: ForgeBackdropStyle,
    val backdropStrength: BackdropStrength,
    val spectrumRim: Boolean,
    val readingLayout: Boolean,
)

private val LocalForgeTheme = staticCompositionLocalOf<ForgeThemeState> {
    val scheme = ForgePalettes.scheme(ForgePalette.Solstice, false)
    val typo = forgeTypographyFor(ForgeBodyFace.Sora, 1f)
    ForgeThemeState(
        palette = ForgePalette.Solstice,
        status = ForgePalettes.status(ForgePalette.Solstice, false),
        transcript = ForgePalettes.transcript(ForgePalette.Solstice, false, scheme),
        mono = ForgeMonoTypography(),
        replyText = forgeReplyStyle(typo.bodyLarge, ForgeBodyFace.Sora, false, ForgeTextSize.Default),
        isDark = false,
        reducedMotion = false,
        density = ForgeDensity.Comfortable,
        backdrop = ForgeBackdropStyle.Monolith,
        backdropStrength = BackdropStrength.Medium,
        spectrumRim = true,
        readingLayout = false,
    )
}

object ForgeTheme {
    val state: ForgeThemeState @Composable @ReadOnlyComposable get() = LocalForgeTheme.current
    val status: ForgeStatusColors @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.status
    val transcript: ForgeTranscriptColors @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.transcript
    val mono: ForgeMonoTypography @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.mono
    val replyText: TextStyle @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.replyText
    val chrome: Color @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.transcript.chrome
    val reply: Color @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.transcript.reply
    val isDark: Boolean @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.isDark
    val reducedMotion: Boolean @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.reducedMotion
    val density: ForgeDensity @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.density
    val backdrop: ForgeBackdropStyle @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.backdrop
    val spectrumRim: Boolean @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.spectrumRim
    val readingLayout: Boolean @Composable @ReadOnlyComposable get() = LocalForgeTheme.current.readingLayout
}

@Composable
fun ForgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    palette: ForgePalette = ForgePalette.Solstice,
    backdrop: ForgeBackdropStyle = ForgeBackdropStyle.Monolith,
    backdropStrength: BackdropStrength = BackdropStrength.Medium,
    spectrumRim: Boolean = true,
    bodyFace: ForgeBodyFace = ForgeBodyFace.Sora,
    serifReplies: Boolean = false,
    textSize: ForgeTextSize = ForgeTextSize.Default,
    replySize: ForgeTextSize = ForgeTextSize.Default,
    density: ForgeDensity = ForgeDensity.Comfortable,
    readingLayout: Boolean = false,
    reduceMotion: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = reduceMotion ?: remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    val scheme = remember(palette, darkTheme) { ForgePalettes.scheme(palette, darkTheme) }
    val typography = remember(bodyFace, textSize) { forgeTypographyFor(bodyFace, textSize.scale) }
    val state = remember(palette, darkTheme, reducedMotion, bodyFace, serifReplies, textSize, replySize, density, backdrop, backdropStrength, spectrumRim, readingLayout, typography) {
        ForgeThemeState(
            palette = palette,
            status = ForgePalettes.status(palette, darkTheme),
            transcript = ForgePalettes.transcript(palette, darkTheme, scheme),
            mono = ForgeMonoTypography().scaled(textSize.scale),
            replyText = forgeReplyStyle(typography.bodyLarge, bodyFace, serifReplies, replySize),
            isDark = darkTheme,
            reducedMotion = reducedMotion,
            density = density,
            backdrop = backdrop,
            backdropStrength = backdropStrength,
            spectrumRim = spectrumRim,
            readingLayout = readingLayout,
        )
    }
    val shapes = remember {
        Shapes(
            extraSmall = AuraShapes.chip,
            small = AuraShapes.action,
            medium = AuraShapes.panel,
            large = AuraShapes.panel,
            extraLarge = AuraShapes.sheet,
        )
    }
    CompositionLocalProvider(LocalForgeTheme provides state) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = shapes,
        ) {
            CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content)
        }
    }
}
