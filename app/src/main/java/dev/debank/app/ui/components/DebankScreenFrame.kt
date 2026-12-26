package dev.debank.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import dev.debank.app.ui.theme.Dimens

/**
 * Centered content frame: screen padding (16 dp compact, 24 dp wide), max content
 * width (720/560/440 dp via [maxContentWidth]) and optional vertical scroll.
 */
@Composable
fun DebankScreenFrame(
    modifier: Modifier = Modifier,
    maxContentWidth: Dp = Dimens.maxContentWidth,
    scrollable: Boolean = false,
    verticalPadding: Dp = Dimens.spaceMd,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(Dimens.listSpacing),
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPadding = if (maxWidth >= Dimens.wideBreakpoint) {
            Dimens.screenPaddingWide
        } else {
            Dimens.screenPaddingCompact
        }
        val scrollModifier = if (scrollable) {
            Modifier.verticalScroll(rememberScrollState())
        } else {
            Modifier
        }
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = maxContentWidth)
                .fillMaxWidth()
                .then(scrollModifier)
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}
