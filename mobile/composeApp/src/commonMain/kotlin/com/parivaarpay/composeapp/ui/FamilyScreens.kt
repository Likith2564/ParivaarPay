@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalResourceApi::class, ExperimentalLayoutApi::class)

package com.parivaarpay.composeapp.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.parivaarpay.composeapp.generated.resources.Res
import com.parivaarpay.composeapp.generated.resources.*
import com.parivaarpay.composeapp.i18n.declineReasonText
import com.parivaarpay.composeapp.i18n.durationText
import com.parivaarpay.composeapp.i18n.errorText
import com.parivaarpay.composeapp.i18n.memberRoleLabel
import com.parivaarpay.composeapp.i18n.reasonText
import com.parivaarpay.composeapp.i18n.riskLevelText
import com.parivaarpay.composeapp.i18n.riskPalette
import com.parivaarpay.composeapp.i18n.roleLabel
import com.parivaarpay.composeapp.i18n.safetyDetailText
import com.parivaarpay.composeapp.i18n.safetyKindText
import com.parivaarpay.composeapp.i18n.statusPalette
import com.parivaarpay.composeapp.i18n.statusText
import com.parivaarpay.composeapp.i18n.validationText
import com.parivaarpay.composeapp.state.FamilyTab
import com.parivaarpay.composeapp.state.FamilyUiState
import com.parivaarpay.composeapp.state.FamilyViewModel
import com.parivaarpay.composeapp.theme.ApplyStatusBarAppearance
import com.parivaarpay.composeapp.theme.BorderSubtle
import com.parivaarpay.composeapp.theme.BrandEmerald100
import com.parivaarpay.composeapp.theme.BrandEmerald50
import com.parivaarpay.composeapp.theme.BrandEmerald700
import com.parivaarpay.composeapp.theme.BrandEmerald900
import com.parivaarpay.composeapp.theme.BrandNavyDeep
import com.parivaarpay.composeapp.theme.InfoBlueBg
import com.parivaarpay.composeapp.theme.InfoBlueBorder
import com.parivaarpay.composeapp.theme.InfoBlueText
import com.parivaarpay.composeapp.theme.LocalReduceMotion
import com.parivaarpay.composeapp.theme.ParivaarPayTheme
import com.parivaarpay.composeapp.theme.ParivaarType
import com.parivaarpay.composeapp.theme.RiskGreenBg
import com.parivaarpay.composeapp.theme.RiskGreenBorder
import com.parivaarpay.composeapp.theme.RiskGreenText
import com.parivaarpay.composeapp.theme.RiskRedBg
import com.parivaarpay.composeapp.theme.RiskRedBorder
import com.parivaarpay.composeapp.theme.RiskRedText
import com.parivaarpay.composeapp.theme.RiskYellowBg
import com.parivaarpay.composeapp.theme.RiskYellowBorder
import com.parivaarpay.composeapp.theme.RiskYellowText
import com.parivaarpay.composeapp.theme.SurfaceCanvas
import com.parivaarpay.composeapp.theme.SurfaceCard
import com.parivaarpay.composeapp.theme.SurfaceSubtle
import com.parivaarpay.composeapp.theme.TextPrimary
import com.parivaarpay.composeapp.theme.TextSecondary
import com.parivaarpay.composeapp.theme.TextTertiary
import com.parivaarpay.composeapp.theme.brandStyle
import com.parivaarpay.shared.data.InviteResult
import com.parivaarpay.shared.data.Member
import com.parivaarpay.shared.data.PaymentRequest
import com.parivaarpay.shared.data.SafetyEvent
import com.parivaarpay.shared.data.Shop
import com.parivaarpay.shared.domain.DeclineCodes
import com.parivaarpay.shared.domain.MemberStatuses
import com.parivaarpay.shared.domain.Money
import com.parivaarpay.shared.domain.RequestStatuses
import com.parivaarpay.shared.domain.RiskLevels
import com.parivaarpay.shared.domain.Roles
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.stringResource

