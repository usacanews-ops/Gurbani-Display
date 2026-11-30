package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val SaffronPrimary = Color(0xFFD96B00)
val NavyDeep = Color(0xFF0F2942)
val CreamSurface = Color(0xFFFFFBF4)
val CardWhite = Color(0xFFFFFFFF)
val EmeraldLive = Color(0xFF15803D)

private val AppColorScheme = lightColorScheme(
    primary = SaffronPrimary,
    onPrimary = Color.White,
    secondary = NavyDeep,
    onSecondary = Color.White,
    background = CreamSurface,
    surface = CardWhite,
    onSurface = Color(0xFF111827)
)

val SeniorFriendlyTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp),
    titleMedium = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    bodyLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Normal, lineHeight = 30.sp),
    bodyMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Normal, lineHeight = 24.sp),
    labelLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)
)

@Composable
fun LiveGurbaniTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColorScheme,
        typography = SeniorFriendlyTypography,
        content = content
    )
}