package app.fotobunker.theme

import androidx.compose.ui.graphics.Color

/** The colour tokens of `docs/design/theme.css`; one value per token, three palettes. */
data class FotobunkerColors(
    val background: Color,
    val surface: Color,
    val surfaceMuted: Color,
    val chip: Color,
    val track: Color,
    val border: Color,
    val borderStrong: Color,
    val divider: Color,
    val text: Color,
    val textMuted: Color,
    val accent: Color,
    val onAccent: Color,
    /** Errors and destructive actions. */
    val danger: Color,
    val onDanger: Color,
    val accentOnDark: Color,
    val switchOff: Color,
    val knob: Color,
    /** Icons and badges drawn over a tile or thumbnail. */
    val onTile: Color,
    /** Behind badges drawn over a photo: black at 60% in every theme. */
    val scrim: Color,
    val tiles: List<Color>,
)

private fun tiles(vararg rgb: Long) = rgb.map { Color(0xFF000000 or it) }

val lightPalette =
    FotobunkerColors(
        background = Color(0xFFF6F5F2),
        surface = Color(0xFFFFFFFF),
        surfaceMuted = Color(0xFFF2F1EC),
        chip = Color(0xFFECEAE4),
        track = Color(0xFFE7E5E0),
        border = Color(0xFFE7E5E0),
        borderStrong = Color(0xFFD4D1CA),
        divider = Color(0xFFEEECE7),
        text = Color(0xFF16181D),
        textMuted = Color(0xFF5B616E),
        accent = Color(0xFF0F766E),
        onAccent = Color(0xFFFFFFFF),
        danger = Color(0xFFB3261E),
        onDanger = Color(0xFFFFFFFF),
        accentOnDark = Color(0xFF5FC4B5),
        switchOff = Color(0xFFC9C6BF),
        knob = Color(0xFFFFFFFF),
        onTile = Color(0xFFFFFFFF),
        scrim = Color(0x99000000),
        tiles = tiles(0xC9D6CF, 0xD8CBB8, 0xB9C4D6, 0xE0D3C3, 0xA9B8AE, 0xCDBFD4, 0xD6C7B0, 0xBCCAD1, 0xC4B6A6),
    )

val darkPalette =
    FotobunkerColors(
        background = Color(0xFF111316),
        surface = Color(0xFF1B1E23),
        surfaceMuted = Color(0xFF23272D),
        chip = Color(0xFF2A2E35),
        track = Color(0xFF33373F),
        border = Color(0xFF2C3037),
        borderStrong = Color(0xFF3A3F47),
        divider = Color(0xFF262A30),
        text = Color(0xFFEEF0F3),
        textMuted = Color(0xFFA3A9B4),
        accent = Color(0xFF4FC1B0),
        onAccent = Color(0xFF0B1F1C),
        danger = Color(0xFFF2A69A),
        onDanger = Color(0xFF601410),
        accentOnDark = Color(0xFF4FC1B0),
        switchOff = Color(0xFF4A4F58),
        knob = Color(0xFFFFFFFF),
        onTile = Color(0xFFFFFFFF),
        scrim = Color(0x99000000),
        tiles = tiles(0x3E4A44, 0x4D4436, 0x39424F, 0x514738, 0x33403A, 0x463D4D, 0x4A412F, 0x36444B, 0x45392D),
    )

val sandPalette =
    FotobunkerColors(
        background = Color(0xFFFBF7F0),
        surface = Color(0xFFFFFFFF),
        surfaceMuted = Color(0xFFF5EEE2),
        chip = Color(0xFFEFE6D8),
        track = Color(0xFFEADFCF),
        border = Color(0xFFEADFCF),
        borderStrong = Color(0xFFD9CBB6),
        divider = Color(0xFFF1E9DD),
        text = Color(0xFF2A211A),
        textMuted = Color(0xFF6B5D50),
        accent = Color(0xFFB4531A),
        onAccent = Color(0xFFFFFFFF),
        danger = Color(0xFFA8281C),
        onDanger = Color(0xFFFFFFFF),
        accentOnDark = Color(0xFFF0A070),
        switchOff = Color(0xFFD2C4B0),
        knob = Color(0xFFFFFFFF),
        onTile = Color(0xFFFFFFFF),
        scrim = Color(0x99000000),
        tiles = tiles(0xE3CDB4, 0xD6B89A, 0xC9B8A6, 0xE8D6BF, 0xC7A98A, 0xD9C3B0, 0xE0C6A4, 0xCDB49B, 0xBFA187),
    )