@Composable
fun FamilyModeRoot(vm: FamilyViewModel) {
    val state by vm.state.collectAsState()
    LaunchedEffect(Unit) {
        vm.start()
        while (isActive) {
            delay(2000)
            vm.refresh()
        }
    }
    LaunchedEffect(state.selected?.id, state.fraudOpen) {
        if (state.selected != null || state.fraudOpen) {
            while (isActive) {
                delay(1000)
                vm.tick()
            }
        }
    }
    ApplyStatusBarAppearance(darkChrome = false)
    val reduceMotion = LocalReduceMotion.current
    ParivaarPayTheme {
        val route = when {
            state.invite != null -> "invite"
            state.selected != null -> "detail"
            state.rulesOpen -> "rules"
            state.fraudOpen -> "fraud"
            state.settingsOpen -> "settings"
            else -> "main"
        }
        AnimatedContent(
            targetState = route,
            transitionSpec = {
                screenTransitionSpec(
                    forward = (if (targetState == "main") 0 else 1) >= (if (initialState == "main") 0 else 1),
                    reduceMotion = reduceMotion,
                )
            },
            label = "familyScreen",
        ) { _ ->
            val invite = state.invite
            when {
                invite != null -> InviteScreen(invite, state, vm)
                state.selected != null -> RequestDetailScreen(state, vm)
                state.rulesOpen -> RulesScreen(state, vm)
                state.fraudOpen -> FraudReportScreen(state, vm)
                state.settingsOpen -> SettingsScreen(state, vm)
                else -> FamilyMainScreen(state, vm)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Family Home: branded header + requests / family tabs (spec §5.1)
// ---------------------------------------------------------------------------

@Composable
private fun FamilyMainScreen(state: FamilyUiState, vm: FamilyViewModel) {
    val family = state.family
    val pendingCount = state.requests.count { it.status == RequestStatuses.PENDING }
    val reduceMotion = LocalReduceMotion.current
    val familyName = family?.family?.displayName ?: stringResource(Res.string.app_name)

    Column(modifier = Modifier.fillMaxSize().background(SurfaceCanvas).systemBarsPadding()) {
        BrandHeader(
            modifier = Modifier.padding(horizontal = 20.dp),
            title = stringResource(Res.string.family_header_title, familyName),
            trailing = {
                CircleIconSurface(
                    onClick = { vm.openSettings() },
                    contentDescription = stringResource(Res.string.family_settings_cd),
                    size = 40.dp,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = null,
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ErrorBanner(state.errorCode)
                Crossfade(
                    targetState = state.tab,
                    animationSpec = tween(durationMillis = if (reduceMotion) 0 else 150),
                    label = "familyTab",
                    modifier = Modifier.fillMaxWidth(),
                ) { tab ->
                    when (tab) {
                        FamilyTab.REQUESTS -> RequestsContent(state, vm)
                        FamilyTab.FAMILY -> FamilyTabContent(state, vm)
                        FamilyTab.SHOPS -> ShopsContent(state, vm)
                        FamilyTab.SAFETY -> SafetyContent(state, vm)
                    }
                }
            }
            FamilyBottomBar(
                selected = state.tab,
                pendingCount = pendingCount,
                unackedSafetyCount = state.safetyEvents.count { it.acknowledgedAt == null },
                onSelect = { vm.selectTab(it) },
            )
        }
    }

    if (state.renameTarget != null) RenameMemberDialog(state, vm)
    if (state.removeTarget != null) RemoveMemberDialog(state, vm)
    if (state.shopDialogOpen) ShopDialog(state, vm)
    val deleteTarget = state.shopDeleteTarget
    if (deleteTarget != null) ShopDeleteDialog(deleteTarget, state, vm)
}

@Composable
private fun FamilyBottomBar(
    selected: FamilyTab,
    pendingCount: Int,
    unackedSafetyCount: Int,
    onSelect: (FamilyTab) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().background(SurfaceCard)) {
        Hairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FamilyNavItem(
                selected = selected == FamilyTab.REQUESTS,
                label = stringResource(Res.string.family_requests_tab),
                badge = pendingCount,
                onClick = { onSelect(FamilyTab.REQUESTS) },
            ) { color ->
                RequestsGlyph(tint = color, modifier = Modifier.size(22.dp))
            }
            FamilyNavItem(
                selected = selected == FamilyTab.FAMILY,
                label = stringResource(Res.string.family_family_tab),
                badge = 0,
                onClick = { onSelect(FamilyTab.FAMILY) },
            ) { color ->
                PeopleGlyph(tint = color, modifier = Modifier.size(22.dp))
            }
            FamilyNavItem(
                selected = selected == FamilyTab.SHOPS,
                label = stringResource(Res.string.family_shops_tab),
                badge = 0,
                onClick = { onSelect(FamilyTab.SHOPS) },
            ) { color ->
                StorefrontGlyph(tint = color, modifier = Modifier.size(22.dp))
            }
            FamilyNavItem(
                selected = selected == FamilyTab.SAFETY,
                label = stringResource(Res.string.family_alerts_tab),
                badge = unackedSafetyCount,
                onClick = { onSelect(FamilyTab.SAFETY) },
            ) { color ->
                ShieldGlyph(tint = color, check = false, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun RowScope.FamilyNavItem(
    selected: Boolean,
    label: String,
    badge: Int,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val color = if (selected) BrandEmerald700 else TextTertiary
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .weight(1f)
            .pressScale(interactionSource)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) BrandEmerald50 else Color.Transparent)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            icon(color)
            if (badge > 0) {
                Surface(
                    shape = CircleShape,
                    color = RiskRedText,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-6).dp),
                ) {
                    Text(
                        text = badge.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun requestTimeText(isoTimestamp: String, vm: FamilyViewModel): String {
    val clock = vm.formatClockTime(isoTimestamp).ifBlank { vm.formatTime(isoTimestamp) }
    return when (vm.dayOffsetFromToday(isoTimestamp)) {
        0 -> "${stringResource(Res.string.time_today)}, $clock"
        1 -> "${stringResource(Res.string.time_yesterday)}, $clock"
        else -> vm.formatTime(isoTimestamp)
    }
}

@Composable
private fun RequestsContent(state: FamilyUiState, vm: FamilyViewModel) {
    if (state.loading && state.requests.isEmpty()) {
        LoadingView(message = stringResource(Res.string.loading))
        return
    }
    val pending = state.requests.filter { it.status == RequestStatuses.PENDING }
    val history = state.requests.filter { it.status != RequestStatuses.PENDING }

    Column(
        modifier = Modifier.animateContentSize(tween(220)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (pending.isNotEmpty()) {
            SectionLabel(stringResource(Res.string.family_needs_approval, pending.size))
            for (req in pending) {
                AnimatedListRow(itemKey = req.id) {
                    PendingRequestCard(req, vm)
                }
            }
        } else {
            EmptyRequestsCard()
        }

        if (state.requests.isEmpty()) {
            return@Column
        }

        if (history.isNotEmpty()) {
            SectionLabel(
                text = stringResource(Res.string.family_recent_activity),
                modifier = Modifier.padding(top = if (pending.isNotEmpty()) 4.dp else 0.dp),
            )
            AppCard(radius = 18.dp, contentPadding = 0.dp) {
                Column(modifier = Modifier.animateContentSize(tween(220))) {
                    history.forEachIndexed { index, req ->
                        AnimatedListRow(itemKey = req.id) {
                            ActivityRow(req, vm, onClick = { vm.selectRequest(req.id) })
                        }
                        if (index < history.lastIndex) {
                            Hairline(Modifier.padding(horizontal = 14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyRequestsCard() {
    AppCard(radius = 20.dp, contentPadding = 24.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(shape = CircleShape, color = SurfaceSubtle, modifier = Modifier.size(54.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    RequestsGlyph(tint = TextTertiary, modifier = Modifier.size(26.dp))
                }
            }
            Text(
                text = stringResource(Res.string.no_requests),
                style = MaterialTheme.typography.titleMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PendingRequestCard(req: PaymentRequest, vm: FamilyViewModel) {
    val palette = riskPalette(req.riskLevel)
    val ctaColor = when (req.riskLevel) {
        RiskLevels.RED -> RiskRedText
        RiskLevels.YELLOW -> RiskYellowText
        else -> BrandEmerald700
    }
    AppCard(
        radius = 20.dp,
        contentPadding = 0.dp,
        borderColor = BorderSubtle,
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(palette.foreground),
            )
            Column(
                modifier = Modifier.weight(1f).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RiskBadge(req.riskLevel)
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = requestTimeText(req.createdAt, vm),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary,
                        maxLines = 1,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = req.payeeName ?: req.payeeVpa,
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PayeeBadge(isMerchant = req.isMerchant)
                            Text(
                                text = stringResource(Res.string.request_requested_by, vm.requesterName(req)),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }
                    MoneyText(
                        paise = req.amountPaise,
                        style = brandStyle(ParivaarType.AmountCard),
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (req.riskReasons.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.background,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (reason in req.riskReasons.take(2)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 6.dp)
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(palette.foreground),
                                    )
                                    Text(
                                        text = reasonText(reason.code, reason.params),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.foreground,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
                PrimaryButton(
                    text = stringResource(Res.string.btn_review_pay),
                    onClick = { vm.selectRequest(req.id) },
                    color = ctaColor,
                    icon = Icons.AutoMirrored.Filled.ArrowForward,
                )
            }
        }
    }
}

@Composable
private fun ActivityRow(req: PaymentRequest, vm: FamilyViewModel, onClick: () -> Unit) {
    val palette = statusPalette(req.status)
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val icon = when (req.status) {
        RequestStatuses.PAID -> Icons.Filled.Check
        RequestStatuses.FAILED, RequestStatuses.DECLINED -> Icons.Filled.Close
        RequestStatuses.UNCONFIRMED -> Icons.Filled.Warning
        RequestStatuses.PENDING, RequestStatuses.APPROVING -> Icons.Filled.Info
        else -> Icons.Filled.Close
    }
    Surface(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth().pressScale(interactionSource),
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = palette.background,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = palette.foreground, modifier = Modifier.size(16.dp))
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = req.payeeName ?: req.payeeVpa,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${vm.requesterName(req)} · ${statusText(req.status)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (req.status == RequestStatuses.PAID) RiskGreenText else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MoneyText(
                    paise = req.amountPaise,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = requestTimeText(req.createdAt, vm),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FamilyTabContent(state: FamilyUiState, vm: FamilyViewModel) {
    val family = state.family
    var invitePickerOpen by remember { mutableStateOf(false) }
    var actionMember by remember { mutableStateOf<Member?>(null) }
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.animateContentSize(tween(220)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (family != null) {
                AppCard(
                    radius = 18.dp,
                    contentPadding = 16.dp,
                    containerColor = BrandEmerald50,
                    borderColor = BrandEmerald100,
                    onClick = if (vm.isAdmin()) ({ vm.openRules() }) else null,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = SurfaceCard,
                            border = BorderStroke(1.dp, BrandEmerald100),
                            modifier = Modifier.size(42.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                ShieldGlyph(tint = BrandEmerald700, check = true, modifier = Modifier.size(22.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(Res.string.family_rules_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = BrandEmerald900,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(Res.string.family_rules_limit, Money.formatIndian(family.rules.maxAmountPaise)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = BrandEmerald900.copy(alpha = 0.74f),
                            )
                            val cosign = family.rules.cosignThresholdPaise
                            if (cosign != null) {
                                Text(
                                    text = stringResource(Res.string.family_rules_cosign, Money.formatIndian(cosign)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BrandEmerald900.copy(alpha = 0.74f),
                                )
                            }
                            val codeWord = family.rules.codeWordHint
                            if (!codeWord.isNullOrBlank()) {
                                Text(
                                    text = stringResource(Res.string.family_rules_code_word, codeWord),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BrandEmerald900.copy(alpha = 0.74f),
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(Res.string.family_rules_code_word_add),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BrandEmerald900,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = stringResource(Res.string.family_rules_code_word_add_help),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BrandEmerald900.copy(alpha = 0.74f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            ErrorBanner(state.actionErrorCode)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionLabel(
                    text = stringResource(Res.string.family_members_title),
                    modifier = Modifier.weight(1f).padding(top = 2.dp),
                )
                if (vm.isAdmin()) {
                    TextLinkButton(
                        text = stringResource(Res.string.btn_invite),
                        onClick = { invitePickerOpen = true },
                        enabled = !state.inviteBusy,
                    )
                }
            }
            val members = family?.members.orEmpty()
            if (members.isNotEmpty()) {
                AppCard(radius = 18.dp, contentPadding = 0.dp) {
                    Column(modifier = Modifier.animateContentSize(tween(220))) {
                        members.forEachIndexed { index, member ->
                            AnimatedListRow(itemKey = member.id) {
                                MemberRow(member, state, vm, onClick = { actionMember = member })
                            }
                            if (index < members.lastIndex) {
                                Hairline(Modifier.padding(horizontal = 14.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    if (invitePickerOpen) {
        InvitePickerDialog(state, vm, onDismiss = { invitePickerOpen = false })
    }
    val selected = actionMember
    if (selected != null) {
        MemberActionsDialog(selected, state, vm, onDismiss = { actionMember = null })
    }
}

@Composable
private fun InvitePickerDialog(state: FamilyUiState, vm: FamilyViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!state.inviteBusy) onDismiss() },
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(CardRadius),
        title = {
            Text(
                text = stringResource(Res.string.btn_invite),
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(Res.string.invite_choose_label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                if (state.inviteBusy) {
                    LoadingView(message = stringResource(Res.string.please_wait))
                } else {
                    PrimaryButton(
                        text = stringResource(Res.string.btn_invite_approver),
                        onClick = { vm.createInvite(Roles.APPROVER) },
                        enabled = !state.inviteBusy,
                        minHeight = 48.dp,
                    )
                    SecondaryButton(
                        text = stringResource(Res.string.btn_invite_protected),
                        onClick = { vm.createInvite(Roles.PROTECTED) },
                        enabled = !state.inviteBusy,
                        minHeight = 48.dp,
                    )
                }
                ErrorBanner(state.inviteErrorCode)
            }
        },
        confirmButton = {},
        dismissButton = {
            TextLinkButton(
                text = stringResource(Res.string.cancel),
                onClick = onDismiss,
                enabled = !state.inviteBusy,
                color = TextSecondary,
            )
        },
    )
}

@Composable
private fun MemberActionsDialog(member: Member, state: FamilyUiState, vm: FamilyViewModel, onDismiss: () -> Unit) {
    val canEdit = member.status != MemberStatuses.REMOVED &&
        (member.id == state.me?.id && state.me?.status == MemberStatuses.ACTIVE || vm.isAdmin())
    val canRemove = vm.isAdmin() && member.id != state.me?.id && member.status != MemberStatuses.REMOVED
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(CardRadius),
        title = {
            Text(
                text = member.displayName,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = memberRoleLabel(member.role),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                if (canEdit) {
                    SecondaryButton(
                        text = stringResource(Res.string.btn_edit),
                        onClick = {
                            onDismiss()
                            vm.openRenameMember(member)
                        },
                        enabled = !state.memberBusy,
                        minHeight = 48.dp,
                    )
                }
                if (canRemove) {
                    SecondaryButton(
                        text = stringResource(Res.string.btn_remove),
                        onClick = {
                            onDismiss()
                            vm.openRemoveMember(member)
                        },
                        enabled = !state.memberBusy,
                        contentColor = RiskRedText,
                        minHeight = 48.dp,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextLinkButton(
                text = stringResource(Res.string.cancel),
                onClick = onDismiss,
                enabled = !state.memberBusy,
                color = TextSecondary,
            )
        },
    )
}

@Composable
private fun roleColors(role: String): Triple<Color, Color, Color> = when (role) {
    Roles.ADMIN -> Triple(BrandEmerald50, BrandEmerald100, BrandEmerald700)
    Roles.APPROVER -> Triple(InfoBlueBg, InfoBlueBorder, InfoBlueText)
    else -> Triple(RiskYellowBg, RiskYellowBorder, RiskYellowText)
}

@Composable
private fun MemberRow(member: Member, state: FamilyUiState, vm: FamilyViewModel, onClick: () -> Unit) {
    val pending = member.status == MemberStatuses.PENDING_CONFIRMATION
    val colors = roleColors(member.role)
    val initial = member.displayName.firstOrNull()?.uppercase() ?: ""
    val canEdit = member.status != MemberStatuses.REMOVED &&
        (member.id == state.me?.id && state.me?.status == MemberStatuses.ACTIVE || vm.isAdmin())
    val canRemove = vm.isAdmin() && member.id != state.me?.id && member.status != MemberStatuses.REMOVED
    val actionable = canEdit || canRemove
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interactionSource, enabled = actionable)
            .then(
                if (actionable) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClick()
                        },
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = colors.first,
                border = BorderStroke(1.dp, colors.second),
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.third,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = member.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = memberRoleLabel(member.role),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            if (pending) {
                StatusPill(
                    text = stringResource(Res.string.member_pending_chip),
                    background = RiskYellowBg,
                    foreground = RiskYellowText,
                    borderColor = RiskYellowBorder,
                )
            }
        }
        if (vm.isAdmin() && pending) {
            PrimaryButton(
                text = stringResource(Res.string.btn_confirm_member),
                onClick = { vm.confirmMember(member.id) },
                enabled = !state.busy,
                minHeight = 48.dp,
                icon = Icons.Filled.Check,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Invite screen
// ---------------------------------------------------------------------------

@Composable
private fun InviteScreen(invite: InviteResult, state: FamilyUiState, vm: FamilyViewModel) {
    val title = stringResource(
        if (invite.role == Roles.PROTECTED) Res.string.invite_title_protected
        else Res.string.invite_title_approver,
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ScreenTopBar(title = title, onBack = { vm.closeInvite() })
        Text(
            text = stringResource(Res.string.invite_instructions),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        AppCard(radius = 22.dp, contentPadding = 20.dp) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                QrCode(content = invite.url, modifier = Modifier.size(240.dp))
            }
        }
        Surface(
            shape = RoundedCornerShape(50),
            color = SurfaceSubtle,
            border = BorderStroke(1.dp, BorderSubtle),
        ) {
            Text(
                text = stringResource(Res.string.invite_expires, vm.formatTime(invite.expiresAt)),
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
        ErrorBanner(state.inviteErrorCode)
        PrimaryButton(
            text = stringResource(Res.string.btn_copy_link),
            onClick = { vm.copyInviteLink() },
        )
        SecondaryButton(
            text = stringResource(Res.string.btn_share_link),
            onClick = { vm.shareInviteLink() },
        )
    }
}

// ---------------------------------------------------------------------------
// Request detail & approval (spec §5.2, F-APR-04 red risk gating)
// ---------------------------------------------------------------------------

@Composable
private fun RequestDetailScreen(state: FamilyUiState, vm: FamilyViewModel) {
    val req = state.selected ?: return
    val isRed = req.riskLevel == RiskLevels.RED
    val requesterName = vm.requesterName(req)
    val holderName = req.lockHolderDisplayName?.takeIf { it.isNotBlank() } ?: vm.memberName(req.lockHolderId)
    val risk = riskPalette(req.riskLevel)
    val status = statusPalette(req.status)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircleIconSurface(onClick = { vm.closeDetail() }, size = 42.dp) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(Res.string.cd_back),
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = stringResource(Res.string.request_detail_title),
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Hero amount summary
            AppCard(radius = 22.dp, contentPadding = 18.dp) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusPill(
                            text = statusText(req.status),
                            background = status.background,
                            foreground = status.foreground,
                            borderColor = status.border,
                        )
                        RiskBadge(req.riskLevel)
                    }
                    Spacer(Modifier.height(4.dp))
                    MoneyText(
                        paise = req.amountPaise,
                        style = brandStyle(ParivaarType.FamilyAmountLarge),
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = req.payeeName ?: req.payeeVpa,
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PayeeBadge(isMerchant = req.isMerchant)
                        Surface(shape = RoundedCornerShape(8.dp), color = SurfaceSubtle) {
                            Text(
                                text = req.payeeVpa,
                                style = brandStyle(ParivaarType.VpaMono),
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Hairline()
                    Text(
                        text = stringResource(Res.string.request_requested_by, requesterName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(
                        text = stringResource(Res.string.request_time, vm.formatTime(req.createdAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            if (req.status == RequestStatuses.PAID) {
                AppCard(containerColor = RiskGreenBg, borderColor = RiskGreenBorder, radius = 18.dp, contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = RiskGreenText,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(Res.string.request_paid_at, vm.formatTime(req.updatedAt)),
                                style = MaterialTheme.typography.titleMedium,
                                color = RiskGreenText,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (!req.upiTxnRef.isNullOrBlank()) {
                            Text(
                                text = stringResource(Res.string.request_utr, req.upiTxnRef.orEmpty()),
                                style = brandStyle(ParivaarType.VpaMono),
                                color = TextPrimary,
                            )
                        }
                        val approver = vm.approverName(req)
                        if (approver.isNotBlank()) {
                            Text(
                                text = stringResource(Res.string.request_paid_by, approver),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            }

            if (req.status == RequestStatuses.PAID) {
                SecondaryButton(
                    text = stringResource(Res.string.btn_report_fraud),
                    onClick = { vm.openFraudReportForRequest(req) },
                    contentColor = RiskRedText,
                    icon = Icons.Filled.Warning,
                )
            }

            if (req.status == RequestStatuses.DECLINED) {
                AppCard(containerColor = RiskRedBg, borderColor = RiskRedBorder, radius = 18.dp, contentPadding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = declineReasonText(req.declineReasonCode ?: ""),
                            style = MaterialTheme.typography.titleMedium,
                            color = RiskRedText,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (!req.declineNote.isNullOrBlank()) {
                            Text(
                                text = req.declineNote.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            }

            // Risk explanation: plain-language reasons from codes + params
            if (req.status == RequestStatuses.PENDING || req.status == RequestStatuses.APPROVING || isRed || req.riskReasons.isNotEmpty()) {
                AppCard(
                    containerColor = risk.background,
                    borderColor = risk.border,
                    radius = 18.dp,
                    contentPadding = 14.dp,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            RiskBadge(req.riskLevel)
                            Text(
                                text = stringResource(Res.string.request_score, req.riskScore),
                                style = MaterialTheme.typography.labelMedium,
                                color = risk.foreground,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        for (reason in req.riskReasons) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 7.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(risk.foreground),
                                )
                                Text(
                                    text = reasonText(reason.code, reason.params),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                if (reason.points > 0) {
                                    Text(
                                        text = stringResource(Res.string.risk_points, reason.points),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = risk.foreground,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Errors and in-flight notices
            val actionError = state.actionErrorCode
            if (actionError != null) {
                if (actionError == "LOCK_HELD" && !state.lockHolderName.isNullOrBlank()) {
                    NoticeBanner(stringResource(Res.string.lock_held_by, state.lockHolderName.orEmpty()))
                } else {
                    ErrorBanner(actionError)
                }
            }
            if (req.status == RequestStatuses.APPROVING && req.lockHolderId != null && req.lockHolderId != vm.actorId()) {
                val holderDisplay = holderName.ifBlank { stringResource(Res.string.status_approving) }
                NoticeBanner(stringResource(Res.string.lock_held_by, holderDisplay))
            }
            if (req.lockHolderId == vm.actorId() && req.status == RequestStatuses.APPROVING && req.launchedAt == null) {
                NoticeBanner(stringResource(Res.string.lock_holder_you))
            }

            if (req.status == RequestStatuses.UNCONFIRMED && vm.needsConfirmSelected()) {
                AppCard(
                    containerColor = RiskYellowBg,
                    borderColor = RiskYellowBorder,
                    radius = 18.dp,
                    contentPadding = 16.dp,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Filled.Warning,
                                contentDescription = null,
                                tint = RiskYellowText,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(Res.string.confirm_dialog_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = stringResource(Res.string.confirm_dialog_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        PrimaryButton(
                            text = stringResource(Res.string.btn_confirm_yes),
                            onClick = { vm.confirm(true) },
                            enabled = !state.busy,
                        )
                        SecondaryButton(
                            text = stringResource(Res.string.btn_confirm_no),
                            onClick = { vm.confirm(false) },
                            enabled = !state.busy,
                            contentColor = RiskRedText,
                        )
                    }
                }
            }
        }

        // Pinned action dock for pending/approving requests
        if (req.status == RequestStatuses.PENDING || req.status == RequestStatuses.APPROVING) {
            Surface(color = SurfaceCard, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Hairline()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 12.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ApprovalActions(state, req, vm, isRed, requesterName)
                    }
                }
            }
        }
    }

    if (state.showDeclineDialog) {
        DeclineDialog(
            onDismiss = { vm.closeDeclineDialog() },
            onSubmit = { reason, note -> vm.decline(reason, note) },
        )
    }
    if (state.showConfirmPrompt && req.status == RequestStatuses.UNCONFIRMED) {
        var txnRef by remember(req.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { vm.dismissConfirmPrompt() },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(CardRadius),
            title = {
                Text(
                    text = stringResource(Res.string.confirm_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(Res.string.confirm_dialog_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    AppTextField(
                        value = txnRef,
                        onValueChange = { txnRef = it },
                        label = stringResource(Res.string.confirm_txn_ref_hint),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrimaryButton(
                        text = stringResource(Res.string.btn_confirm_yes),
                        onClick = { vm.confirm(true, txnRef) },
                        enabled = !state.busy,
                    )
                    SecondaryButton(
                        text = stringResource(Res.string.btn_confirm_no),
                        onClick = { vm.confirm(false) },
                        enabled = !state.busy,
                        contentColor = RiskRedText,
                    )
                    TextLinkButton(
                        text = stringResource(Res.string.btn_confirm_unsure),
                        onClick = { vm.dismissConfirmPrompt() },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        color = TextSecondary,
                    )
                }
            },
            dismissButton = {},
        )
    }
    val fallback = state.upiFallback
    if (fallback != null) {
        AlertDialog(
            onDismissRequest = { vm.dismissUpiFallback() },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(CardRadius),
            title = {
                Text(
                    text = stringResource(Res.string.upi_no_app_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(Res.string.upi_no_app_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    AppCard(containerColor = SurfaceSubtle, borderColor = BorderSubtle, radius = 14.dp, contentPadding = 12.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SectionLabel(stringResource(Res.string.payee_vpa_label))
                            Text(
                                text = fallback.payeeVpa,
                                style = brandStyle(ParivaarType.VpaMono),
                                color = TextPrimary,
                            )
                            MoneyText(
                                paise = fallback.amountPaise,
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PrimaryButton(
                        text = stringResource(Res.string.btn_copy_details),
                        onClick = { vm.copyUpiDetails() },
                    )
                    TextLinkButton(
                        text = stringResource(Res.string.close),
                        onClick = { vm.dismissUpiFallback() },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        color = TextSecondary,
                    )
                }
            },
            dismissButton = {},
        )
    }
}

@Composable
private fun ColumnScope.ApprovalActions(
    state: FamilyUiState,
    req: PaymentRequest,
    vm: FamilyViewModel,
    isRed: Boolean,
    requesterName: String,
) {
    val blocks = vm.cosignBlocksSelected()
    val canCosign = vm.canCosignSelected()
    val canDecline = vm.canDeclineSelected()
    val canRelease = vm.canReleaseSelected()
    val satisfied = vm.redGateSatisfied()
    val remaining = vm.redGateRemainingSeconds()
    val resumingLock = vm.canLaunchOwnLock()

    if (req.status == RequestStatuses.PENDING) {
        if (blocks) {
            AppCard(
                containerColor = RiskYellowBg,
                borderColor = RiskYellowBorder,
                radius = 16.dp,
                contentPadding = 14.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(Res.string.error_cosign_required),
                        style = MaterialTheme.typography.bodyMedium,
                        color = RiskYellowText,
                    )
                    if (canCosign) {
                        PrimaryButton(
                            text = stringResource(Res.string.btn_cosign),
                            onClick = { vm.cosign() },
                            enabled = !state.busy,
                            icon = Icons.Filled.Check,
                        )
                    }
                }
            }
        } else if (isRed && !satisfied) {
            PrimaryButton(
                text = stringResource(Res.string.btn_call_maa_first, requesterName),
                onClick = { vm.callRequester() },
                color = InfoBlueText,
                icon = Icons.Filled.Call,
            )
            Text(
                text = stringResource(Res.string.red_gate_wait, remaining),
                style = MaterialTheme.typography.bodySmall,
                color = RiskRedText,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SecondaryButton(
                    text = stringResource(Res.string.btn_decline),
                    onClick = { vm.openDeclineDialog() },
                    enabled = !state.busy && canDecline,
                    contentColor = RiskRedText,
                    minHeight = 48.dp,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                SecondaryButton(
                    text = stringResource(Res.string.btn_pay_anyway_countdown, formatCountdown(remaining)),
                    onClick = {},
                    enabled = false,
                    minHeight = 48.dp,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        } else if (vm.canApproveSelected()) {
            if (isRed) {
                Text(
                    text = stringResource(Res.string.red_gate_unlocked),
                    style = MaterialTheme.typography.bodySmall,
                    color = RiskGreenText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            PrimaryButton(
                text = stringResource(Res.string.btn_pay_with_upi),
                onClick = { vm.payWithUpi() },
                enabled = !state.busy,
                isLoading = state.busy,
                icon = Icons.AutoMirrored.Filled.ArrowForward,
            )
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SecondaryButton(
                    text = stringResource(Res.string.btn_call_maa, requesterName),
                    onClick = { vm.callRequester() },
                    icon = Icons.Filled.Call,
                    enabled = !state.busy,
                    minHeight = 48.dp,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                if (canDecline) {
                    SecondaryButton(
                        text = stringResource(Res.string.btn_decline),
                        onClick = { vm.openDeclineDialog() },
                        enabled = !state.busy,
                        contentColor = RiskRedText,
                        minHeight = 48.dp,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        } else if (canDecline) {
            SecondaryButton(
                text = stringResource(Res.string.btn_decline),
                onClick = { vm.openDeclineDialog() },
                enabled = !state.busy,
                contentColor = RiskRedText,
            )
        }
    }

    if (req.status == RequestStatuses.APPROVING) {
        if (resumingLock) {
            PrimaryButton(
                text = stringResource(Res.string.btn_pay_with_upi),
                onClick = { vm.payWithUpi() },
                enabled = !state.busy,
                icon = Icons.AutoMirrored.Filled.ArrowForward,
            )
        }
        if (canRelease) {
            SecondaryButton(
                text = stringResource(Res.string.btn_release_lock),
                onClick = { vm.releaseLock() },
                enabled = !state.busy,
            )
        }
        if (!resumingLock && canDecline) {
            SecondaryButton(
                text = stringResource(Res.string.btn_decline),
                onClick = { vm.openDeclineDialog() },
                enabled = !state.busy,
                contentColor = RiskRedText,
            )
        }
        if (!canRelease && req.lockHolderId == vm.actorId() && vm.canApproveSelected()) {
            if (!resumingLock) {
                SecondaryButton(
                    text = stringResource(Res.string.btn_call_maa, requesterName),
                    onClick = { vm.callRequester() },
                    icon = Icons.Filled.Call,
                )
            }
        }
    }
}

private fun formatCountdown(seconds: Int): String {
    val safe = if (seconds < 0) 0 else seconds
    val mins = safe / 60
    val secs = safe % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}

// ---------------------------------------------------------------------------
// Dialogs
// ---------------------------------------------------------------------------

@Composable
private fun DeclineDialog(onDismiss: () -> Unit, onSubmit: (String, String) -> Unit) {
    var selected by remember { mutableStateOf(DeclineCodes.SUSPICIOUS) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(CardRadius),
        title = {
            Text(
                text = stringResource(Res.string.decline_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (code in DeclineCodes.all) {
                    val isSelected = code == selected
                    Surface(
                        onClick = { selected = code },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) BrandEmerald50 else SurfaceCard,
                        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) BrandEmerald700 else BorderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, if (isSelected) BrandEmerald700 else TextTertiary, CircleShape)
                                    .padding(4.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) BrandEmerald700 else Color.Transparent),
                            )
                            Text(
                                text = declineReasonText(code),
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                AppTextField(
                    value = note,
                    onValueChange = { if (it.length <= 200) note = it },
                    label = stringResource(Res.string.decline_note_hint),
                    singleLine = false,
                    maxLines = 3,
                )
            }
        },
        confirmButton = {
            PrimaryButton(
                text = stringResource(Res.string.btn_submit_decline),
                onClick = { onSubmit(selected, note) },
                color = RiskRedText,
            )
        },
        dismissButton = {
            TextLinkButton(
                text = stringResource(Res.string.cancel),
                onClick = onDismiss,
                color = TextSecondary,
            )
        },
    )
}

// ---------------------------------------------------------------------------
// Rules editor (F-APR-07, F-SAFE-06)
// ---------------------------------------------------------------------------

private fun paiseToInput(paise: Long?): String {
    if (paise == null) return ""
    val rupees = paise / 100L
    val frac = (paise % 100L).toInt()
    return if (frac == 0) rupees.toString() else "$rupees.${frac.toString().padStart(2, '0')}"
}

@Composable
private fun FamilySectionHeader(title: String, subtitle: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
        }
    }
}

@Composable
private fun RulesScreen(state: FamilyUiState, vm: FamilyViewModel) {
    val rules = state.family?.rules
    var maxRupees by remember(rules?.updatedAt) { mutableStateOf(paiseToInput(rules?.maxAmountPaise)) }
    var cosignRupees by remember(rules?.updatedAt) { mutableStateOf(paiseToInput(rules?.cosignThresholdPaise)) }
    var codeWord by remember(rules?.updatedAt) { mutableStateOf(rules?.codeWordHint ?: "") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenTopBar(title = stringResource(Res.string.rules_title), onBack = { vm.closeRules() })
        Text(
            text = stringResource(Res.string.rules_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )
        AppCard(radius = 20.dp, contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppTextField(
                    value = maxRupees,
                    onValueChange = { maxRupees = it.take(10) },
                    label = stringResource(Res.string.rules_max_label),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = stringResource(Res.string.rules_max_help),
                )
                AppTextField(
                    value = cosignRupees,
                    onValueChange = { cosignRupees = it.take(10) },
                    label = stringResource(Res.string.rules_cosign_label),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = stringResource(Res.string.rules_cosign_help),
                )
                AppTextField(
                    value = codeWord,
                    onValueChange = { if (it.length <= 100) codeWord = it },
                    label = stringResource(Res.string.rules_codeword_label),
                    supportingText = stringResource(Res.string.rules_codeword_help),
                )
            }
        }
        ValidationBanner(validationText(state.rulesValidationKey))
        ErrorBanner(state.rulesErrorCode)
        if (state.rulesSaved) SuccessBanner(stringResource(Res.string.rules_saved))
        PrimaryButton(
            text = stringResource(Res.string.rules_save),
            onClick = { vm.saveRules(maxRupees, cosignRupees, codeWord) },
            enabled = !state.rulesBusy,
        )
    }
}

// ---------------------------------------------------------------------------
// Shops tab (F-SHOP, D-17)
// ---------------------------------------------------------------------------

@Composable
private fun ShopsContent(state: FamilyUiState, vm: FamilyViewModel) {
    val admin = vm.isAdmin()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FamilySectionHeader(
            title = stringResource(Res.string.shops_family_title),
            subtitle = null,
        )
        ErrorBanner(state.shopsErrorCode)
        when {
            state.shopsLoading && !state.shopsLoaded -> {
                LoadingView(message = stringResource(Res.string.loading))
            }
            state.shops.isEmpty() -> {
                AppCard(radius = 20.dp, contentPadding = 20.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(shape = CircleShape, color = SurfaceSubtle, modifier = Modifier.size(54.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                StorefrontGlyph(tint = TextTertiary, modifier = Modifier.size(26.dp))
                            }
                        }
                        Text(
                            text = stringResource(Res.string.shops_empty_family),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                        if (admin) {
                            PrimaryButton(
                                text = stringResource(Res.string.btn_add_shop),
                                onClick = { vm.openAddShop() },
                                enabled = !state.shopBusy,
                                minHeight = 48.dp,
                            )
                        }
                    }
                }
            }
            else -> {
                AppCard(radius = 20.dp, contentPadding = 0.dp) {
                    Column(modifier = Modifier.animateContentSize(tween(220))) {
                        state.shops.forEachIndexed { index, shop ->
                            AnimatedListRow(itemKey = shop.id) {
                                ShopRow(shop, state, vm)
                            }
                            if (index < state.shops.lastIndex) {
                                Hairline(Modifier.padding(horizontal = 14.dp))
                            }
                        }
                    }
                }
                if (admin) {
                    PrimaryButton(
                        text = stringResource(Res.string.btn_add_shop),
                        onClick = { vm.openAddShop() },
                        enabled = !state.shopBusy,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShopRow(shop: Shop, state: FamilyUiState, vm: FamilyViewModel) {
    val admin = vm.isAdmin()
    val memberName = vm.memberName(shop.forMemberId)
    val title = shop.localLabel?.takeIf { it.isNotBlank() }
        ?: shop.payeeName?.takeIf { it.isNotBlank() }
        ?: shop.vpa
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = BrandEmerald50,
                border = BorderStroke(1.dp, BrandEmerald100),
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    StorefrontGlyph(tint = BrandEmerald700, modifier = Modifier.size(22.dp))
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = shop.vpa,
                    style = brandStyle(ParivaarType.VpaMono),
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PayeeBadge(isMerchant = shop.isMerchant == true)
                    if (memberName.isNotBlank()) {
                        Text(
                            text = stringResource(Res.string.shops_for, memberName),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiary,
                        )
                    }
                }
            }
        }
        if (admin) {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryButton(
                    text = stringResource(Res.string.btn_edit),
                    onClick = { vm.openEditShop(shop) },
                    enabled = !state.shopBusy,
                    minHeight = 48.dp,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                SecondaryButton(
                    text = stringResource(Res.string.btn_remove),
                    onClick = { vm.askDeleteShop(shop) },
                    enabled = !state.shopBusy,
                    contentColor = RiskRedText,
                    minHeight = 48.dp,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun ShopDialog(state: FamilyUiState, vm: FamilyViewModel) {
    val editing = state.editingShop
    val members = vm.shopMembers()
    var forMemberId by remember(editing?.id) {
        mutableStateOf(editing?.forMemberId ?: state.shopForMemberId ?: members.firstOrNull()?.id)
    }
    var vpa by remember(editing?.id) { mutableStateOf(editing?.vpa ?: "") }
    var payeeName by remember(editing?.id) { mutableStateOf(editing?.payeeName ?: "") }
    var localLabel by remember(editing?.id) { mutableStateOf(editing?.localLabel ?: "") }
    var isMerchant by remember(editing?.id) { mutableStateOf(editing?.isMerchant == true) }

    AlertDialog(
        onDismissRequest = { if (!state.shopBusy) vm.closeShopDialog() },
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(CardRadius),
        title = {
            Text(
                text = stringResource(if (editing == null) Res.string.shops_add_title else Res.string.shops_edit_title),
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (editing == null && members.size > 1) {
                    Text(
                        text = stringResource(Res.string.field_shop_for),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (m in members) {
                            val selected = m.id == forMemberId
                            Surface(
                                onClick = { forMemberId = m.id },
                                shape = RoundedCornerShape(50),
                                color = if (selected) BrandEmerald50 else SurfaceCard,
                                border = BorderStroke(1.dp, if (selected) BrandEmerald700 else BorderSubtle),
                            ) {
                                Text(
                                    text = m.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) BrandEmerald700 else TextPrimary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
                AppTextField(
                    value = vpa,
                    onValueChange = { vpa = it.take(100) },
                    label = stringResource(Res.string.field_shop_vpa),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                AppTextField(
                    value = payeeName,
                    onValueChange = { payeeName = it.take(80) },
                    label = stringResource(Res.string.field_shop_payee_name),
                )
                AppTextField(
                    value = localLabel,
                    onValueChange = { localLabel = it.take(40) },
                    label = stringResource(Res.string.field_shop_local_label),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.field_shop_merchant),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = isMerchant,
                        onCheckedChange = { isMerchant = it },
                    )
                }
                ValidationBanner(validationText(state.shopValidationKey))
                ErrorBanner(state.shopErrorCode)
            }
        },
        confirmButton = {
            PrimaryButton(
                text = stringResource(Res.string.btn_save_shop),
                onClick = { vm.saveShop(forMemberId, vpa, payeeName, localLabel, isMerchant) },
                enabled = !state.shopBusy,
                minHeight = 48.dp,
            )
        },
        dismissButton = {
            TextLinkButton(
                text = stringResource(Res.string.cancel),
                onClick = { vm.closeShopDialog() },
                enabled = !state.shopBusy,
                color = TextSecondary,
            )
        },
    )
}

@Composable
private fun ShopDeleteDialog(shop: Shop, state: FamilyUiState, vm: FamilyViewModel) {
    val label = shop.localLabel?.takeIf { it.isNotBlank() }
        ?: shop.payeeName?.takeIf { it.isNotBlank() }
        ?: shop.vpa
    AlertDialog(
        onDismissRequest = { if (!state.shopBusy) vm.dismissDeleteShop() },
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(CardRadius),
        title = {
            Text(
                text = stringResource(Res.string.delete_shop_title),
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(Res.string.delete_shop_body, label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                ErrorBanner(state.shopErrorCode)
            }
        },
        confirmButton = {
            PrimaryButton(
                text = stringResource(Res.string.btn_remove),
                onClick = { vm.confirmDeleteShop() },
                enabled = !state.shopBusy,
                color = RiskRedText,
                minHeight = 48.dp,
            )
        },
        dismissButton = {
            TextLinkButton(
                text = stringResource(Res.string.cancel),
                onClick = { vm.dismissDeleteShop() },
                enabled = !state.shopBusy,
                color = TextSecondary,
            )
        },
    )
}

// ---------------------------------------------------------------------------
// Safety alerts tab (F-SAFE, PRODUCT §11.4)
// ---------------------------------------------------------------------------

@Composable
private fun SafetyContent(state: FamilyUiState, vm: FamilyViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FamilySectionHeader(
            title = stringResource(Res.string.safety_alerts_title),
            subtitle = stringResource(Res.string.safety_alerts_subtitle),
        )
        ErrorBanner(state.safetyErrorCode)
        when {
            state.safetyLoading && state.safetyEvents.isEmpty() -> {
                LoadingView(message = stringResource(Res.string.loading))
            }
            state.safetyEvents.isEmpty() -> {
                AppCard(radius = 20.dp, contentPadding = 20.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(shape = CircleShape, color = SurfaceSubtle, modifier = Modifier.size(54.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                ShieldGlyph(tint = TextTertiary, check = false, modifier = Modifier.size(26.dp))
                            }
                        }
                        Text(
                            text = stringResource(Res.string.safety_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            else -> {
                for (event in state.safetyEvents) {
                    SafetyEventCard(event, state, vm)
                }
            }
        }
    }
}

@Composable
private fun SafetyEventCard(event: SafetyEvent, state: FamilyUiState, vm: FamilyViewModel) {
    val acked = event.acknowledgedAt != null
    val member = vm.memberName(event.memberId)
    val detail = safetyDetailText(event.context)
    val ackedBy = vm.memberName(event.acknowledgedBy)
    AppCard(
        radius = 18.dp,
        contentPadding = 15.dp,
        containerColor = if (acked) SurfaceCard else RiskYellowBg,
        borderColor = if (acked) BorderSubtle else RiskYellowBorder,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (acked) RiskGreenBg else SurfaceCard,
                    border = BorderStroke(1.dp, if (acked) RiskGreenBorder else RiskYellowBorder),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        ShieldGlyph(
                            tint = if (acked) RiskGreenText else RiskYellowText,
                            check = acked,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = safetyKindText(event.kind),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val meta = if (member.isNotBlank()) {
                        "$member · ${vm.formatTime(event.createdAt)}"
                    } else {
                        vm.formatTime(event.createdAt)
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    if (!detail.isNullOrBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                        )
                    }
                }
            }
            if (acked) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = RiskGreenText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (ackedBy.isNotBlank()) {
                            stringResource(Res.string.safety_event_acked, ackedBy)
                        } else {
                            stringResource(Res.string.safety_event_acked_plain)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = RiskGreenText,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                PrimaryButton(
                    text = stringResource(Res.string.safety_event_ack),
                    onClick = { vm.ackSafetyEvent(event.id) },
                    enabled = state.safetyAckBusyId == null,
                    minHeight = 48.dp,
                    icon = Icons.Filled.Check,
                )
            }
            SecondaryButton(
                text = stringResource(Res.string.btn_report_fraud),
                onClick = { vm.openFraudReportForEvent(event) },
                contentColor = RiskRedText,
                minHeight = 48.dp,
                icon = Icons.Filled.Warning,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Fraud report (F-FRAUD-02, PRODUCT §5.7)
// ---------------------------------------------------------------------------

@Composable
private fun FraudReportScreen(state: FamilyUiState, vm: FamilyViewModel) {
    val req = state.fraudRequest
    val event = state.fraudEvent
    val appLabel = vm.upiAppLabel()
    var copied by remember(req?.id, event?.id) { mutableStateOf(false) }

    val lines = mutableListOf<String>()
    if (req != null) {
        lines += stringResource(Res.string.fraud_summary_amount, Money.formatIndian(req.amountPaise))
        lines += stringResource(Res.string.fraud_summary_time, vm.formatTime(req.updatedAt))
        val utr = req.upiTxnRef?.takeIf { it.isNotBlank() }
        lines += stringResource(
            Res.string.fraud_summary_utr,
            utr ?: stringResource(Res.string.fraud_summary_not_available),
        )
        lines += stringResource(Res.string.fraud_summary_vpa, req.payeeVpa)
        val payee = req.payeeName?.takeIf { it.isNotBlank() }
        if (payee != null) lines += stringResource(Res.string.fraud_summary_payee, payee)
        if (!appLabel.isNullOrBlank()) lines += stringResource(Res.string.fraud_summary_app, appLabel)
    }
    if (event != null) {
        lines += stringResource(Res.string.fraud_summary_alert, safetyKindText(event.kind))
        val member = vm.memberName(event.memberId)
        if (member.isNotBlank()) lines += stringResource(Res.string.fraud_summary_member, member)
        val detail = safetyDetailText(event.context)
        if (!detail.isNullOrBlank()) lines += detail
        if (!appLabel.isNullOrBlank()) lines += stringResource(Res.string.fraud_summary_app, appLabel)
    }
    val summaryText = lines.joinToString("\n")
    val elapsed = vm.fraudElapsedSeconds()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ScreenTopBar(title = stringResource(Res.string.fraud_title), onBack = { vm.closeFraudReport() })
            AppCard(
                containerColor = RiskRedBg,
                borderColor = RiskRedBorder,
                radius = 18.dp,
                contentPadding = 14.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = RiskRedText,
                            modifier = Modifier.padding(top = 2.dp).size(20.dp),
                        )
                        Text(
                            text = stringResource(Res.string.fraud_subtitle),
                            style = MaterialTheme.typography.titleMedium,
                            color = RiskRedText,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (elapsed != null) {
                        val label = if (event != null && req == null) {
                            stringResource(Res.string.fraud_time_since_alert, durationText(elapsed))
                        } else {
                            stringResource(Res.string.fraud_time_since, durationText(elapsed))
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleSmall,
                            color = RiskRedText,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 28.dp),
                        )
                    }
                }
            }
            PrimaryButton(
                text = stringResource(Res.string.btn_call_1930),
                onClick = { vm.dialCyberHelpline() },
                color = RiskRedText,
                icon = Icons.Filled.Call,
            )
            Text(
                text = stringResource(Res.string.fraud_call_hint),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            AppCard(radius = 18.dp, contentPadding = 14.dp, containerColor = SurfaceSubtle, borderColor = BorderSubtle) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(stringResource(Res.string.fraud_summary_title))
                    for (line in lines) {
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                        )
                    }
                }
            }
            SecondaryButton(
                text = stringResource(if (copied) Res.string.copied else Res.string.btn_copy_summary),
                onClick = {
                    vm.copyFraudSummary(summaryText)
                    copied = true
                },
                minHeight = 48.dp,
            )
            SecondaryButton(
                text = stringResource(Res.string.btn_open_cyber_portal),
                onClick = { vm.openCyberPortal() },
                minHeight = 48.dp,
            )
            ErrorBanner(state.fraudErrorCode)
            if (state.fraudSubmitted) SuccessBanner(stringResource(Res.string.fraud_logged))
            PrimaryButton(
                text = stringResource(Res.string.btn_log_report),
                onClick = { vm.submitFraudReport() },
                enabled = !state.fraudBusy && !state.fraudSubmitted,
                minHeight = 48.dp,
            )
            Text(
                text = stringResource(Res.string.fraud_help),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Settings (own language, notifications, UPI app, recovery code, about)
// ---------------------------------------------------------------------------

@Composable
private fun SettingsScreen(state: FamilyUiState, vm: FamilyViewModel) {
    val me = state.me
    val memberLocale = state.family?.members?.firstOrNull { it.id == me?.id }?.locale
    val currentLocale = state.settingsSavedLanguage ?: memberLocale ?: vm.currentLocale()
    val upi = vm.upiAppLabel()
    val version = vm.appVersion()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenTopBar(title = stringResource(Res.string.settings_title), onBack = { vm.closeSettings() })
        ErrorBanner(state.settingsErrorCode)
        if (state.settingsSavedLanguage != null) {
            SuccessBanner(stringResource(Res.string.settings_language_saved))
        }
        if (me != null) {
            AppCard(radius = 18.dp, contentPadding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(stringResource(Res.string.settings_account_title))
                    Text(
                        text = stringResource(Res.string.settings_name_label, me.displayName),
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(Res.string.settings_role_label, roleLabel(me.role)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
        }
        AppCard(radius = 18.dp, contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(Res.string.settings_language_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(Res.string.settings_language_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                LanguageOption(
                    label = stringResource(Res.string.language_english),
                    selected = currentLocale == "en",
                    busy = state.settingsBusy,
                    onClick = { vm.setOwnLanguage("en") },
                )
                LanguageOption(
                    label = stringResource(Res.string.language_hindi),
                    selected = currentLocale == "hi",
                    busy = state.settingsBusy,
                    onClick = { vm.setOwnLanguage("hi") },
                )
                LanguageOption(
                    label = stringResource(Res.string.language_kannada),
                    selected = currentLocale == "kn",
                    busy = state.settingsBusy,
                    onClick = { vm.setOwnLanguage("kn") },
                )
            }
        }
        AppCard(radius = 18.dp, contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(Res.string.settings_notifications_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(Res.string.settings_notifications_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    Switch(
                        checked = state.notificationsEnabled,
                        onCheckedChange = { vm.setNotificationsEnabled(it) },
                    )
                }
                SecondaryButton(
                    text = stringResource(Res.string.settings_allow_notifications),
                    onClick = { vm.requestNotificationPermission() },
                    minHeight = 48.dp,
                )
            }
        }
        AppCard(radius = 18.dp, contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(Res.string.settings_upi_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (!upi.isNullOrBlank()) {
                        stringResource(Res.string.settings_upi_current, upi)
                    } else {
                        stringResource(Res.string.settings_upi_none)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                )
                Text(
                    text = stringResource(Res.string.settings_upi_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }
        AppCard(radius = 18.dp, contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(Res.string.settings_recovery_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(Res.string.settings_recovery_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }
        AppCard(radius = 18.dp, contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(Res.string.settings_about_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(Res.string.settings_about_help, version),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun LanguageOption(label: String, selected: Boolean, busy: Boolean, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Surface(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = !busy,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) BrandEmerald50 else SurfaceCard,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) BrandEmerald700 else BorderSubtle),
        modifier = Modifier.fillMaxWidth().pressScale(interactionSource, enabled = !busy),
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(2.dp, if (selected) BrandEmerald700 else TextTertiary, CircleShape)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(if (selected) BrandEmerald700 else Color.Transparent),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = TextPrimary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Member dialogs (F-FAM-06)
// ---------------------------------------------------------------------------

@Composable
private fun RenameMemberDialog(state: FamilyUiState, vm: FamilyViewModel) {
    val target = state.renameTarget ?: return
    var name by remember(target.id) { mutableStateOf(target.displayName) }
    var phoneNumber by remember(target.id) { mutableStateOf(target.phone) }
    AlertDialog(
        onDismissRequest = { if (!state.memberBusy) vm.closeRenameMember() },
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(CardRadius),
        title = {
            Text(
                text = stringResource(Res.string.rename_member_title),
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = stringResource(Res.string.field_member_name),
                )
                AppTextField(
                    value = phoneNumber,
                    onValueChange = { phoneNumber = it.take(24) },
                    label = stringResource(Res.string.field_member_phone),
                    supportingText = stringResource(Res.string.member_phone_help),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                ValidationBanner(validationText(state.memberValidationKey))
                ErrorBanner(state.memberErrorCode)
            }
        },
        confirmButton = {
            PrimaryButton(
                text = stringResource(Res.string.btn_save),
                onClick = { vm.renameMember(name, phoneNumber) },
                enabled = !state.memberBusy,
                minHeight = 48.dp,
            )
        },
        dismissButton = {
            TextLinkButton(
                text = stringResource(Res.string.cancel),
                onClick = { vm.closeRenameMember() },
                enabled = !state.memberBusy,
                color = TextSecondary,
            )
        },
    )
}

@Composable
private fun RemoveMemberDialog(state: FamilyUiState, vm: FamilyViewModel) {
    val target = state.removeTarget ?: return
    AlertDialog(
        onDismissRequest = { if (!state.memberBusy) vm.closeRemoveMember() },
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(CardRadius),
        title = {
            Text(
                text = stringResource(Res.string.remove_member_title, target.displayName),
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(Res.string.remove_member_body, target.displayName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                ErrorBanner(state.memberErrorCode)
            }
        },
        confirmButton = {
            PrimaryButton(
                text = stringResource(Res.string.btn_remove_member),
                onClick = { vm.confirmRemoveMember() },
                enabled = !state.memberBusy,
                color = RiskRedText,
                minHeight = 48.dp,
            )
        },
        dismissButton = {
            TextLinkButton(
                text = stringResource(Res.string.cancel),
                onClick = { vm.closeRemoveMember() },
                enabled = !state.memberBusy,
                color = TextSecondary,
            )
        },
    )
}
