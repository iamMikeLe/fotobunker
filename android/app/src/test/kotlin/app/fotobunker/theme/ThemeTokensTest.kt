package app.fotobunker.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Keeps the Compose palettes in step with the tokens in docs/design/theme.css. */
class ThemeTokensTest {
    private val css = File(requireNotNull(System.getProperty("themeCss")) { "themeCss is set by Gradle" }).readText()

    private fun token(
        theme: String,
        name: String,
    ): String {
        val block = css.substringAfter(".theme-$theme {").substringBefore("}")
        return Regex("--$name:\\s*([^;]+);").find(block)!!.groupValues[1].trim() // test: a missing token should fail loudly
    }

    private fun color(
        theme: String,
        name: String,
    ) = Color(("FF" + token(theme, "color-$name").removePrefix("#")).toLong(16))

    private fun check(
        theme: String,
        colors: FotobunkerColors,
    ) {
        assertEquals(color(theme, "background"), colors.background)
        assertEquals(color(theme, "surface"), colors.surface)
        assertEquals(color(theme, "surface-muted"), colors.surfaceMuted)
        assertEquals(color(theme, "chip"), colors.chip)
        assertEquals(color(theme, "track"), colors.track)
        assertEquals(color(theme, "border"), colors.border)
        assertEquals(color(theme, "border-strong"), colors.borderStrong)
        assertEquals(color(theme, "divider"), colors.divider)
        assertEquals(color(theme, "text"), colors.text)
        assertEquals(color(theme, "text-muted"), colors.textMuted)
        assertEquals(color(theme, "accent"), colors.accent)
        assertEquals(color(theme, "on-accent"), colors.onAccent)
        assertEquals(color(theme, "danger"), colors.danger)
        assertEquals(color(theme, "on-danger"), colors.onDanger)
        assertEquals(color(theme, "accent-on-dark"), colors.accentOnDark)
        assertEquals(color(theme, "switch-off"), colors.switchOff)
        assertEquals(color(theme, "knob"), colors.knob)
        assertEquals(color(theme, "on-tile"), colors.onTile)
        // CSS writes the alpha last (#RRGGBBAA); Compose wants it first.
        val scrim = token(theme, "color-scrim").removePrefix("#")
        assertEquals(Color(("" + scrim.takeLast(2) + scrim.take(6)).toLong(16)), colors.scrim)
        assertEquals(9, colors.tiles.size)
        colors.tiles.forEachIndexed { index, tile ->
            assertEquals(Color(("FF" + token(theme, "tile-${index + 1}").removePrefix("#")).toLong(16)), tile)
        }
    }

    @Test
    fun `light palette matches theme css`() = check("light", lightPalette)

    @Test
    fun `dark palette matches theme css`() = check("dark", darkPalette)

    @Test
    fun `sand palette matches theme css`() = check("sand", sandPalette)

    @Test
    fun `radii match theme css`() {
        listOf("light" to AppTheme.LIGHT, "dark" to AppTheme.DARK, "sand" to AppTheme.SAND).forEach { (name, theme) ->
            assertEquals(token(name, "radius-card"), "${theme.radii.card}px")
            assertEquals(token(name, "radius-control"), "${theme.radii.control}px")
            assertEquals(token(name, "radius-thumb"), "${theme.radii.thumb}px")
            assertEquals(token(name, "radius-track"), "${theme.radii.track}px")
            assertEquals(token(name, "radius-badge"), "${theme.radii.badge}px")
        }
    }

    @Test
    fun `the viewer always uses the dark palette`() {
        assertTrue(viewerTheme.isDark)
        assertEquals(darkPalette, viewerTheme.palette)
    }
}
