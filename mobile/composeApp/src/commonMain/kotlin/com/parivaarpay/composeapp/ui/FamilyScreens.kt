@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalResourceApi::class)

package com.parivaarpay.composeapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.parivaarpay.composeapp.generated.resources.Res
import com.parivaarpay.composeapp.generated.resources.*
import com.parivaarpay.composeapp.i18n.declineReasonText
import com.parivaarpay.composeapp.i18n.errorText
import com.parivaarpay.composeapp.i18n.reasonText
import com.parivaarpay.composeapp.i18n.roleLabel
import com.parivaarpay.composeapp.i18n.statusText
import com.parivaarpay.composeapp.state.FamilyTab
import com.parivaarpay.composeapp.state.FamilyUiState
import com.parivaarpay.composeapp.state.FamilyViewModel
import com.parivaarpay.composeapp.theme.BrandBlue
import com.parivaarpay.composeapp.theme.BrandBlueDark
import com.parivaarpay.composeapp.theme.BrandCard
import com.parivaarpay.composeapp.theme.BrandGreen
import com.parivaarpay.composeapp.theme.BrandGreenSoft
import com.parivaarpay.composeapp.theme.BrandMuted
import com.parivaarpay.composeapp.theme.BrandSurface
import com.parivaarpay.composeapp.theme.BrandText
import com.parivaarpay.composeapp.theme.ParivaarPayTheme
import com.parivaarpay.shared.data.InviteResult
import com.parivaarpay.shared.data.Member
import com.parivaarpay.shared.data.PaymentRequest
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
    LaunchedEffect(state.selected?.id) {
        if (state.selected != null) {
            while (isActive) {
                delay(1000)
                vm.tick()
            }
        }
    }
    ParivaarPayTheme {
        val invite = state.invite
        when {
            invite != null -> InviteScreen(invite, state, vm)
            state.selected != null -> RequestDetailScreen(state, vm)
            else -> FamilyMainScreen(state, vm)
        }
    }
}

@Composable
private fun FamilyMainScreen(state: FamilyUiState, vm: FamilyViewModel) {
    val family = state.family
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = family?.family?.displayName ?: stringResource(Res.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            color = BrandText,
        )
        if (state.me != null) {
            Text(
                text = "${state.me.displayName} · ${roleLabel(state.me.role)}",
                style = MaterialTheme.typography.bodyMedium,
                color = BrandMuted,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            if (state.tab == FamilyTab.REQUESTS) {
                PrimaryButton(
                    text = stringResource(Res.string.family_requests_tab),
                    onClick = { vm.selectTab(FamilyTab.REQUESTS) },
                    modifier = Modifier.weight(1f),
                    minHeight = 48.dp,
                )
            } else {
                SecondaryButton(
                    text = stringResource(Res.string.family_requests_tab),
                    onClick = { vm.selectTab(FamilyTab.REQUESTS) },
                    modifier = Modifier.weight(1f),
                    minHeight = 48.dp,
                )
            }
            if (state.tab == FamilyTab.FAMILY) {
                PrimaryButton(
                    text = stringResource(Res.string.family_family_tab),
                    onClick = { vm.selectTab(FamilyTab.FAMILY) },
                    modifier = Modifier.weight(1f),
                    minHeight = 48.dp,
                )
            } else {
                SecondaryButton(
                    text = stringResource(Res.string.family_family_tab),
                    onClick = { vm.selectTab(FamilyTab.FAMILY) },
                    modifier = Modifier.weight(1f),
                    minHeight = 48.dp,
                )
            }
        }
        ErrorBanner(state.errorCode)
        when (state.tab) {
            FamilyTab.REQUESTS -> RequestsList(state, vm)
            FamilyTab.FAMILY -> FamilyTabContent(state, vm)
        }
    }
}

