package io.github.gaab7564.standin.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.gaab7564.standin.R
import io.github.gaab7564.standin.Settings
import io.github.gaab7564.standin.Store
import io.github.gaab7564.standin.ThemeChoice

private val THEMES =
    listOf(
        R.string.theme_system to ThemeChoice.SYSTEM,
        R.string.theme_light to ThemeChoice.LIGHT,
        R.string.theme_dark to ThemeChoice.DARK,
    )

@Composable
fun LookTab(store: Store, settings: Settings, modifier: Modifier = Modifier) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Section(R.string.theme) {
            Choice(THEMES, settings.theme, onSelect = store::setTheme)
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        stringResource(R.string.pure_black),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        stringResource(R.string.pure_black_help),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                MarkedSwitch(
                    settings.pureBlack,
                    store::setPureBlack,
                    enabled = isSystemInDarkTheme(),
                )
            }
        }
    }
}
