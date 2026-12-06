package io.github.hermesgadget.zhop.widget

import android.content.Context
import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.unit.ColorProvider
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.data.ThemeMode
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * Resolved from observable inputs, so every widget follows the in-app theme
 * rather than whatever the launcher/system happens to be using.
 */
internal data class WidgetAppearance(
    val dark: Boolean,
    val amoled: Boolean,
    val fontScale: Float,
)

internal data class WidgetColors(
    val background: ColorProvider,
    val surfaceRaised: ColorProvider,
    val surfaceLow: ColorProvider,
    val border: ColorProvider,
    val divider: ColorProvider,
    val accent: ColorProvider,
    val good: ColorProvider,
    val warning: ColorProvider,
    val danger: ColorProvider,
    val muted: ColorProvider,
    val textPrimary: ColorProvider,
    val textSecondary: ColorProvider,
    val onStatus: ColorProvider,
)

private fun color(value: Long) = ColorProvider(Color(value.toInt()))

internal val LightWidgetColors = WidgetColors(
    background = color(0xFFFAF6F1),
    surfaceRaised = color(0xFFEFE6DC),
    surfaceLow = color(0xFFE9DED2),
    border = color(0xFFE2D5C9),
    divider = color(0x241A120C),
    accent = color(0xFFB4531F),
    good = color(0xFF2F7D46),
    warning = color(0xFF9A6700),
    danger = color(0xFFB3261E),
    muted = color(0xFF7A6B60),
    textPrimary = color(0xFF1C1511),
    textSecondary = color(0xFF5E5148),
    onStatus = color(0xFFFFFFFF),
)

internal val DarkWidgetColors = WidgetColors(
    background = color(0xFF141519),
    surfaceRaised = color(0xFF212228),
    surfaceLow = color(0xFF191A1F),
    border = color(0xFF34353C),
    divider = color(0x33FFFFFF),
    accent = color(0xFFFF9E6D),
    good = color(0xFF6FD68A),
    warning = color(0xFFFFD166),
    danger = color(0xFFFF8A80),
    muted = color(0xFF8F8780),
    textPrimary = color(0xFFFAF3EC),
    textSecondary = color(0xFFB7ADA4),
    onStatus = color(0xFF141414),
)

internal val DarkAmoledWidgetColors = DarkWidgetColors.copy(
    background = color(0xFF000000),
    surfaceRaised = color(0xFF0C0C0E),
    surfaceLow = color(0xFF060607),
    border = color(0xFF28282E),
)

internal val LocalWidgetColors = staticCompositionLocalOf { LightWidgetColors }
internal val LocalWidgetFontScale = staticCompositionLocalOf { 1f }

@Composable
internal fun widgetColors(): WidgetColors = LocalWidgetColors.current

/**
 * Font sizes are capped relative to the user's font setting. The cap is
 * tighter on compact widgets, where a 130% system font would otherwise push
 * the footer or the second row out of the card. The denominator cancels the
 * system scale so the returned value is the sp size that gives the intended
 * physical size.
 */
@Composable
internal fun wfont(base: Float): TextUnit {
    val system = LocalWidgetFontScale.current.coerceIn(0.5f, 2f)
    val size = LocalSize.current
    val cap = when {
        size.height < 260.dp || size.width < 220.dp -> 1f
        size.height < 320.dp -> 1.1f
        else -> 1.18f
    }
    val effective = system.coerceIn(0.9f, cap)
    return (base * effective / system).sp
}

@Composable
internal fun ZhopWidgetTheme(
    appearance: WidgetAppearance,
    content: @Composable () -> Unit,
) {
    val colors = when {
        appearance.dark && appearance.amoled -> DarkAmoledWidgetColors
        appearance.dark -> DarkWidgetColors
        else -> LightWidgetColors
    }
    CompositionLocalProvider(
        LocalWidgetColors provides colors,
        LocalWidgetFontScale provides appearance.fontScale.coerceAtLeast(0.1f),
        content = content,
    )
}

internal data class WidgetThemePreference(val mode: String?, val amoled: Boolean)

@Composable
internal fun ReactiveWidgetTheme(
    store: WidgetStateStore,
    initialTheme: WidgetThemePreference,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val themes = remember(context, store) {
        val settings = (context.applicationContext as? ZhopApplication)?.container?.settingsStore
        if (settings == null) {
            store.themes()
        } else {
            // DataStore wins as soon as it loads; the widget cache seeds a cold session.
            val persisted = settings.settings.map<_, WidgetThemePreference?> {
                WidgetThemePreference(it.themeMode.storageValue, it.amoled)
            }.onStart { emit(null) }.distinctUntilChanged()
            combine(persisted, store.themes()) { authoritative, cached -> authoritative ?: cached }
                .distinctUntilChanged()
        }
    }
    val theme by themes.collectAsState(initialTheme)
    ZhopWidgetTheme(resolveWidgetAppearance(context, theme), content)
}

private fun resolveWidgetAppearance(context: Context, theme: WidgetThemePreference): WidgetAppearance {
    val config = context.resources.configuration
    val systemDark = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val dark = when (ThemeMode.fromStorage(theme.mode)) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> systemDark
    }
    // The widget process can keep an old Resources configuration after a
    // font-size change; the system setting is the freshest value.
    val fontScale = runCatching {
        Settings.System.getFloat(context.contentResolver, Settings.System.FONT_SCALE)
    }.getOrNull()?.takeIf { it > 0f } ?: config.fontScale.takeIf { it > 0f } ?: 1f
    return WidgetAppearance(dark = dark, amoled = theme.amoled, fontScale = fontScale)
}
