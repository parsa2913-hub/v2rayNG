package com.v2ray.ang.ui.mobile.compose

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.AppNotificationManager
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val LightColor = lightColorScheme(
    primary = Color(0xFF0F8F7C), // Brand teal
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3F7F0),
    onPrimaryContainer = Color(0xFF00201B),
    secondary = Color(0xFF5B4BD6), // Brand violet
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6E1FF),
    onSecondaryContainer = Color(0xFF170A66),
    tertiary = Color(0xFFB26A00), // Amber (announcements)
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE2B8),
    onTertiaryContainer = Color(0xFF2B1700),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onError = Color(0xFFFFFFFF),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF0B1220),
    surface = Color(0xFFF6F8FC),
    onSurface = Color(0xFF0B1220),
    surfaceVariant = Color(0xFFE3E8F2),
    onSurfaceVariant = Color(0xFF4A5568),
    outline = Color(0xFF7B879C),
    outlineVariant = Color(0xFFC9D1E0),
    inverseSurface = Color(0xFF1B2335),
    inverseOnSurface = Color(0xFFF1F4FA),
    inversePrimary = Color(0xFF3BE0C3),
    scrim = Color(0xFF000000),
    surfaceTint = Color(0xFF0F8F7C),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F3F9),
    surfaceContainer = Color(0xFFEAEEF6),
    surfaceContainerHigh = Color(0xFFE3E8F2),
    surfaceContainerHighest = Color(0xFFDCE2EE),
)

private val DarkColor = darkColorScheme(
    primary = Color(0xFF3BE0C3), // Brand aqua-mint
    onPrimary = Color(0xFF002B24),
    primaryContainer = Color(0xFF123B3A),
    onPrimaryContainer = Color(0xFFB8F5EA),
    secondary = Color(0xFF9A8CFF), // Brand violet
    onSecondary = Color(0xFF1E1470),
    secondaryContainer = Color(0xFF2D2670),
    onSecondaryContainer = Color(0xFFE3DEFF),
    tertiary = Color(0xFFFFB84D), // Amber (announcements)
    onTertiary = Color(0xFF3F2800),
    tertiaryContainer = Color(0xFF5A3A00),
    onTertiaryContainer = Color(0xFFFFE1B3),
    error = Color(0xFFFF6B81),
    errorContainer = Color(0xFF5C1020),
    onError = Color(0xFF3B0010),
    onErrorContainer = Color(0xFFFFD9DE),
    background = Color(0xFF070B14), // Deep ink
    onBackground = Color(0xFFE8ECF4),
    surface = Color(0xFF070B14),
    onSurface = Color(0xFFE8ECF4),
    surfaceVariant = Color(0xFF1B2335),
    onSurfaceVariant = Color(0xFFA8B3C7),
    outline = Color(0xFF5E6B82),
    outlineVariant = Color(0xFF263149),
    inverseSurface = Color(0xFFE8ECF4),
    inverseOnSurface = Color(0xFF111827),
    inversePrimary = Color(0xFF0F8F7C),
    scrim = Color(0xFF000000),
    surfaceTint = Color(0xFF3BE0C3),
    surfaceContainerLowest = Color(0xFF050810),
    surfaceContainerLow = Color(0xFF0B1120),
    surfaceContainer = Color(0xFF10172A),
    surfaceContainerHigh = Color(0xFF151D33),
    surfaceContainerHighest = Color(0xFF1B2540),
)

// Semantic Colors
val colorPing = Color(0xFF22C55E) // Green
val colorPingRed = Color(0xFFFF5470) // Red
val colorConfigType = Color(0xFF9A8CFF) // Violet
val colorFabActive = Color(0xFF3BE0C3) // Brand aqua-mint
val colorFabInactiveLight = Color(0xFF9AA5B8) // Gray
val colorFabInactiveDark = Color(0xFF3A465E) // Dark slate
val dividerColorLight = Color(0xFFDDE3EE)
val dividerColorDark = Color(0xFF1F2A40)

object ThemeManager {
    private val _themeMode = MutableStateFlow(
        MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "2") ?: "2"
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _dynamicColorEnabled = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, false)
    )
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    fun setThemeMode(mode: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_UI_MODE_NIGHT, mode)
        _themeMode.value = mode
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_DYNAMIC_COLOR, enabled)
        _dynamicColorEnabled.value = enabled
    }

    fun refresh() {
        _themeMode.value =
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "2") ?: "2"
        _dynamicColorEnabled.value =
            MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, false)
    }
}

@Composable
fun resolveDarkTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return when (mode) {
        "1" -> false
        "2" -> true
        else -> isSystemInDarkTheme()
    }
}

val LocalDarkTheme = compositionLocalOf { false }

@Composable
fun AppTheme(
    darkTheme: Boolean = resolveDarkTheme(),
    content: @Composable () -> Unit
) {
    val dynamicColor by ThemeManager.dynamicColorEnabled.collectAsState()
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColor
        else -> LightColor
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalAppNotification provides AppNotificationManager
    ) {
        MaterialTheme(
            colorScheme = colorScheme
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AppNotificationBridge()
                content()
            }
        }
    }
}
