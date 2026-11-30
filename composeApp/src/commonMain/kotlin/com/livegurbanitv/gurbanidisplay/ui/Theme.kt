package com.livegurbanitv.gurbanidisplay.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import livegurbanitvdisplay.composeapp.generated.resources.Res
import livegurbanitvdisplay.composeapp.generated.resources.noto_sans_gurmukhi_bold
import livegurbanitvdisplay.composeapp.generated.resources.noto_sans_gurmukhi_regular
import org.jetbrains.compose.resources.Font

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

@Composable
fun rememberGurmukhiFontFamily(): FontFamily {
    return FontFamily(
        Font(Res.font.noto_sans_gurmukhi_regular, FontWeight.Normal),
        Font(Res.font.noto_sans_gurmukhi_bold, FontWeight.Bold)
    )
}

@Composable
fun LiveGurbaniTheme(content: @Composable () -> Unit) {
    val gurmukhiFamily = rememberGurmukhiFontFamily()
    val typography = Typography(
        headlineMedium = TextStyle(fontFamily = gurmukhiFamily, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp),
        titleLarge = TextStyle(fontFamily = gurmukhiFamily, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp),
        titleMedium = TextStyle(fontFamily = gurmukhiFamily, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
        bodyLarge = TextStyle(fontFamily = gurmukhiFamily, fontSize = 20.sp, fontWeight = FontWeight.Normal, lineHeight = 32.sp),
        bodyMedium = TextStyle(fontFamily = gurmukhiFamily, fontSize = 17.sp, fontWeight = FontWeight.Normal, lineHeight = 26.sp),
        labelLarge = TextStyle(fontFamily = gurmukhiFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    )

    MaterialTheme(
        colorScheme = AppColorScheme,
        typography = typography,
        content = content
    )
}
