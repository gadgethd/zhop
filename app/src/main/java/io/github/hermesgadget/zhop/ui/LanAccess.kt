package io.github.hermesgadget.zhop.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@SuppressLint("InlinedApi")
internal fun hasLanPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < LAN_PERMISSION_API || ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_LOCAL_NETWORK,
    ) == PackageManager.PERMISSION_GRANTED

internal data class LanAccess(val state: LanAccessState, val recover: () -> Unit)

@SuppressLint("InlinedApi")
@Composable
internal fun rememberLanAccess(): LanAccess {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val prefs = remember(context) { context.getSharedPreferences("lan_permission", Context.MODE_PRIVATE) }
    fun readAccess(): LanAccessState = lanAccessState(
        sdk = Build.VERSION.SDK_INT,
        granted = hasLanPermission(context),
        requestedBefore = prefs.getBoolean("requested", false),
        showRationale = Build.VERSION.SDK_INT >= LAN_PERMISSION_API && activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_LOCAL_NETWORK),
    )
    var access by remember { mutableStateOf(readAccess()) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        prefs.edit { putBoolean("requested", true) }
        access = readAccess()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = readAccess() }

    return LanAccess(access) {
        access = readAccess()
        when (access) {
            LanAccessState.ALLOWED -> Unit
            LanAccessState.REQUEST, LanAccessState.RETRY -> request.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            LanAccessState.SETTINGS -> context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        }
    }
}

@Composable
internal fun RequireLanAccess(access: LanAccess, content: @Composable () -> Unit) {
    if (access.state == LanAccessState.ALLOWED) {
        content()
    } else {
        Scaffold { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Allow local network access", style = MaterialTheme.typography.headlineSmall)
                Text("Zhop needs local network access to pair with printers, show their status and send commands.")
                when (access.state) {
                    LanAccessState.SETTINGS -> Text("Open App settings, choose Permissions, then allow Local network.")
                    LanAccessState.RETRY -> Text("Local network access is off. Allow it to reconnect to your printers.")
                    else -> Unit
                }
                Button(onClick = access.recover) {
                    Text(when (access.state) {
                        LanAccessState.SETTINGS -> "Open App settings"
                        LanAccessState.RETRY -> "Retry"
                        else -> "Allow access"
                    })
                }
            }
        }
    }
}
