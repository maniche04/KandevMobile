package ca.mslab.forge.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test

class ForgePaletteContrastTest {
    @Test
    fun allPalettesPassWcagContrastInLightAndDark() {
        val failures = mutableListOf<String>()
        for (palette in ForgePalette.entries) {
            for (dark in listOf(false, true)) {
                val roles = ForgeRoleMap.roles(palette, dark)
                for (check in ForgeRoleMap.audit(roles)) {
                    if (!check.pass) {
                        val mode = if (dark) "dark" else "light"
                        failures += "${palette.label} ($mode) · ${check.name}: %.2f < %.2f".format(check.ratio, check.target)
                    }
                }
            }
        }
        assertTrue("Contrast audit failures:\n${failures.joinToString("\n")}", failures.isEmpty())
    }
}
