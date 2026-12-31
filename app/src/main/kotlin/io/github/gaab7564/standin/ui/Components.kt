package io.github.gaab7564.standin.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gaab7564.standin.R

/** A group of controls that belong together. */
@Composable
fun Section(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors =
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(title),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall,
            )
            content()
        }
    }
}

/** One choice out of a few; [options] are pairs of a name and a value. */
@Composable
fun <T> Choice(
    options: List<Pair<Int, T>>,
    selected: T,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (name, value) ->
            // With a gray wallpaper the usual color would hardly show what is selected.
            val colors = MaterialTheme.colorScheme
            val active = value == selected
            val container by animateColorAsState(if (active) colors.primary else colors.surface)
            val content by animateColorAsState(if (active) colors.onPrimary else colors.onSurface)
            SegmentedButton(
                active,
                { onSelect(value) },
                SegmentedButtonDefaults.itemShape(index, options.size),
                colors =
                    SegmentedButtonDefaults.colors(
                        activeContainerColor = container,
                        activeContentColor = content,
                        inactiveContainerColor = container,
                        inactiveContentColor = content,
                    ),
                // The color is enough, and a mark would leave too little room in the window.
                icon = {},
            ) {
                Text(stringResource(name), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A switch with a tick when it is on. */
@Composable
fun MarkedSwitch(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Switch(
        checked,
        onChange,
        modifier,
        thumbContent =
            if (checked) {
                {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        null,
                        Modifier.size(SwitchDefaults.IconSize),
                    )
                }
            } else null,
        enabled = enabled,
        colors = SwitchDefaults.colors(checkedIconColor = MaterialTheme.colorScheme.primary),
    )
}
