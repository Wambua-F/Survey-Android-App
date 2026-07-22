package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val SophisticatedDarkColorScheme = darkColorScheme(
    primary = SophisticatedPrimary,
    secondary = SophisticatedSecondary,
    tertiary = SophisticatedTertiary,
    background = SophisticatedBackground,
    surface = SophisticatedSurface,
    surfaceVariant = SophisticatedSurfaceVariant,
    onBackground = SophisticatedOnBackground,
    onSurface = SophisticatedOnSurface,
    onSurfaceVariant = SophisticatedOnSurfaceVariant,
    primaryContainer = SophisticatedPrimaryContainer,
    onPrimaryContainer = SophisticatedOnPrimaryContainer,
    secondaryContainer = SophisticatedSecondaryContainer,
    onSecondaryContainer = SophisticatedOnBackground,
    outline = SophisticatedOutline
)

private val LightColorScheme = lightColorScheme(
    primary = SurveyLightPrimary,
    onPrimary = SurveyLightOnPrimary,
    primaryContainer = SurveyLightPrimaryContainer,
    onPrimaryContainer = SurveyLightOnPrimaryContainer,
    secondary = SurveyLightSecondary,
    onSecondary = SurveyLightOnSecondary,
    secondaryContainer = SurveyLightSecondaryContainer,
    onSecondaryContainer = SurveyLightOnSecondaryContainer,
    background = SurveyLightBackground,
    onBackground = SurveyLightOnBackground,
    surface = SurveyLightSurface,
    onSurface = SurveyLightOnSurface,
    surfaceVariant = SurveyLightSurfaceVariant,
    onSurfaceVariant = SurveyLightOnSurfaceVariant,
    outline = SurveyLightOutline,
    outlineVariant = SurveyLightOutlineVariant
)

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = true, // Force dark theme by default as per Sophisticated Dark request
  dynamicColor: Boolean = false, // Set to false to preserve the Sophisticated Dark theme colors
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      }

      darkTheme -> SophisticatedDarkColorScheme
      else -> LightColorScheme
    }

  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
