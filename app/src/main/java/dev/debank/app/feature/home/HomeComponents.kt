package dev.debank.app.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.debank.app.R
import dev.debank.app.data.AccountOrderKey
import dev.debank.app.data.AccountWithCards
import dev.debank.app.data.CardView
import dev.debank.app.data.HomeAccountStyle
import dev.debank.app.data.OperationView
import dev.debank.app.data.QuickActionId
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.ui.components.AmountText
import dev.debank.app.ui.components.DebankCard
import dev.debank.app.ui.components.PrimaryButton
import dev.debank.app.ui.components.SecondaryButton
import dev.debank.app.ui.components.StatusBadge
import dev.debank.app.ui.theme.AmountMaskState
import dev.debank.app.ui.theme.DebankTheme
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.ui.theme.LocalAmountMask
import dev.debank.app.ui.theme.Motion
import dev.debank.app.ui.theme.motionTween
import dev.debank.app.util.MoneyFormat
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun BalanceHeroCard(
    accounts: List<AccountWithCards>,
    hiddenKeys: Set<String>,
    focusKey: String,
    onSelectFocus: (String) -> Unit,
    balanceHidden: Boolean = false,
    onBalanceHiddenChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val effectiveFocusKey = remember(accounts, hiddenKeys, focusKey) {
        resolveEffectiveFocusKey(accounts, hiddenKeys, focusKey)
    }
    val focused = remember(accounts, effectiveFocusKey) {
        resolveFocusAccount(accounts, effectiveFocusKey)
    }
    val totals = remember(accounts) { totalByCurrency(accounts) }
    val balanceMask = rememberBalanceMask(
        key = AccountOrderKey.FOCUS_TOTAL,
        balanceHidden = balanceHidden,
        onBalanceHiddenChange = onBalanceHiddenChange,
    )
    val shape = MaterialTheme.shapes.large
    val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    val secondaryContentColor = contentColor.copy(alpha = 0.82f)
    val gradient = Brush.linearGradient(
        listOf(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.secondaryContainer,
        ),
    )
    val totalLabel = stringResource(R.string.home_balance_title)
    val accountNameFallback = stringResource(R.string.home_account_name_fallback)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.spaceXs),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(gradient)
                .padding(Dimens.spaceLg),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.spaceMd)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.home_balance_hero_title),
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                        color = contentColor,
                    )
                    BalanceEyeButton(
                        masked = balanceMask.masked,
                        contentDescription = stringResource(
                            if (balanceMask.masked) {
                                R.string.home_cd_show_balance
                            } else {
                                R.string.home_cd_hide_balance
                            },
                        ),
                        onClick = balanceMask.toggle,
                        tint = contentColor,
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FocusChip(
                        label = totalLabel,
                        selected = effectiveFocusKey == AccountOrderKey.FOCUS_TOTAL,
                        onClick = { onSelectFocus(AccountOrderKey.FOCUS_TOTAL) },
                    )
                    for (item in accounts) {
                        val key = remember(item.account.id) {
                            AccountOrderKey.of(item.account.id)
                        }
                        FocusChip(
                            label = item.account.name.ifBlank { accountNameFallback },
                            selected = effectiveFocusKey == key,
                            onClick = { onSelectFocus(key) },
                        )
                    }
                }

                CompositionLocalProvider(LocalAmountMask provides balanceMask.state) {
                    if (focused != null) {
                        val account = focused.account
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AccountTypeIcon(
                                accountType = account.accountType,
                                size = 44.dp,
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.width(Dimens.spaceMd))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = account.name.ifBlank { accountNameFallback },
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = contentColor,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val typeLabel = remember(account.accountType) {
                                    accountTypeLabel(account.accountType)
                                }
                                val status = remember(account.status) {
                                    accountStatusLabel(account.status)
                                }
                                val subtitle = if (status != null) {
                                    "$typeLabel · $status"
                                } else {
                                    typeLabel
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryContentColor,
                                )
                            }
                        }
                        val balance = account.balanceMinor
                        if (balance != null) {
                            AmountText(
                                amountMinor = balance,
                                currency = account.currency,
                                signed = false,
                                income = null,
                                maskable = true,
                                textAlign = TextAlign.Start,
                                style = MaterialTheme.typography.displaySmall,
                                contentColor = contentColor,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(
                                text = "—",
                                style = MaterialTheme.typography.displaySmall,
                                color = contentColor,
                            )
                        }
                    } else {
                        val primary = totals.firstOrNull {
                            it.currency == "RUB" || it.currency == "RUR"
                        } ?: totals.firstOrNull()
                        val primaryCurrency = primary?.let {
                            if (it.currency == "RUB" || it.currency == "RUR") "RUB" else it.currency
                        }
                        val displayPrimary = primary ?: CurrencyTotal("RUB", 0L)
                        AmountText(
                            amountMinor = displayPrimary.totalMinor,
                            currency = primaryCurrency ?: displayPrimary.currency,
                            signed = false,
                            income = null,
                            maskable = true,
                            textAlign = TextAlign.Start,
                            style = MaterialTheme.typography.displaySmall,
                            contentColor = contentColor,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        for (total in totals) {
                            if (total == primary) continue
                            AmountText(
                                amountMinor = total.totalMinor,
                                currency = total.currency,
                                signed = false,
                                income = null,
                                maskable = true,
                                textAlign = TextAlign.Start,
                                style = MaterialTheme.typography.titleMedium,
                                contentColor = secondaryContentColor,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (accounts.isEmpty()) {
                            Text(
                                text = stringResource(R.string.home_balance_no_visible_accounts),
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryContentColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.extraLarge
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.60f)
    }
    val labelColor = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = modifier
            .heightIn(min = Dimens.touchTarget)
            .clip(shape)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            ),
        shape = shape,
        color = containerColor,
        contentColor = labelColor,
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = Dimens.spaceLg,
                vertical = Dimens.spaceSm,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(Dimens.iconSizeSmall),
                    tint = labelColor,
                )
                Spacer(Modifier.width(Dimens.spaceXs))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun QuickActionsRow(
    actions: List<QuickActionId>,
    onTransfer: () -> Unit,
    onQrPay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (actions.isEmpty()) return
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.spaceMd),
    ) {
        for (action in actions.take(2)) {
            when (action) {
                QuickActionId.TRANSFER -> PrimaryButton(
                    text = stringResource(R.string.home_action_transfer),
                    onClick = onTransfer,
                    icon = painterResource(R.drawable.ic_transfer),
                    modifier = Modifier.weight(1f),
                )

                QuickActionId.QR -> SecondaryButton(
                    text = stringResource(R.string.home_action_qr),
                    onClick = onQrPay,
                    icon = painterResource(R.drawable.ic_qr),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun PaymentsEntryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DebankCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_payments),
                contentDescription = null,
                modifier = Modifier.size(Dimens.iconSize),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(Dimens.spaceMd))
            Text(
                text = stringResource(R.string.home_payments_entry),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(Dimens.spaceSm))
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(Dimens.iconSize),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun PendingPaymentCard(
    attempt: PaymentAttempt,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusTextRes: Int
    val hintTextRes: Int
    val isErrorStatus: Boolean
    when (attempt.status) {
        PaymentAttemptStatus.AWAITING_CONFIRMATION -> {
            statusTextRes = R.string.home_pending_status_awaiting
            hintTextRes = R.string.home_pending_hint_awaiting
            isErrorStatus = false
        }

        PaymentAttemptStatus.EXECUTING -> {
            statusTextRes = R.string.home_pending_status_executing
            hintTextRes = R.string.home_pending_hint_executing
            isErrorStatus = false
        }

        else -> {
            statusTextRes = R.string.home_pending_status_unknown
            hintTextRes = R.string.home_pending_hint_unknown
            isErrorStatus = true
        }
    }
    val badgeContainer = if (isErrorStatus) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        DebankTheme.colors.warningContainer
    }
    val badgeContent = if (isErrorStatus) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        DebankTheme.colors.onWarningContainer
    }
    val recipientFallback = stringResource(R.string.home_pending_recipient_fallback)
    val recipient = attempt.recipientLabel.ifBlank { recipientFallback }

    DebankCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm)) {
            Text(
                text = stringResource(R.string.home_pending_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            StatusBadge(
                text = stringResource(statusTextRes),
                containerColor = badgeContainer,
                contentColor = badgeContent,
                icon = if (isErrorStatus) {
                    painterResource(R.drawable.ic_warning)
                } else {
                    null
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = recipient,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(Dimens.spaceMd))
                AmountText(
                    amountMinor = attempt.totalMinor,
                    currency = attempt.currency.ifBlank { "RUB" },
                    signed = false,
                    income = null,
                    maskable = true,
                    textAlign = TextAlign.End,
                )
            }
            Text(
                text = stringResource(hintTextRes),
                style = MaterialTheme.typography.bodySmall,
                color = if (isErrorStatus) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            PrimaryButton(
                text = stringResource(R.string.home_pending_resume),
                onClick = onResume,
            )
        }
    }
}

@Composable
internal fun AccountCard(
    item: AccountWithCards,
    style: HomeAccountStyle = HomeAccountStyle.DETAILED,
    showCardArt: Boolean = true,
    showCardsOnHome: Boolean = true,
    balanceHidden: Boolean = false,
    onBalanceHiddenChange: (Boolean) -> Unit = {},
    expanded: Boolean = true,
    onToggleExpanded: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val account = item.account
    val nameFallback = stringResource(R.string.home_account_name_fallback)
    val accountName = account.name.ifBlank { nameFallback }
    val typeLabel = remember(account.accountType) {
        accountTypeLabel(account.accountType)
    }
    val status = remember(account.status) {
        accountStatusLabel(account.status)
    }
    val creditLimit = account.creditLimitMinor
    val debt = account.debtMinor
    val hasCards = showCardsOnHome && item.cards.isNotEmpty()
    val hasDetailedExtra = status != null || creditLimit != null || debt != null
    val hasExpandableContent = when (style) {
        HomeAccountStyle.COMPACT -> hasCards
        HomeAccountStyle.DETAILED -> hasDetailedExtra || hasCards
    }
    val iconSize = if (style == HomeAccountStyle.COMPACT) 36.dp else 40.dp
    val balanceKey = remember(item.account.id) {
        AccountOrderKey.of(item.account.id)
    }
    val balanceMask = rememberBalanceMask(
        key = balanceKey,
        balanceHidden = balanceHidden,
        onBalanceHiddenChange = onBalanceHiddenChange,
    )

    DebankCard(modifier = modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalAmountMask provides balanceMask.state) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccountTypeIcon(
                        accountType = account.accountType,
                        size = iconSize,
                    )
                    Spacer(Modifier.width(Dimens.spaceMd))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = accountName,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (style != HomeAccountStyle.COMPACT) {
                            Spacer(Modifier.size(Dimens.space2xs))
                        }
                        Text(
                            text = typeLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (hasExpandableContent) {
                        AccountExpandButton(
                            expanded = expanded,
                            accountName = accountName,
                            onToggleExpanded = onToggleExpanded,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.weight(1f))
                    AccountBalance(
                        balanceMinor = account.balanceMinor,
                        currency = account.currency,
                    )
                    if (account.balanceMinor != null) {
                        BalanceEyeButton(
                            masked = balanceMask.masked,
                            contentDescription = stringResource(
                                if (balanceMask.masked) {
                                    R.string.home_cd_show_account_balance
                                } else {
                                    R.string.home_cd_hide_account_balance
                                },
                                accountName,
                            ),
                            onClick = balanceMask.toggle,
                        )
                    }
                }
                AnimatedVisibility(
                    visible = expanded && hasExpandableContent,
                    enter = expandVertically(
                        animationSpec = motionTween<IntSize>(Motion.Short),
                    ) + fadeIn(
                        animationSpec = motionTween<Float>(Motion.Short),
                    ),
                    exit = shrinkVertically(
                        animationSpec = motionTween<IntSize>(Motion.Fast),
                    ) + fadeOut(
                        animationSpec = motionTween<Float>(Motion.Fast),
                    ),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (style == HomeAccountStyle.DETAILED && hasDetailedExtra) {
                            if (status != null) {
                                Spacer(Modifier.size(Dimens.spaceSm))
                                StatusBadge(
                                    text = status,
                                    containerColor = DebankTheme.colors.infoContainer,
                                    contentColor = DebankTheme.colors.onInfoContainer,
                                )
                            }
                            if (creditLimit != null) {
                                Spacer(Modifier.size(Dimens.spaceXs))
                                CreditDebtLine(
                                    label = stringResource(R.string.home_credit_limit),
                                    amountMinor = creditLimit,
                                    currency = account.currency,
                                )
                            }
                            if (debt != null) {
                                Spacer(Modifier.size(Dimens.spaceXs))
                                CreditDebtLine(
                                    label = stringResource(R.string.home_debt),
                                    amountMinor = debt,
                                    currency = account.currency,
                                )
                            }
                        }
                        if (hasCards) {
                            Spacer(Modifier.size(Dimens.spaceMd))
                            Column(verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm)) {
                                for (card in item.cards) {
                                    if (showCardArt) {
                                        CardVisual(card = card)
                                    } else {
                                        NestedCardRow(card = card)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountExpandButton(
    expanded: Boolean,
    accountName: String,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rotation = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motionTween<Float>(Motion.Fast),
        label = "accountExpandChevron",
    )
    IconButton(
        onClick = onToggleExpanded,
        modifier = modifier.size(Dimens.touchTarget),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_expand_more),
            contentDescription = if (expanded) {
                stringResource(R.string.home_account_collapse_cd, accountName)
            } else {
                stringResource(R.string.home_account_expand_cd, accountName)
            },
            modifier = Modifier
                .size(Dimens.iconSize)
                .rotate(rotation.value),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BalanceEyeButton(
    masked: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(Dimens.touchTarget),
    ) {
        Icon(
            painter = painterResource(
                if (masked) {
                    R.drawable.ic_visibility
                } else {
                    R.drawable.ic_visibility_off
                },
            ),
            contentDescription = contentDescription,
            modifier = Modifier.size(Dimens.iconSize),
            tint = tint,
        )
    }
}

@Immutable
private data class BalanceMaskControl(
    val masked: Boolean,
    val toggle: () -> Unit,
    val state: AmountMaskState,
)

@Composable
private fun rememberBalanceMask(
    key: String,
    balanceHidden: Boolean,
    onBalanceHiddenChange: (Boolean) -> Unit,
): BalanceMaskControl {
    val baseMask = LocalAmountMask.current
    var localRevealed by rememberSaveable(key) {
        mutableStateOf(false)
    }
    LaunchedEffect(baseMask.hideBalances) {
        if (!baseMask.hideBalances) {
            localRevealed = false
        }
    }
    val globallyMasked = baseMask.hideBalances
    val masked = balanceHidden || (globallyMasked && !localRevealed)
    val toggle: () -> Unit = {
        if (masked) {
            if (balanceHidden) {
                onBalanceHiddenChange(false)
            }
            if (globallyMasked) {
                localRevealed = true
            }
        } else if (globallyMasked) {
            localRevealed = false
        } else {
            onBalanceHiddenChange(true)
            localRevealed = false
        }
    }
    return BalanceMaskControl(
        masked = masked,
        toggle = toggle,
        state = AmountMaskState(
            hideBalances = masked,
            revealed = false,
            onReveal = toggle,
        ),
    )
}

@Composable
private fun AccountBalance(
    balanceMinor: Long?,
    currency: String,
    modifier: Modifier = Modifier,
) {
    if (balanceMinor != null) {
        AmountText(
            amountMinor = balanceMinor,
            currency = currency,
            signed = false,
            income = null,
            maskable = true,
            textAlign = TextAlign.End,
            modifier = modifier,
        )
    } else {
        Text(
            text = "—",
            modifier = modifier,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun AccountTypeIcon(
    accountType: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    containerColor: Color = DebankTheme.colors.infoContainer,
    contentColor: Color = DebankTheme.colors.onInfoContainer,
) {
    val iconRes = remember(accountType) { accountIconRes(accountType) }
    Surface(
        modifier = modifier.size(size),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(Dimens.iconSize),
                tint = contentColor,
            )
        }
    }
}

@Composable
private fun CreditDebtLine(
    label: String,
    amountMinor: Long,
    currency: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(Dimens.spaceSm))
        AmountText(
            amountMinor = amountMinor,
            currency = currency,
            signed = false,
            income = null,
            maskable = true,
            textAlign = TextAlign.End,
        )
    }
}

@Immutable
private data class CardPalette(
    val container: Color,
    val content: Color,
)

@Composable
private fun cardPalette(key: String): CardPalette {
    val slot = remember(key) { cardPaletteSlot(key) }
    val scheme = MaterialTheme.colorScheme
    return when (slot) {
        0 -> CardPalette(scheme.primaryContainer, scheme.onPrimaryContainer)
        1 -> CardPalette(scheme.secondaryContainer, scheme.onSecondaryContainer)
        2 -> CardPalette(scheme.tertiaryContainer, scheme.onTertiaryContainer)
        else -> CardPalette(scheme.primary, scheme.onPrimary)
    }
}

@Composable
private fun CardVisual(
    card: CardView,
    modifier: Modifier = Modifier,
) {
    val paletteKey = card.cardKey.ifBlank {
        card.accountId.ifBlank { card.id }
    }
    val palette = cardPalette(paletteKey)
    val shape = MaterialTheme.shapes.large
    val contentColor = palette.content
    val masked = remember(card.maskedNumber, card.id) {
        card.maskedNumber.ifBlank { MoneyFormat.maskCardNumber(card.id) }
    }
    val name = card.name.ifBlank { stringResource(R.string.home_card_fallback) }
    val paymentSystem = remember(card.paymentSystem) {
        card.paymentSystem.trim().uppercase(Locale.ROOT)
    }
    val virtualLabel = stringResource(R.string.home_card_virtual)
    val meta = remember(card.isVirtual, card.status, virtualLabel) {
        buildList {
            if (card.isVirtual) add(virtualLabel)
            if (card.status.isNotBlank()) add(card.status)
        }.joinToString(" · ")
    }
    val background = Brush.linearGradient(
        listOf(
            palette.container,
            palette.container.copy(alpha = 0.82f),
        ),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(
                width = Dimens.cardBorderWidth,
                color = contentColor.copy(alpha = 0.18f),
                shape = shape,
            ),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_card_pattern),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            alpha = 0.16f,
            colorFilter = ColorFilter.tint(contentColor),
            contentScale = ContentScale.Crop,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.spaceLg),
            verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = paymentSystem,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor,
                )
                Icon(
                    painter = painterResource(R.drawable.ic_contactless),
                    contentDescription = null,
                    modifier = Modifier.size(Dimens.iconSize),
                    tint = contentColor,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_card_chip),
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = contentColor,
                )
                Spacer(Modifier.width(Dimens.spaceMd))
                Text(
                    text = masked,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    color = contentColor,
                )
            }
            Text(
                text = name,
                style = MaterialTheme.typography.titleLarge,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.82f),
                )
            }
        }
    }
}