@Composable
private fun RequestsList(state: FamilyUiState, vm: FamilyViewModel) {
    if (state.loading) {
        LoadingView(message = stringResource(Res.string.loading))
        return
    }
    if (state.requests.isEmpty()) {
        Text(
            text = stringResource(Res.string.no_requests),
            style = MaterialTheme.typography.bodyLarge,
            color = BrandMuted,
            modifier = Modifier.padding(vertical = 24.dp),
        )
        return
    }
    for (req in state.requests) {
        val palette = riskPaletteFor(req.riskLevel)
        AppCard(onClick = { vm.selectRequest(req.id) }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = req.payeeName ?: req.payeeVpa,
                        style = MaterialTheme.typography.titleLarge,
                        color = BrandText,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = Money.formatIndian(req.amountPaise),
                        style = MaterialTheme.typography.titleLarge,
                        color = BrandBlueDark,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = req.payeeVpa,
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandMuted,
                )
                Text(
                    text = stringResource(Res.string.request_requested_by, vm.requesterName(req)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandText,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(
                        text = statusText(req.status),
                        background = palette.background,
                        foreground = palette.foreground,
                    )
                    RiskBadge(req.riskLevel)
                }
                Text(
                    text = stringResource(Res.string.request_time, vm.formatTime(req.createdAt)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandMuted,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

private data class SimplePalette(val background: Color, val foreground: Color)

private fun riskPaletteFor(level: String): SimplePalette = when (level) {
    RiskLevels.RED -> SimplePalette(Color(0xFFFCE8E6), Color(0xFFB3261E))
    RiskLevels.YELLOW -> SimplePalette(Color(0xFFFFF4D6), Color(0xFF8A5A00))
    else -> SimplePalette(Color(0xFFE3F4EA), Color(0xFF1B8A4B))
}

@Composable
private fun FamilyTabContent(state: FamilyUiState, vm: FamilyViewModel) {
    val family = state.family
    if (family != null) {
        Text(
            text = stringResource(Res.string.family_rules_limit, Money.formatIndian(family.rules.maxAmountPaise)),
            style = MaterialTheme.typography.titleMedium,
            color = BrandText,
        )
    }
    ErrorBanner(state.actionErrorCode)
    Text(
        text = stringResource(Res.string.family_members_title),
        style = MaterialTheme.typography.titleLarge,
        color = BrandText,
    )
    for (member in family?.members.orEmpty()) {
        MemberCard(member, state, vm)
    }
    if (vm.isAdmin()) {
        ErrorBanner(state.inviteErrorCode)
        if (state.inviteBusy) {
            LoadingView(message = stringResource(Res.string.please_wait))
        }
        PrimaryButton(
            text = stringResource(Res.string.btn_invite_approver),
            onClick = { vm.createInvite(Roles.APPROVER) },
            enabled = !state.inviteBusy,
            minHeight = 56.dp,
        )
        SecondaryButton(
            text = stringResource(Res.string.btn_invite_protected),
            onClick = { vm.createInvite(Roles.PROTECTED) },
            enabled = !state.inviteBusy,
            minHeight = 56.dp,
        )
    }
}

@Composable
private fun MemberCard(member: Member, state: FamilyUiState, vm: FamilyViewModel) {
    AppCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = member.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = BrandText,
                    )
                    Text(
                        text = roleLabel(member.role),
                        style = MaterialTheme.typography.bodyMedium,
                        color = BrandMuted,
                    )
                }
                if (member.status == MemberStatuses.PENDING_CONFIRMATION) {
                    StatusPill(
                        text = stringResource(Res.string.member_pending_chip),
                        background = Color(0xFFFFF4D6),
                        foreground = Color(0xFF8A5A00),
                    )
                }
            }
            if (vm.isAdmin() && member.status == MemberStatuses.PENDING_CONFIRMATION) {
                PrimaryButton(
                    text = stringResource(Res.string.btn_confirm_member),
                    onClick = { vm.confirmMember(member.id) },
                    enabled = !state.busy,
                    minHeight = 48.dp,
                )
            }
        }
    }
}

