package ca.mslab.forge.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceOptionsTest {
    @Test
    fun everyAppearanceChoiceRestoresFromItsSavedName() {
        ForgeBackdropStyle.entries.forEach { assertEquals(it, ForgeBackdropStyle.of(it.name)) }
        ForgePalette.entries.forEach { assertEquals(it, ForgePalette.of(it.name)) }
        ForgeBodyFace.entries.forEach { assertEquals(it, ForgeBodyFace.of(it.name)) }
    }

    @Test
    fun existingDefaultsAndLegacyPreferencesStillResolve() {
        assertEquals(ForgeBackdropStyle.Monolith, ForgeBackdropStyle.of(null))
        assertEquals(ForgeBackdropStyle.Clean, ForgeBackdropStyle.of("none"))
        assertEquals(ForgePalette.Solstice, ForgePalette.of(null))
        assertEquals(ForgePalette.Nocturne, ForgePalette.of("ink"))
        assertEquals(ForgeBodyFace.Sora, ForgeBodyFace.of(null))
    }
}
