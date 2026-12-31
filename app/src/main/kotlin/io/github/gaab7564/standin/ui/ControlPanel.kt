package io.github.gaab7564.standin.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gaab7564.standin.R
import io.github.gaab7564.standin.Store
import kotlinx.coroutines.delay

/**
 * Every function of the app. The main screen and the floating window show the same panel; the
 * window, which has no [onOpenWindow], has the main switch in its title bar to save room.
 */
@Composable
fun ControlPanel(store: Store, modifier: Modifier = Modifier, onOpenWindow: (() -> Unit)?) {
    val settings by store.settings.collectAsStateWithLifecycle()
    // Changing the theme creates the screen again.
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier) {
        if (onOpenWindow != null) MainSwitch(settings.enabled, store::setEnabled)
        FrameworkWarning(store)
        Message(store)
        Choice(
            TABS,
            tab,
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            onSelect = { tab = it },
        )
        AnimatedContent(
            tab,
            Modifier.weight(1f),
            transitionSpec = {
                // The new tab comes a little from its own side.
                val side = if (targetState > initialState) 1 else -1
                val enter =
                    fadeIn(tween(200, delayMillis = 60)) +
                        slideInHorizontally(tween(260)) { side * it / 12 }
                // Without a change of size, because the window may be resized meanwhile.
                enter togetherWith fadeOut(tween(100)) using null
            },
        ) { shown ->
            when (shown) {
                0 -> PhotoTab(store, settings, Modifier.fillMaxSize())
                1 -> AppsTab(store, Modifier.fillMaxSize())
                else -> LookTab(store, settings, Modifier.fillMaxSize())
            }
        }
        if (onOpenWindow != null) {
            Button(
                onOpenWindow,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(stringResource(R.string.open_floating_window))
            }
        }
    }
}

private val TABS = listOf(R.string.tab_photo to 0, R.string.tab_apps to 1, R.string.tab_look to 2)

@Composable
private fun MainSwitch(enabled: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by
        animateColorAsState(if (enabled) colors.primaryContainer else colors.surfaceContainer)
    val content by animateColorAsState(if (enabled) colors.onPrimaryContainer else colors.onSurface)
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.virtual_camera),
                    style = MaterialTheme.typography.titleLarge,
                )
                Crossfade(enabled) { on ->
                    Text(
                        stringResource(
                            if (on) R.string.virtual_camera_on else R.string.virtual_camera_off
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            MarkedSwitch(enabled, onChange)
        }
    }
}

/** The framework connects by itself shortly after the start of the app. */
@Composable
private fun FrameworkWarning(store: Store) {
    val framework by store.framework.collectAsStateWithLifecycle()
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1500)
        waited = true
    }
    AnimatedVisibility(
        framework == null && waited,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Notice(stringResource(R.string.module_inactive))
    }
}

@Composable
private fun Message(store: Store) {
    val message by store.message.collectAsStateWithLifecycle()
    AnimatedContent(message, transitionSpec = { fadeIn() togetherWith fadeOut() }) { shown ->
        Box(Modifier.fillMaxWidth()) { shown?.let { Notice(stringResource(it)) } }
    }
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        delay(5000)
        store.clearMessage()
    }
}

@Composable
private fun Notice(text: String) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
    ) {
        Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
    }
}
