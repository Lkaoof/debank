package dev.debank.app.ui.theme

import androidx.compose.ui.unit.dp

/** 4 dp spacing grid tokens. */
object Spacing {
    val space2xs = 2.dp
    val spaceXs = 4.dp
    val spaceSm = 8.dp
    val spaceMd = 12.dp
    val spaceLg = 16.dp
    val spaceXl = 20.dp
    val space2xl = 24.dp
    val space3xl = 32.dp
}

/** Layout sizing tokens used across screens and components. */
object Dimens {
    val space2xs = Spacing.space2xs
    val spaceXs = Spacing.spaceXs
    val spaceSm = Spacing.spaceSm
    val spaceMd = Spacing.spaceMd
    val spaceLg = Spacing.spaceLg
    val spaceXl = Spacing.spaceXl
    val space2xl = Spacing.space2xl
    val space3xl = Spacing.space3xl

    /** Screen horizontal padding: 16 dp compact, 24 dp on >= 600 dp widths. */
    val screenPaddingCompact = 16.dp
    val screenPaddingMedium = 24.dp
    val screenPadding = screenPaddingCompact

    /** Content max widths: tab lists, forms/confirm flows, login/lock. */
    val maxWidthTab = 720.dp
    val maxWidthForm = 560.dp
    val maxWidthAuth = 440.dp
    val contentMaxWidthTab = maxWidthTab
    val contentMaxWidthForm = maxWidthForm
    val contentMaxWidthAuth = maxWidthAuth
    val maxContentWidth = maxWidthTab

    /** Card and nested-list rhythm. */
    val cardPadding = 16.dp
    val nestedRowPadding = 12.dp
    val listItemSpacing = 12.dp
    val sectionSpacing = 20.dp
    val emptyStateTopPadding = 32.dp
    val cardBorderWidth = 1.dp
    val dividerThickness = 1.dp
    val sheetCorner = 24.dp

    /** Interactive targets. Never use fixed heights on text-bearing controls. */
    val primaryButtonMinHeight = 52.dp
    val secondaryButtonMinHeight = 52.dp
    val buttonMinHeight = 48.dp
    val touchTarget = 48.dp
    val iconSize = 24.dp
    val sheetActionMinHeight = 48.dp

    // Shared component/icon and compatibility aliases.
    val iconSizeSmall = 20.dp
    val iconSizeLarge = 48.dp
    val skeletonHeight = 72.dp
    val wideBreakpoint = 600.dp
    val screenPaddingWide = screenPaddingMedium
    val listSpacing = listItemSpacing
    val sectionGap = sectionSpacing
    val sectionTopPadding = 4.dp
    val sectionBottomPadding = 8.dp
    val borderWidth = cardBorderWidth
    val minTouchTarget = touchTarget
    val buttonHeight = primaryButtonMinHeight
    val summaryRowSpacing = spaceSm
}
