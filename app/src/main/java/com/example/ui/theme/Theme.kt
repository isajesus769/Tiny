package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.AppLanguage
import com.example.ui.i18n.LocalTinyStrings
import com.example.ui.i18n.tinyStrings

private val TinyDarkColorScheme = darkColorScheme(
  primary = TelemetryCyan,
  onPrimary = ObsidianBg,
  primaryContainer = TelemetryCyanDarkContainer,
  onPrimaryContainer = TelemetryCyan,
  secondary = SignalEmerald,
  onSecondary = ObsidianBg,
  secondaryContainer = SignalEmeraldDarkContainer,
  onSecondaryContainer = SignalEmerald,
  tertiary = AmberPulse,
  onTertiary = ObsidianBg,
  tertiaryContainer = AmberDarkContainer,
  onTertiaryContainer = AmberPulse,
  error = SignalCrimson,
  onError = IceWhite,
  errorContainer = CrimsonDarkContainer,
  onErrorContainer = SignalCrimson,
  background = ObsidianBg,
  onBackground = IceWhite,
  surface = DeepPanel,
  onSurface = IceWhite,
  surfaceVariant = ElevatedModule,
  onSurfaceVariant = MutedSlate,
  surfaceContainerLowest = ObsidianBg,
  surfaceContainerLow = DeepPanel,
  surfaceContainer = DeepPanel,
  surfaceContainerHigh = ElevatedModule,
  surfaceContainerHighest = SurfaceHighestDark,
  outline = HairlineBorderDark,
  outlineVariant = HairlineBorderDark,
)

private val TinyLightColorScheme = lightColorScheme(
  primary = TelemetryCyanLight,
  onPrimary = CrispSurfaceLight,
  primaryContainer = TelemetryCyanLightContainer,
  onPrimaryContainer = TelemetryCyanLight,
  secondary = SignalEmeraldLight,
  onSecondary = CrispSurfaceLight,
  secondaryContainer = SignalEmeraldLightContainer,
  onSecondaryContainer = SignalEmeraldLight,
  tertiary = AmberPulseLight,
  onTertiary = CrispSurfaceLight,
  tertiaryContainer = AmberLightContainer,
  onTertiaryContainer = AmberPulseLight,
  error = SignalCrimsonLight,
  onError = CrispSurfaceLight,
  errorContainer = CrimsonLightContainer,
  onErrorContainer = SignalCrimsonLight,
  background = LabLightBg,
  onBackground = DeepInk,
  surface = CrispSurfaceLight,
  onSurface = DeepInk,
  surfaceVariant = SoftSlateSurfaceLight,
  onSurfaceVariant = MutedInk,
  surfaceContainerLowest = CrispSurfaceLight,
  surfaceContainerLow = LabLightBg,
  surfaceContainer = CrispSurfaceLight,
  surfaceContainerHigh = SoftSlateSurfaceLight,
  surfaceContainerHighest = SurfaceHighestLight,
  outline = HairlineBorderLight,
  outlineVariant = HairlineBorderLight,
)

private val TinyShapes = Shapes(
  extraSmall = RoundedCornerShape(6.dp),
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(14.dp),
  large = RoundedCornerShape(18.dp),
  extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun TinyTheme(
  darkTheme: Boolean = true,
  language: AppLanguage = AppLanguage.FA,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) TinyDarkColorScheme else TinyLightColorScheme
  val layoutDirection = if (language == AppLanguage.FA) LayoutDirection.Rtl else LayoutDirection.Ltr
  val strings = tinyStrings(language)

  CompositionLocalProvider(
    LocalLayoutDirection provides layoutDirection,
    LocalTinyStrings provides strings,
  ) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = tinyTypography(language),
      shapes = TinyShapes,
      content = content,
    )
  }
}
