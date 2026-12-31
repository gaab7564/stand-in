package io.github.gaab7564.standin.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gaab7564.standin.R
import io.github.gaab7564.standin.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class CameraApp(val packageName: String, val label: String)

@Composable
fun AppsTab(store: Store, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val framework by store.framework.collectAsStateWithLifecycle()
    val apps by
        produceState(emptyList<CameraApp>()) {
            value = withContext(Dispatchers.IO) { cameraApps(context) }
        }
    val scope = framework?.scope.orEmpty()
    // Chosen apps come first; the order changes only when the list is opened again.
    val sorted =
        remember(apps, framework == null) { apps.sortedByDescending { it.packageName in scope } }
    val shown by animateFloatAsState(if (apps.isEmpty()) 0f else 1f)
    LazyColumn(modifier.fillMaxWidth()) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.apps_help), style = MaterialTheme.typography.bodySmall)
                framework?.let {
                    Text(
                        it.description,
                        Modifier.padding(top = 4.dp),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        items(sorted, key = { it.packageName }) { app ->
            AppRow(
                app,
                chosen = app.packageName in scope,
                available = framework != null,
                onChoose = { store.setInScope(app.packageName, it) },
                onCloseApp = { store.closeApp(app.packageName) },
                Modifier.graphicsLayer { alpha = shown },
            )
        }
    }
}

@Composable
private fun AppRow(
    app: CameraApp,
    chosen: Boolean,
    available: Boolean,
    onChoose: (Boolean) -> Unit,
    onCloseApp: () -> Unit,
    modifier: Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.packageName)
        Text(
            app.label,
            Modifier.weight(1f).padding(horizontal = 12.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
        AnimatedVisibility(chosen) {
            TextButton(onCloseApp) { Text(stringResource(R.string.force_stop), maxLines = 1) }
        }
        MarkedSwitch(chosen, onChoose, enabled = available)
    }
}

@Composable
private fun AppIcon(packageName: String) {
    val context = LocalContext.current
    val icon by
        produceState<Bitmap?>(null, packageName) {
            value =
                withContext(Dispatchers.IO) {
                    try {
                        context.packageManager.getApplicationIcon(packageName).toBitmap(96, 96)
                    } catch (_: PackageManager.NameNotFoundException) {
                        null
                    }
                }
        }
    Crossfade(icon, Modifier.size(36.dp)) { shown ->
        Box(Modifier.size(36.dp)) { shown?.let { Image(it.asImageBitmap(), null) } }
    }
}

private fun cameraApps(context: Context): List<CameraApp> {
    val manager = context.packageManager
    return manager
        .getInstalledPackages(
            PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
        )
        .filter {
            it.packageName != context.packageName &&
                it.requestedPermissions.orEmpty().contains(Manifest.permission.CAMERA)
        }
        .mapNotNull { found ->
            found.applicationInfo?.let {
                CameraApp(found.packageName, manager.getApplicationLabel(it).toString())
            }
        }
        .sortedBy { it.label.lowercase() }
}
