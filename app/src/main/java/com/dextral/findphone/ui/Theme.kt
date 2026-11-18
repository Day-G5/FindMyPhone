package com.dextral.findphone.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(primary = Color(0xFFD84315), secondary = Color(0xFF00796B))
private val Dark = darkColorScheme(primary = Color(0xFFFF8A65), secondary = Color(0xFF4DB6AC))

@Composable
fun FindPhoneTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
