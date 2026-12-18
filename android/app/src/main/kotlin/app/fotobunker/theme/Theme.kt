package app.fotobunker.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

data class Radii(
    val card: Int,
    val control: Int,
    val thumb: Int,
    val track: Int,
    val badge: Int,
)

/** The three themes of `docs/design/theme.css`. */
enum class AppTheme(
    val palette: FotobunkerColors,
    val radii: Radii,
    val headingFamily: FontFamily,
    val isDark: Boolean,
) {
    LIGHT(lightPalette, Radii(card = 14, control = 10, thumb = 8, track = 2, badge = 10), spaceGroteskFamily, isDark = false),
    DARK(darkPalette, Radii(card = 14, control = 10, thumb = 8, track = 2, badge = 10), spaceGroteskFamily, isDark = true),
    SAND(sandPalette, Radii(card = 6, control = 4, thumb = 8, track = 2, badge = 10), frauncesFamily, isDark = false),
}

/** The photo viewer is always dark, whatever theme the person picked. */
val viewerTheme = AppTheme.DARK

private val LocalFotobunkerColors = staticCompositionLocalOf { lightPalette }
private val LocalRadii = staticCompositionLocalOf { AppTheme.LIGHT.radii }

/** Tokens beyond Material's colour scheme (chip, track, tiles...), read as `FotobunkerTheme.colors`. */
object FotobunkerTheme {
    val colors: FotobunkerColors
        @Composable @ReadOnlyComposable
        get() = LocalFotobunkerColors.current

    val cardShape: RoundedCornerShape
        @Composable @ReadOnlyComposable
        get() = RoundedCornerShape(LocalRadii.current.card.dp)

    val controlShape: RoundedCornerShape
        @Composable @ReadOnlyComposable
        get() = RoundedCornerShape(LocalRadii.current.control.dp)

    val thumbShape: RoundedCornerShape
        @Composable @ReadOnlyComposable
        get() = RoundedCornerShape(LocalRadii.current.thumb.dp)

    val trackShape: RoundedCornerShape
        @Composable @ReadOnlyComposable
        get() = RoundedCornerShape(LocalRadii.current.track.dp)

    val badgeShape: RoundedCornerShape
        @Composable @ReadOnlyComposable
        get() = RoundedCornerShape(LocalRadii.current.badge.dp)
}

@Composable
fun FotobunkerTheme(
    theme: AppTheme,
    content: @Composable () -> Unit,
) {
    val colors = theme.palette
    val base = if (theme.isDark) darkColorScheme() else lightColorScheme()
    val scheme =
        base.copy(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            error = colors.danger,
            onError = colors.onDanger,
            background = colors.background,
            onBackground = colors.text,
            surface = colors.surface,
            onSurface = colors.text,
            surfaceVariant = colors.surfaceMuted,
            onSurfaceVariant = colors.textMuted,
            secondaryContainer = colors.chip,
            onSecondaryContainer = colors.text,
            outline = colors.borderStrong,
            outlineVariant = colors.border,
        )
    val control = RoundedCornerShape(theme.radii.control.dp)
    val card = RoundedCornerShape(theme.radii.card.dp)
    CompositionLocalProvider(LocalFotobunkerColors provides colors, LocalRadii provides theme.radii) {
        MaterialTheme(
            colorScheme = scheme,
            typography = fotobunkerTypography(theme.headingFamily),
            shapes =
                Shapes(
                    extraSmall = control,
                    small = control,
                    medium = control,
                    large = card,
                    extraLarge = card,
                ),
            content = content,
        )
    }
}

/** Wraps the photo viewer, which stays dark in every theme. */
@Composable
fun ViewerTheme(content: @Composable () -> Unit) = FotobunkerTheme(viewerTheme, content)
