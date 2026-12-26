package dev.debank.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.debank.app.R
import dev.debank.app.ui.components.DebankCard
import dev.debank.app.ui.components.SectionHeader
import dev.debank.app.ui.theme.Dimens

/** Settings section: heading + one surface card containing rows/nodes. */
@Composable
internal fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(
            title = title,
            modifier = Modifier.padding(
                start = Dimens.spaceXs,
                bottom = Dimens.spaceSm,
            ),
        )
        DebankCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
                content = content,
            )
        }
    }
}

/** Small group label inside a settings card (selector groups). */
@Composable
internal fun SettingsGroupLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier
            .fillMaxWidth()
            .semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * Customization row: title + optional supporting text, visibility switch and
 * accessible up/down reorder actions (48 dp targets). No drag-only affordance.
 */
@Composable
internal fun ReorderableRow(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    supportingError: Boolean = false,
    leadingIconRes: Int? = null,
    showSwitch: Boolean = false,
    switchChecked: Boolean = false,
    switchEnabled: Boolean = true,
    switchContentDescription: String? = null,
    onSwitchChange: (Boolean) -> Unit = {},
    upEnabled: Boolean = false,
    downEnabled: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.touchTarget)
            .padding(vertical = Dimens.space2xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIconRes != null) {
            Icon(
                painter = painterResource(leadingIconRes),
                contentDescription = null,
                modifier = Modifier.size(Dimens.iconSize),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(Dimens.spaceSm))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!supporting.isNullOrBlank()) {
                Spacer(Modifier.size(Dimens.space2xs))
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (supportingError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        if (showSwitch) {
            Spacer(Modifier.width(Dimens.spaceXs))
            val switchModifier = if (switchContentDescription != null) {
                Modifier.semantics { contentDescription = switchContentDescription }
            } else {
                Modifier
            }
            Switch(
                checked = switchChecked,
                onCheckedChange = { onSwitchChange(it) },
                modifier = switchModifier,
                enabled = switchEnabled,
            )
        }
        Spacer(Modifier.width(Dimens.space2xs))
        IconButton(
            onClick = { onMoveUp?.invoke() },
            enabled = upEnabled && onMoveUp != null,
            modifier = Modifier.size(Dimens.touchTarget),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_reorder_up),
                contentDescription = stringResource(R.string.settings_custom_move_up),
                modifier = Modifier.size(Dimens.iconSize),
            )
        }
        IconButton(
            onClick = { onMoveDown?.invoke() },
            enabled = downEnabled && onMoveDown != null,
            modifier = Modifier.size(Dimens.touchTarget),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_reorder_down),
                contentDescription = stringResource(R.string.settings_custom_move_down),
                modifier = Modifier.size(Dimens.iconSize),
            )
        }
    }
}