@Composable
private fun InviteScreen(invite: InviteResult, state: FamilyUiState, vm: FamilyViewModel) {
    val title = stringResource(
        if (invite.role == Roles.PROTECTED) Res.string.invite_title_protected
        else Res.string.invite_title_approver,
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TextLinkButton(
            text = stringResource(Res.string.close),
            onClick = { vm.closeInvite() },
            modifier = Modifier.align(Alignment.Start),
        )
        ScreenTitle(title)
        Text(
            text = stringResource(Res.string.invite_instructions),
            style = MaterialTheme.typography.bodyLarge,
            color = BrandMuted,
            textAlign = TextAlign.Center,
        )
        Box(
            modifier = Modifier
                .background(Color.White, RoundedCornerShape(20.dp))
                .padding(16.dp),
        ) {
            QrCode(content = invite.url, modifier = Modifier.size(260.dp))
        }
        Text(
            text = stringResource(Res.string.invite_expires, vm.formatTime(invite.expiresAt)),
            style = MaterialTheme.typography.bodyMedium,
            color = BrandMuted,
        )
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

@Composable
private fun RequestDetailScreen(state: FamilyUiState, vm: FamilyViewModel) {
    val req = state.selected ?: return
    val isRed = req.riskLevel == RiskLevels.RED
    val requesterName = vm.requesterName(req)
    val holderName = req.lockHolderDisplayName?.takeIf { it.isNotBlank() } ?: vm.memberName(req.lockHolderId)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TextLinkButton(text = stringResource(Res.string.back), onClick = { vm.closeDetail() })
        Text(
            text = req.payeeName ?: req.payeeVpa,
            style = MaterialTheme.typography.headlineMedium,
            color = BrandText,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusPill(
                text = stringResource(
                    if (req.isMerchant) Res.string.request_merchant_badge else Res.string.request_person_badge,
                ),
                background = if (req.isMerchant) BrandGreenSoft else MaterialTheme.colorScheme.primaryContainer,
                foreground = if (req.isMerchant) BrandGreen else BrandBlueDark,
            )
            Text(
                text = "${stringResource(Res.string.payee_vpa_label)}: ${req.payeeVpa}",
                style = MaterialTheme.typography.bodyMedium,
                color = BrandMuted,
            )
        }
        Text(
            text = Money.formatIndian(req.amountPaise),
            style = MaterialTheme.typography.headlineLarge,
            color = BrandBlueDark,
        )
        Text(
            text = stringResource(Res.string.request_requested_by, requesterName),
            style = MaterialTheme.typography.titleMedium,
            color = BrandText,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusPill(text = statusText(req.status))
            RiskBadge(req.riskLevel)
        }
        Text(
            text = stringResource(Res.string.request_time, vm.formatTime(req.createdAt)),
            style = MaterialTheme.typography.bodyMedium,
            color = BrandMuted,
        )
        if (req.status == RequestStatuses.PAID) {
            Text(
                text = stringResource(Res.string.request_paid_at, vm.formatTime(req.updatedAt)),
                style = MaterialTheme.typography.bodyLarge,
                color = BrandGreen,
            )
            if (!req.upiTxnRef.isNullOrBlank()) {
                Text(
                    text = stringResource(Res.string.request_utr, req.upiTxnRef ?: ""),
                    style = MaterialTheme.typography.titleMedium,
                    color = BrandText,
                )
            }
            val approver = vm.memberName(req.decidedBy)
            if (approver.isNotBlank()) {
                Text(
                    text = stringResource(Res.string.maa_paid_by_for, approver, requesterName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandMuted,
                )
            }
        }
        if (req.status == RequestStatuses.DECLINED && !req.declineReasonCode.isNullOrBlank()) {
            Text(
                text = declineReasonText(req.declineReasonCode ?: ""),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error,
            )
            if (!req.declineNote.isNullOrBlank()) {
                Text(
                    text = req.declineNote ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandMuted,
                )
            }
        }

        // Risk card: plain-language reasons, rendered client-side from codes + params.
        AppCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RiskBadge(req.riskLevel)
                if (req.riskReasons.isEmpty()) {
                    Text(
                        text = stringResource(Res.string.risk_level_green),
                        style = MaterialTheme.typography.bodyMedium,
                        color = BrandMuted,
                    )
                }
                for (reason in req.riskReasons) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = reasonText(reason.code, reason.params),
                            style = MaterialTheme.typography.bodyLarge,
                            color = BrandText,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = stringResource(Res.string.risk_points, reason.points),
                            style = MaterialTheme.typography.labelMedium,
                            color = BrandMuted,
                        )
                    }
                }
            }
        }

        ErrorBanner(state.actionErrorCode)
        if (req.status == RequestStatuses.APPROVING && req.lockHolderId != null && req.lockHolderId != vm.actorId()) {
            val holderDisplay = holderName.ifBlank { stringResource(Res.string.status_approving) }
            NoticeBanner(stringResource(Res.string.lock_held_by, holderDisplay))
        }
        if (req.lockHolderId == vm.actorId() && req.status == RequestStatuses.APPROVING && req.launchedAt == null) {
            NoticeBanner(stringResource(Res.string.lock_holder_you))
        }

        when (req.status) {
            RequestStatuses.PENDING, RequestStatuses.APPROVING -> {
                ApprovalActions(state, req, vm, isRed, requesterName)
            }
            RequestStatuses.UNCONFIRMED -> {
                if (vm.needsConfirmSelected()) {
                    AppCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(Res.string.confirm_dialog_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = BrandText,
                            )
                            Text(
                                text = stringResource(Res.string.confirm_dialog_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = BrandMuted,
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
                            )
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    if (state.showDeclineDialog) {
        DeclineDialog(
            onDismiss = { vm.closeDeclineDialog() },
            onSubmit = { reason, note -> vm.decline(reason, note) },
        )
    }
    if (state.showConfirmPrompt && req.status == RequestStatuses.UNCONFIRMED) {
        AlertDialog(
            onDismissRequest = { vm.dismissConfirmPrompt() },
            title = { Text(stringResource(Res.string.confirm_dialog_title)) },
            text = { Text(stringResource(Res.string.confirm_dialog_body)) },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        text = stringResource(Res.string.btn_confirm_yes),
                        onClick = { vm.confirm(true) },
                        enabled = !state.busy,
                    )
                    SecondaryButton(
                        text = stringResource(Res.string.btn_confirm_no),
                        onClick = { vm.confirm(false) },
                        enabled = !state.busy,
                    )
                    TextLinkButton(
                        text = stringResource(Res.string.btn_confirm_unsure),
                        onClick = { vm.dismissConfirmPrompt() },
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
            title = { Text(stringResource(Res.string.upi_no_app_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.upi_no_app_body))
                    Text("${stringResource(Res.string.payee_vpa_label)}: ${fallback.payeeVpa}")
                    Text(Money.formatIndian(fallback.amountPaise))
                }
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        text = stringResource(Res.string.btn_copy_details),
                        onClick = { vm.copyUpiDetails() },
                    )
                    TextLinkButton(
                        text = stringResource(Res.string.close),
                        onClick = { vm.dismissUpiFallback() },
                    )
                }
            },
            dismissButton = {},
        )
    }
}

