package ca.mslab.forge.ui.theme

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

/**
 * Device-local visual preferences (palette, mode, procedural backdrop, prismatic rim, typeface,
 * text scaling, density, reading layout). Kept on this device; disconnecting never resets them.
 */
internal class Appearance private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("forge-ui", Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(
        prefs.getString(KEY_MODE, null)?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.System,
    )
    val mode: StateFlow<ThemeMode> = _mode

    private val _palette = MutableStateFlow(ForgePalette.of(prefs.getString(KEY_PALETTE, null)))
    val palette: StateFlow<ForgePalette> = _palette

    private val _backdrop = MutableStateFlow(ForgeBackdropStyle.of(prefs.getString(KEY_BACKDROP, null)))
    val backdrop: StateFlow<ForgeBackdropStyle> = _backdrop

    private val _backdropStrength = MutableStateFlow(BackdropStrength.of(prefs.getString(KEY_STRENGTH, null)))
    val backdropStrength: StateFlow<BackdropStrength> = _backdropStrength

    private val _spectrumRim = MutableStateFlow(prefs.getBoolean(KEY_SPECTRUM_RIM, true))
    val spectrumRim: StateFlow<Boolean> = _spectrumRim

    private val _bodyFace = MutableStateFlow(ForgeBodyFace.of(prefs.getString(KEY_BODY_FACE, null)))
    val bodyFace: StateFlow<ForgeBodyFace> = _bodyFace

    private val _serifReplies = MutableStateFlow(prefs.getBoolean(KEY_SERIF_REPLIES, false))
    val serifReplies: StateFlow<Boolean> = _serifReplies

    private val _textSize = MutableStateFlow(ForgeTextSize.of(prefs.getInt(KEY_TEXT_SIZE, ForgeTextSize.Default.percent)))
    val textSize: StateFlow<ForgeTextSize> = _textSize

    private val _replySize = MutableStateFlow(ForgeTextSize.of(prefs.getInt(KEY_REPLY_SIZE, ForgeTextSize.Default.percent)))
    val replySize: StateFlow<ForgeTextSize> = _replySize

    private val _density = MutableStateFlow(ForgeDensity.of(prefs.getString(KEY_DENSITY, null)))
    val density: StateFlow<ForgeDensity> = _density

    private val _readingLayout = MutableStateFlow(prefs.getBoolean(KEY_READING_LAYOUT, false))
    val readingLayout: StateFlow<Boolean> = _readingLayout

    fun choose(mode: ThemeMode) {
        _mode.value = mode
        prefs.edit().putString(KEY_MODE, mode.name).apply()
    }

    fun choosePalette(palette: ForgePalette) {
        _palette.value = palette
        prefs.edit().putString(KEY_PALETTE, palette.name).apply()
    }

    fun chooseBackdrop(backdrop: ForgeBackdropStyle) {
        _backdrop.value = backdrop
        prefs.edit().putString(KEY_BACKDROP, backdrop.name).apply()
    }

    fun chooseBackdropStrength(strength: BackdropStrength) {
        _backdropStrength.value = strength
        prefs.edit().putString(KEY_STRENGTH, strength.name).apply()
    }

    fun setSpectrumRim(enabled: Boolean) {
        _spectrumRim.value = enabled
        prefs.edit().putBoolean(KEY_SPECTRUM_RIM, enabled).apply()
    }

    fun chooseBodyFace(face: ForgeBodyFace) {
        _bodyFace.value = face
        prefs.edit().putString(KEY_BODY_FACE, face.name).apply()
    }

    fun setSerifReplies(enabled: Boolean) {
        _serifReplies.value = enabled
        prefs.edit().putBoolean(KEY_SERIF_REPLIES, enabled).apply()
    }

    fun setTextSize(size: ForgeTextSize) {
        _textSize.value = size
        prefs.edit().putInt(KEY_TEXT_SIZE, size.percent).apply()
    }

    fun setReplySize(size: ForgeTextSize) {
        _replySize.value = size
        prefs.edit().putInt(KEY_REPLY_SIZE, size.percent).apply()
    }

    fun chooseDensity(density: ForgeDensity) {
        _density.value = density
        prefs.edit().putString(KEY_DENSITY, density.name).apply()
    }

    fun setReadingLayout(enabled: Boolean) {
        _readingLayout.value = enabled
        prefs.edit().putBoolean(KEY_READING_LAYOUT, enabled).apply()
    }

    companion object {
        private const val KEY_MODE = "theme"
        private const val KEY_PALETTE = "palette"
        private const val KEY_BACKDROP = "backdrop"
        private const val KEY_STRENGTH = "backdrop_strength"
        private const val KEY_SPECTRUM_RIM = "spectrum_rim"
        private const val KEY_BODY_FACE = "body_face"
        private const val KEY_SERIF_REPLIES = "serif_replies"
        private const val KEY_TEXT_SIZE = "text_size"
        private const val KEY_REPLY_SIZE = "reply_size"
        private const val KEY_DENSITY = "density"
        private const val KEY_READING_LAYOUT = "reading_layout"

        @Volatile private var instance: Appearance? = null
        fun get(context: Context): Appearance = instance ?: synchronized(this) {
            instance ?: Appearance(context.applicationContext).also { instance = it }
        }
    }
}
