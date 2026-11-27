package com.devx.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object DevxColors {
    var isDark by mutableStateOf(false)

    val BgCanvas: Color get() = if (isDark) Color(0xFF131314) else Color(0xFFFFFFFF)
    val BgRail: Color get() = if (isDark) Color(0xFF18191B) else Color(0xFFF8F9FA)
    val BgSurface: Color get() = if (isDark) Color(0xFF1E1F20) else Color(0xFFF0F4F9)
    val BgElevated: Color get() = if (isDark) Color(0xFF282A2C) else Color(0xFFE8F0FE)
    val Border: Color get() = if (isDark) Color(0xFF2E3033) else Color(0xFFDADCE0)
    val BorderStrong: Color get() = if (isDark) Color(0xFF3C4043) else Color(0xFFBDC1C6)

    val TextPrimary: Color get() = if (isDark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F)
    val TextSecondary: Color get() = if (isDark) Color(0xFF9AA0A6) else Color(0xFF5F6368)
    val TextMuted: Color get() = if (isDark) Color(0xFF7B8086) else Color(0xFF70757A)

    val AccentBlue: Color get() = Color(0xFF1A73E8)
    val AccentBlueLight: Color get() = if (isDark) Color(0xFF8AB4F8) else Color(0xFF1A73E8)
    val AccentBlueBg: Color get() = if (isDark) Color(0x261A73E8) else Color(0x1A1A73E8)

    val Success: Color get() = if (isDark) Color(0xFF81C995) else Color(0xFF137333)
    val SuccessBg: Color get() = if (isDark) Color(0x2281C995) else Color(0x18137333)
    val Warning: Color get() = if (isDark) Color(0xFFFDD663) else Color(0xFFB06000)
    val WarningBg: Color get() = if (isDark) Color(0x22FDD663) else Color(0x1AF9AB00)
    val Danger: Color get() = if (isDark) Color(0xFFF28B82) else Color(0xFFC5221F)
    val DangerBg: Color get() = if (isDark) Color(0x22F28B82) else Color(0x1AD93025)
}

@Composable
fun DevxTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    DevxColors.isDark = darkTheme
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = Color(0xFF1A73E8),
            onPrimary = Color.White,
            primaryContainer = Color(0x261A73E8),
            onPrimaryContainer = Color(0xFF8AB4F8),
            secondary = Color(0xFF8AB4F8),
            onSecondary = Color(0xFF131314),
            background = Color(0xFF131314),
            onBackground = Color(0xFFE3E3E3),
            surface = Color(0xFF1E1F20),
            onSurface = Color(0xFFE3E3E3),
            surfaceVariant = Color(0xFF282A2C),
            onSurfaceVariant = Color(0xFF9AA0A6),
            outline = Color(0xFF2E3033),
            outlineVariant = Color(0xFF3C4043),
            error = Color(0xFFF28B82),
            onError = Color(0xFF131314)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF1A73E8),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFE8F0FE),
            onPrimaryContainer = Color(0xFF174EA6),
            secondary = Color(0xFF1A73E8),
            onSecondary = Color.White,
            background = Color(0xFFFFFFFF),
            onBackground = Color(0xFF1F1F1F),
            surface = Color(0xFFF0F4F9),
            onSurface = Color(0xFF1F1F1F),
            surfaceVariant = Color(0xFFE8F0FE),
            onSurfaceVariant = Color(0xFF5F6368),
            outline = Color(0xFFDADCE0),
            outlineVariant = Color(0xFFBDC1C6),
            error = Color(0xFFC5221F),
            onError = Color.White
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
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
