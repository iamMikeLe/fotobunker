package app.fotobunker.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.fotobunker.R

// Inter and Space Grotesk are variable fonts trimmed to the weights the design uses.
private fun variable(
    resource: Int,
    weight: Int,
) = Font(resource, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val interFamily = FontFamily(variable(R.font.inter, 400), variable(R.font.inter, 500), variable(R.font.inter, 600))
val spaceGroteskFamily = FontFamily(variable(R.font.space_grotesk, 500), variable(R.font.space_grotesk, 600))
val frauncesFamily = FontFamily(Font(R.font.fraunces, FontWeight.SemiBold))

/** Body text is Inter in every theme; headings use [headingFamily] (Space Grotesk, or Fraunces in sand). */
fun fotobunkerTypography(headingFamily: FontFamily): Typography {
    val base = Typography()
    return base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = headingFamily, fontWeight = FontWeight.SemiBold),
        displayMedium = base.displayMedium.copy(fontFamily = headingFamily, fontWeight = FontWeight.SemiBold),
        displaySmall = base.displaySmall.copy(fontFamily = headingFamily, fontWeight = FontWeight.SemiBold),
        headlineLarge = base.headlineLarge.copy(fontFamily = headingFamily, fontWeight = FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.copy(fontFamily = headingFamily, fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontFamily = headingFamily, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontFamily = headingFamily, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontFamily = interFamily, fontWeight = FontWeight.Medium),
        titleSmall = base.titleSmall.copy(fontFamily = interFamily, fontWeight = FontWeight.Medium),
        bodyLarge = base.bodyLarge.copy(fontFamily = interFamily),
        bodyMedium = base.bodyMedium.copy(fontFamily = interFamily),
        bodySmall = base.bodySmall.copy(fontFamily = interFamily),
        labelLarge = base.labelLarge.copy(fontFamily = interFamily, fontWeight = FontWeight.SemiBold),
        labelMedium = base.labelMedium.copy(fontFamily = interFamily, fontWeight = FontWeight.Medium),
        labelSmall = base.labelSmall.copy(fontFamily = interFamily, fontWeight = FontWeight.Medium),
    )
}
