package io.github.hermesgadget.zhop.widget

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.provideContent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

internal fun Context.hasWidgetNetworkPermission(): Boolean = Build.VERSION.SDK_INT < 37 ||
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

internal fun WidgetStateStore.presentations(context: Context): Flow<WidgetPresentation> =
    states().presentations(
        ticks = flow {
            while (true) {
                emit(Unit)
                delay(15_000)
            }
        },
        now = System::currentTimeMillis,
        localNetworkAllowed = context::hasWidgetNetworkPermission,
    )

internal fun Flow<WidgetState>.presentations(
    ticks: Flow<Unit>,
    now: () -> Long,
    localNetworkAllowed: () -> Boolean,
): Flow<WidgetPresentation> = combine(this, ticks) { state, _ ->
    state.presentation(now(), localNetworkAllowed())
}.distinctUntilChanged()

internal suspend fun GlanceAppWidget.provideWidgetContent(
    context: Context,
    content: @Composable (WidgetPresentation) -> Unit,
) {
    val store = context.widgetStateStore()
    val initial = store.read().presentation(System.currentTimeMillis(), context.hasWidgetNetworkPermission())
    val initialTheme = store.readTheme()
    // updateAll starts cold sessions; a running session must collect changes itself.
    provideContent {
        val updates = remember(store, context) { store.presentations(context) }
        val state by updates.collectAsState(initial)
        ReactiveWidgetTheme(store, initialTheme) { content(state) }
    }
}