@Composable
private fun ApprovalActions(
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
            NoticeBanner(stringResource(Res.string.error_cosign_required))
            if (canCosign) {
                PrimaryButton(
                    text = stringResource(Res.string.btn_cosign),
                    onClick = { vm.cosign() },
                    enabled = !state.busy,
                )
            }
        } else if (isRed && !satisfied) {
            PrimaryButton(
                text = stringResource(Res.string.btn_call_maa_first, requesterName),
                onClick = { vm.callRequester() },
                minHeight = 60.dp,
            )
            Text(
                text = stringResource(Res.string.red_gate_wait, remaining),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            SecondaryButton(
                text = stringResource(Res.string.btn_pay_anyway),
                onClick = { vm.payWithUpi() },
                enabled = false,
            )
        } else if (vm.canApproveSelected()) {
            if (isRed) {
                Text(
                    text = stringResource(Res.string.red_gate_call_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandMuted,
                )
            }
            PrimaryButton(
                text = stringResource(Res.string.btn_pay_with_upi),
                onClick = { vm.payWithUpi() },
                enabled = !state.busy,
                minHeight = 60.dp,
            )
            SecondaryButton(
                text = stringResource(Res.string.btn_call_maa, requesterName),
                onClick = { vm.callRequester() },
            )
        }
    }

    if (req.status == RequestStatuses.APPROVING) {
        if (resumingLock) {
            PrimaryButton(
                text = stringResource(Res.string.btn_pay_with_upi),
                onClick = { vm.payWithUpi() },
                enabled = !state.busy,
                minHeight = 60.dp,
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
            )
        }
    }

    if (req.status == RequestStatuses.PENDING && canDecline) {
        SecondaryButton(
            text = stringResource(Res.string.btn_decline),
            onClick = { vm.openDeclineDialog() },
            enabled = !state.busy,
        )
    }
    if (!canRelease && req.status == RequestStatuses.APPROVING && req.lockHolderId == vm.actorId()) {
        if (vm.canApproveSelected()) {
            SecondaryButton(
                text = stringResource(Res.string.btn_call_maa, requesterName),
                onClick = { vm.callRequester() },
            )
        }
    }
}

@Composable
private fun DeclineDialog(onDismiss: () -> Unit, onSubmit: (String, String) -> Unit) {
    var selected by remember { mutableStateOf(DeclineCodes.SUSPICIOUS) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.decline_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (code in DeclineCodes.all) {
                    if (code == selected) {
                        PrimaryButton(
                            text = declineReasonText(code),
                            onClick = { selected = code },
                            minHeight = 44.dp,
                        )
                    } else {
                        SecondaryButton(
                            text = declineReasonText(code),
                            onClick = { selected = code },
                            minHeight = 44.dp,
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= 200) note = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.decline_note_hint)) },
                    maxLines = 3,
                )
            }
        },
        confirmButton = {
            PrimaryButton(
                text = stringResource(Res.string.btn_submit_decline),
                onClick = { onSubmit(selected, note) },
                color = MaterialTheme.colorScheme.error,
            )
        },
        dismissButton = {
            TextLinkButton(text = stringResource(Res.string.cancel), onClick = onDismiss)
        },
    )
}
