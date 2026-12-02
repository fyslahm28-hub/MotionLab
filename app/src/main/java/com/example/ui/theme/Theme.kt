package com.example.motionlab.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val MotionDarkColorScheme = darkColorScheme(
  primary = MotionPrimary,
  onPrimary = MotionTextPrimary,
  primaryContainer = MotionElevated,
  onPrimaryContainer = MotionAccent,
  secondary = MotionAccent,
  onSecondary = MotionBgDark,
  secondaryContainer = MotionElevated,
  onSecondaryContainer = MotionTextPrimary,
  tertiary = MotionCyan,
  onTertiary = MotionBgDark,
  background = MotionBgDark,
  onBackground = MotionTextPrimary,
  surface = MotionSurface,
  onSurface = MotionTextPrimary,
  surfaceVariant = MotionElevated,
  onSurfaceVariant = MotionTextSecondary,
  outline = MotionCardBorder,
  outlineVariant = MotionCardBorder.copy(alpha = 0.5f),
  error = MotionError,
  onError = MotionTextPrimary
)

@Composable
fun MotionLabTheme(
  content: @Composable () -> Unit
) {
  // Always use the curated MotionLab AI Dark Professional palette
  MaterialTheme(
    colorScheme = MotionDarkColorScheme,
    typography = Typography,
    content = content
  )
}