@Composable
private fun NestedCardRow(
    card: CardView,
    modifier: Modifier = Modifier,
) {
    val masked = remember(card.maskedNumber, card.id) {
        card.maskedNumber.ifBlank { MoneyFormat.maskCardNumber(card.id) }
    }
    val virtualLabel = stringResource(R.string.home_card_virtual)
    val meta = remember(card.paymentSystem, card.isVirtual, card.status, virtualLabel) {
        buildList {
            if (card.paymentSystem.isNotBlank()) {
                add(card.paymentSystem.uppercase(Locale.ROOT))
            }
            if (card.isVirtual) add(virtualLabel)
            if (card.status.isNotBlank()) add(card.status)
        }.joinToString(" · ")
    }
    val nameFallback = stringResource(R.string.home_card_fallback)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.nestedRowPadding),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = masked,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.width(Dimens.spaceSm))
                Text(
                    text = card.name.ifBlank { nameFallback },
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (meta.isNotEmpty()) {
                Spacer(Modifier.size(Dimens.space2xs))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun RecentOperationsCard(
    operations: List<OperationView>,
    onOpenOperation: (OperationView) -> Unit,
    showCategory: Boolean = true,
    modifier: Modifier = Modifier,
) {
    DebankCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = 0.dp,
    ) {
        operations.forEachIndexed { index, operation ->
            if (index > 0) {
                HorizontalDivider(
                    thickness = Dimens.dividerThickness,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
            RecentOperationRow(
                operation = operation,
                onClick = { onOpenOperation(operation) },
                showCategory = showCategory,
            )
        }
    }
}

@Composable
private fun RecentOperationRow(
    operation: OperationView,
    onClick: () -> Unit,
    showCategory: Boolean,
) {
    val timeText = remember(operation.timeMs) {
        MoneyFormat.formatOperationTime(operation.timeMs)
    }
    val descriptionFallback = stringResource(R.string.home_operation_no_description)
    val description = operation.description.ifBlank { descriptionFallback }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                role = Role.Button,
                onClick = onClick,
            )
            .heightIn(min = Dimens.touchTarget)
            .padding(
                horizontal = Dimens.spaceLg,
                vertical = Dimens.spaceMd,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (showCategory) {
                val category = operation.categoryName.trim()
                if (category.isNotEmpty()) {
                    Spacer(Modifier.size(Dimens.space2xs))
                    Text(
                        text = category,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.size(Dimens.space2xs))
            Text(
                text = timeText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(Dimens.spaceMd))
        AmountText(
            amountMinor = abs(operation.amountMinor),
            currency = operation.currency,
            income = !operation.isDebit,
            maskable = true,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
internal fun UpdatedCaption(
    lastUpdatedMs: Long?,
    modifier: Modifier = Modifier,
) {
    val updatedText = remember(lastUpdatedMs) {
        MoneyFormat.formatOperationTime(lastUpdatedMs)
    }
    Text(
        text = stringResource(R.string.home_updated, updatedText),
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
