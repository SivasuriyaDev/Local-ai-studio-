package com.devx.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object DevxColors {
    val BgCanvas = Color(0xFF131314)
    val BgRail = Color(0xFF18191B)
    val BgSurface = Color(0xFF1E1F20)
    val BgElevated = Color(0xFF282A2C)
    val Border = Color(0xFF2E3033)
    val BorderStrong = Color(0xFF3C4043)

    val TextPrimary = Color(0xFFE3E3E3)
    val TextSecondary = Color(0xFF9AA0A6)
    val TextMuted = Color(0xFF7B8086)

    val AccentBlue = Color(0xFF1A73E8)
    val AccentBlueLight = Color(0xFF8AB4F8)
    val AccentBlueBg = Color(0x261A73E8)

    val Success = Color(0xFF81C995)
    val SuccessBg = Color(0x2281C995)
    val Warning = Color(0xFFFDD663)
    val WarningBg = Color(0x22FDD663)
    val Danger = Color(0xFFF28B82)
    val DangerBg = Color(0x22F28B82)
}

private val DevxDarkScheme = darkColorScheme(
    primary = DevxColors.AccentBlue,
    onPrimary = Color.White,
    primaryContainer = DevxColors.AccentBlueBg,
    onPrimaryContainer = DevxColors.AccentBlueLight,
    secondary = DevxColors.AccentBlueLight,
    onSecondary = DevxColors.BgCanvas,
    background = DevxColors.BgCanvas,
    onBackground = DevxColors.TextPrimary,
    surface = DevxColors.BgSurface,
    onSurface = DevxColors.TextPrimary,
    surfaceVariant = DevxColors.BgElevated,
    onSurfaceVariant = DevxColors.TextSecondary,
    outline = DevxColors.Border,
    outlineVariant = DevxColors.BorderStrong,
    error = DevxColors.Danger,
    onError = DevxColors.BgCanvas
)

@Composable
fun DevxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DevxDarkScheme,
        content = content
    )
}

@Composable
fun devxCardColors(elevated: Boolean = false) = CardDefaults.cardColors(
    containerColor = if (elevated) DevxColors.BgElevated else DevxColors.BgSurface,
    contentColor = DevxColors.TextPrimary
)

fun devxCardBorder(highlight: Boolean = false): BorderStroke =
    BorderStroke(1.dp, if (highlight) DevxColors.AccentBlueLight else DevxColors.Border)

val DevxCardShape = RoundedCornerShape(14.dp)
val DevxButtonShape = RoundedCornerShape(10.dp)

@Composable
fun devxTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = DevxColors.AccentBlueLight,
    unfocusedBorderColor = DevxColors.BorderStrong,
    focusedTextColor = DevxColors.TextPrimary,
    unfocusedTextColor = DevxColors.TextPrimary,
    cursorColor = DevxColors.AccentBlueLight,
    focusedContainerColor = DevxColors.BgCanvas,
    unfocusedContainerColor = DevxColors.BgCanvas,
    focusedPlaceholderColor = DevxColors.TextMuted,
    unfocusedPlaceholderColor = DevxColors.TextMuted,
    focusedLabelColor = DevxColors.AccentBlueLight,
    unfocusedLabelColor = DevxColors.TextSecondary
)
