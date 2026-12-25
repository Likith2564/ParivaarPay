@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalResourceApi::class, ExperimentalLayoutApi::class)

package com.parivaarpay.composeapp.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.parivaarpay.composeapp.generated.resources.Res
import com.parivaarpay.composeapp.generated.resources.*
import com.parivaarpay.composeapp.state.MaaPayee
import com.parivaarpay.composeapp.state.MaaScreen
import com.parivaarpay.composeapp.state.MaaUiState
import com.parivaarpay.composeapp.state.MaaViewModel
import com.parivaarpay.composeapp.theme.ApplyStatusBarAppearance
import com.parivaarpay.composeapp.theme.BorderSubtle
import com.parivaarpay.composeapp.theme.BrandEmerald100
import com.parivaarpay.composeapp.theme.BrandEmerald50
import com.parivaarpay.composeapp.theme.BrandEmerald600
import com.parivaarpay.composeapp.theme.BrandEmerald700
import com.parivaarpay.composeapp.theme.BrandEmerald900
import com.parivaarpay.composeapp.theme.BrandNavy
import com.parivaarpay.composeapp.theme.BrandNavyDeep
import com.parivaarpay.composeapp.theme.InfoBlueBg
import com.parivaarpay.composeapp.theme.InfoBlueBorder
import com.parivaarpay.composeapp.theme.InfoBlueText
import com.parivaarpay.composeapp.theme.LocalReduceMotion
import com.parivaarpay.composeapp.theme.MaaTheme
import com.parivaarpay.composeapp.theme.ParivaarType
import com.parivaarpay.composeapp.theme.RiskGreenBg
import com.parivaarpay.composeapp.theme.RiskGreenBorder
import com.parivaarpay.composeapp.theme.RiskGreenText
import com.parivaarpay.composeapp.theme.RiskRedBg
import com.parivaarpay.composeapp.theme.RiskRedBorder
import com.parivaarpay.composeapp.theme.RiskRedText
import com.parivaarpay.composeapp.theme.SurfaceCanvas
import com.parivaarpay.composeapp.theme.SurfaceCard
import com.parivaarpay.composeapp.theme.SurfaceSubtle
import com.parivaarpay.composeapp.theme.TextPrimary
import com.parivaarpay.composeapp.theme.TextSecondary
import com.parivaarpay.composeapp.theme.TextTertiary
import com.parivaarpay.composeapp.theme.brandStyle
import com.parivaarpay.shared.data.PaymentRequest
import com.parivaarpay.shared.domain.Money
import com.parivaarpay.shared.domain.RequestStatuses
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.stringResource

private fun maaRoute(screen: MaaScreen): String = when (screen) {
    MaaScreen.Loading -> "loading"
    is MaaScreen.Home -> "home"
    is MaaScreen.ScanError -> "scan_error"
    is MaaScreen.Amount -> "amount"
    is MaaScreen.Waiting -> "waiting"
    is MaaScreen.SafetyWarning -> "safety_warning"
    MaaScreen.Paid -> "paid"
    is MaaScreen.NotPaid -> "not_paid"
    MaaScreen.Shops -> "shops"
    is MaaScreen.PinGate -> "pin_gate"
    is MaaScreen.Settings -> "settings"
}

private fun maaDepth(screen: MaaScreen): Int = when (screen) {
    MaaScreen.Loading, is MaaScreen.Home -> 0
    is MaaScreen.PinGate -> 2
    else -> 1
}

@Composable
fun MaaModeRoot(vm: MaaViewModel) {
    val state by vm.state.collectAsState()
    val reduceMotion = LocalReduceMotion.current
    ApplyStatusBarAppearance(darkChrome = false)
    MaaTheme {
        AnimatedContent(
            targetState = state.screen,
            transitionSpec = {
                screenTransitionSpec(
                    forward = maaDepth(targetState) >= maaDepth(initialState),
                    reduceMotion = reduceMotion,
                )
            },
            contentKey = { maaRoute(it) },
            label = "maaScreen",
        ) { screen ->
            when (screen) {
                MaaScreen.Loading -> Box(
                    Modifier.fillMaxSize().background(SurfaceCanvas),
                    contentAlignment = Alignment.Center,
                ) { LoadingView(message = stringResource(Res.string.loading)) }

                is MaaScreen.Home -> MaaHomeScreen(state, screen, vm)
                is MaaScreen.ScanError -> MaaScanErrorScreen(screen, vm)
                is MaaScreen.Amount -> MaaAmountScreen(state, screen, vm)
                is MaaScreen.Waiting -> MaaWaitingScreen(state, screen, vm)
                is MaaScreen.SafetyWarning -> MaaSafetyWarningScreen(screen, vm)
                MaaScreen.Paid -> MaaPaidScreen(state, vm)
                is MaaScreen.NotPaid -> MaaNotPaidScreen(screen, vm)
                MaaScreen.Shops -> MaaShopsScreen(state, vm)
                is MaaScreen.PinGate -> MaaPinGateScreen(screen, vm)
                is MaaScreen.Settings -> MaaSettingsScreen(screen, vm)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Shared Maa chrome
// ---------------------------------------------------------------------------

@Composable
private fun MaaTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack != null) {
            CircleIconSurface(onClick = onBack, size = 46.dp) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(Res.string.cd_back),
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Text(
            text = title,
            style = brandStyle(ParivaarType.MaaDisplayTitle),
            color = TextPrimary,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) trailing()
    }
}

@Composable
private fun MaaBrandRow(modifier: Modifier = Modifier, trailing: @Composable () -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BrandMark(size = 32.dp)
        Text(
            text = stringResource(Res.string.app_name),
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
        )
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun MaaBrandRowOnNavy(modifier: Modifier = Modifier, trailing: @Composable () -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BrandMark(size = 34.dp)
        Text(
            text = stringResource(Res.string.app_name),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.88f),
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.4.sp,
        )
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun MaaHeroSpeaker(onClick: () -> Unit) {
    CircleIconSurface(
        onClick = onClick,
        containerColor = Color.White.copy(alpha = 0.12f),
        borderColor = Color.White.copy(alpha = 0.22f),
        size = 46.dp,
        contentDescription = stringResource(Res.string.cd_read_aloud),
    ) {
        SpeakerGlyph(tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun MaaDivider(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().height(1.dp).background(BorderSubtle))
}

// ---------------------------------------------------------------------------
// Maa Home (spec §4.1)
// ---------------------------------------------------------------------------

@Composable
private fun MaaHomeScreen(state: MaaUiState, screen: MaaScreen.Home, vm: MaaViewModel) {
    val name = state.me?.displayName ?: ""
    val adminName = state.adminName.orEmpty()
    val adminFallback = stringResource(Res.string.role_admin_label)
    val greeting = stringResource(Res.string.maa_greeting, name)
    val scanLabel = stringResource(Res.string.maa_scan_and_pay)
    val scanSubtitle = stringResource(Res.string.maa_home_scan_subtitle)
    val callLabel = stringResource(Res.string.maa_call_admin, adminName.ifBlank { adminFallback })
    val today = vm.todayLabel()
    var showProof by remember { mutableStateOf(false) }
    val scanInteraction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current

    Column(modifier = Modifier.fillMaxSize().background(SurfaceCanvas).systemBarsPadding()) {
        BrandHeader(
            modifier = Modifier.padding(horizontal = 20.dp),
            trailing = { SpeakerIconButton(onClick = { vm.speak("$greeting. $scanLabel") }) },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = greeting,
                    style = brandStyle(
                        TextStyle(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 30.sp,
                        ),
                    ),
                    color = TextPrimary,
                )
                if (today.isNotBlank()) {
                    Text(
                        text = today,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 18.sp, lineHeight = 24.sp),
                        color = TextSecondary,
                    )
                }
            }
            ErrorBanner(state.loadErrorCode)

            val lastPaid = state.lastPaid
            if (lastPaid != null) {
                LastPaymentCard(
                    request = lastPaid,
                    time = vm.formatTime(lastPaid.updatedAt),
                    onClick = { showProof = true },
                )
            }

            // Hero CTA: Scan and Pay
            Surface(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    vm.speak(scanLabel)
                    vm.scanQr()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp)
                    .pressScale(scanInteraction),
                shape = RoundedCornerShape(CardRadius),
                color = BrandEmerald700,
                contentColor = Color.White,
                shadowElevation = 0.dp,
                interactionSource = scanInteraction,
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.26f)),
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                QrGlyph(tint = Color.White, modifier = Modifier.size(24.dp))
                            }
                        }
                        Text(
                            text = scanLabel,
                            style = brandStyle(
                                TextStyle(
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 32.sp,
                                ),
                            ),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = scanSubtitle,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 18.sp, lineHeight = 24.sp),
                            color = Color.White.copy(alpha = 0.86f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            // Secondary actions: My Shops | Call <admin>
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                HomeActionCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = { vm.openShops() },
                    icon = { StorefrontGlyph(tint = BrandEmerald700, modifier = Modifier.size(20.dp)) },
                    iconBackground = BrandEmerald50,
                    label = stringResource(Res.string.maa_my_shops),
                )
                HomeActionCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = { vm.callAdmin() },
                    icon = {
                        Icon(
                            Icons.Filled.Call,
                            contentDescription = null,
                            tint = InfoBlueText,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    iconBackground = InfoBlueBg,
                    label = callLabel,
                )
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = BrandEmerald50,
                border = BorderStroke(1.dp, BrandEmerald100),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    ShieldGlyph(
                        tint = BrandEmerald700,
                        check = true,
                        modifier = Modifier.padding(top = 1.dp).size(22.dp),
                    )
                    Text(
                        text = stringResource(Res.string.maa_home_tip),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 18.sp, lineHeight = 24.sp),
                        color = BrandEmerald900.copy(alpha = 0.86f),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            TextLinkButton(
                text = stringResource(Res.string.maa_settings),
                onClick = { vm.openSettings() },
                modifier = Modifier.align(Alignment.CenterHorizontally),
                color = TextSecondary,
            )
        }
    }

    if (showProof && state.lastPaid != null) {
        PaymentProofDialog(
            request = state.lastPaid,
            vm = vm,
            onDismiss = { showProof = false },
        )
    }
}

@Composable
private fun LastPaymentCard(request: PaymentRequest, time: String, onClick: () -> Unit) {
    AppCard(
        onClick = onClick,
        radius = 20.dp,
        contentPadding = 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 14.dp),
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
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = BrandEmerald700,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(Res.string.maa_last_payment),
                        style = MaterialTheme.typography.labelSmall,
                        color = BrandEmerald700,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = request.payeeName ?: request.payeeVpa,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = time,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(4.dp))
                MoneyText(
                    paise = request.amountPaise,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun HomeActionCard(
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    iconBackground: Color,
    label: String,
    modifier: Modifier = Modifier,
) {
    AppCard(
        onClick = onClick,
        modifier = modifier.heightIn(min = 64.dp),
        radius = CardRadius,
        contentPadding = 12.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(shape = CircleShape, color = iconBackground, modifier = Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) { icon() }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp, lineHeight = 26.sp),
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun paidByDetail(approver: String, requester: String): String {
    return when {
        approver.isBlank() -> ""
        requester.isBlank() || requester == approver -> approver
        else -> stringResource(Res.string.maa_paid_by_for, approver, requester)
    }
}

@Composable
private fun PaymentProofDialog(request: PaymentRequest, vm: MaaViewModel, onDismiss: () -> Unit) {
    val approver = vm.memberName(request.decidedBy)
    val requester = vm.memberName(request.requesterId)
    val paidBy = paidByDetail(approver, requester)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(CardRadius),
        title = {
            Text(
                text = stringResource(Res.string.maa_paid_proof_title),
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PaidTick(size = 56.dp)
                MoneyText(
                    paise = request.amountPaise,
                    style = MaterialTheme.typography.displayMedium,
                    color = BrandEmerald900,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = request.payeeName ?: request.payeeVpa,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(2.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceSubtle,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (paidBy.isNotBlank()) {
                            ReceiptRow(
                                label = stringResource(Res.string.maa_paid_paid_by_label),
                                value = paidBy,
                            )
                        }
                        ReceiptRow(
                            label = stringResource(Res.string.maa_paid_time_label),
                            value = vm.formatTime(request.updatedAt),
                        )
                        if (!request.upiTxnRef.isNullOrBlank()) {
                            ReceiptRow(
                                label = stringResource(Res.string.maa_paid_utr_label),
                                value = request.upiTxnRef.orEmpty(),
                                mono = true,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            PrimaryButton(
                text = stringResource(Res.string.done),
                onClick = onDismiss,
            )
        },
    )
}

// ---------------------------------------------------------------------------
// Scan error (F-SAFE-05 style calm recovery)
// ---------------------------------------------------------------------------

@Composable
private fun MaaScanErrorScreen(screen: MaaScreen.ScanError, vm: MaaViewModel) {
    val message = stringResource(
        if (screen.messageKey == "scan_not_payment_qr") Res.string.scan_not_payment_qr else Res.string.scan_invalid_qr,
    )
    LaunchedEffect(screen.messageKey) { vm.speak(message) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 10.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            CircleIconSurface(onClick = { vm.dismissScanError() }, size = 46.dp) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(Res.string.cd_back),
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            SpeakerIconButton(onClick = { vm.speak(message) })
        }
        Spacer(Modifier.height(36.dp))
        Surface(
            shape = CircleShape,
            color = RiskRedBg,
            border = BorderStroke(1.5.dp, RiskRedBorder),
            modifier = Modifier.size(108.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = RiskRedText,
                    modifier = Modifier.size(48.dp),
                )
            }
        }
        Spacer(Modifier.height(22.dp))
        Text(
            text = message,
            style = brandStyle(ParivaarType.MaaDisplayTitle),
            color = TextPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        PrimaryButton(
            text = stringResource(Res.string.scan_again),
            onClick = { vm.scanQr() },
            icon = Icons.AutoMirrored.Filled.ArrowForward,
        )
        Spacer(Modifier.height(10.dp))
        SecondaryButton(
            text = stringResource(Res.string.back),
            onClick = { vm.dismissScanError() },
        )
    }
}

// ---------------------------------------------------------------------------
// Amount entry (spec §4.2)
// ---------------------------------------------------------------------------

@Composable
private fun amountValidationMessage(
    key: String?,
    screen: MaaScreen.Amount,
    maxAmountPaise: Long,
): String? = when (key) {
    null -> null
    "maa_amount_too_low" -> stringResource(Res.string.maa_amount_too_low)
    "maa_amount_below_min" -> stringResource(
        Res.string.maa_amount_below_min,
        Money.formatIndian(screen.payee.minAmountPaise ?: Money.MIN_PAISE),
    )
    "maa_amount_too_high" -> stringResource(
        Res.string.maa_amount_too_high,
        Money.formatIndian(maxAmountPaise),
    )
    else -> stringResource(Res.string.error_generic)
}

@Composable
private fun MaaAmountScreen(state: MaaUiState, screen: MaaScreen.Amount, vm: MaaViewModel) {
    val maxAmount = state.family?.rules?.maxAmountPaise ?: Money.DEFAULT_MAX_PAISE
    val amount = vm.amountPaise(screen)
    val fixed = screen.payee.fixedAmountPaise != null
    val validation = amountValidationMessage(screen.validationKey, screen, maxAmount)
    val askLabel = stringResource(if (fixed) Res.string.maa_amount_fixed else Res.string.maa_amount_ask)
    val limitText = buildString {
        append(stringResource(Res.string.maa_amount_limit, Money.formatIndian(maxAmount)))
        val min = screen.payee.minAmountPaise
        if (min != null && min > 0) {
            append(" · ")
            append(stringResource(Res.string.maa_amount_min, Money.formatIndian(min)))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIconSurface(onClick = { vm.goHome() }, size = 46.dp) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(Res.string.cd_back),
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            SpeakerIconButton(
                onClick = {
                    vm.speak("${screen.payee.name}. $askLabel. ${Money.formatIndian(amount ?: 0L)}")
                },
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppCard(radius = 20.dp, contentPadding = 12.dp) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = BrandEmerald50,
                        border = BorderStroke(1.dp, BrandEmerald100),
                        modifier = Modifier.size(42.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (screen.payee.isMerchant) {
                                StorefrontGlyph(tint = BrandEmerald700, modifier = Modifier.size(21.dp))
                            } else {
                                Icon(
                                    Icons.Filled.Person,
                                    contentDescription = null,
                                    tint = BrandEmerald700,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = screen.payee.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PayeeBadge(isMerchant = screen.payee.isMerchant)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = SurfaceSubtle,
                        ) {
                            Text(
                                text = screen.payee.vpa,
                                style = brandStyle(ParivaarType.VpaMono),
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            MoneyText(
                paise = amount ?: 0L,
                style = brandStyle(ParivaarType.MaaAmountHero),
                color = if (amount != null) BrandEmerald900 else TextTertiary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = askLabel,
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = SurfaceSubtle,
                border = BorderStroke(1.dp, BorderSubtle),
            ) {
                Text(
                    text = limitText,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            if (!fixed) {
                Spacer(Modifier.height(8.dp))
                MaaKeypad(
                    onDigit = { vm.onAmountDigit(it) },
                    onClear = { vm.onAmountClear() },
                    onBackspace = { vm.onAmountBackspace() },
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ErrorBanner(screen.errorCode)
            ValidationBanner(validation)
            if (screen.submitting) {
                ParivaarButton(
                    text = stringResource(Res.string.sending_request),
                    onClick = {},
                    modifier = Modifier.fillMaxWidth(),
                    enabled = false,
                    isLoading = true,
                )
            } else {
                ParivaarButton(
                    text = stringResource(Res.string.btn_ask_family),
                    onClick = { vm.submitRequest() },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.AutoMirrored.Filled.ArrowForward,
                )
            }
        }
    }
}

@Composable
private fun MaaKeypad(onDigit: (Char) -> Unit, onClear: () -> Unit, onBackspace: () -> Unit) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (row in rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (ch in row) {
                    KeypadKey(onClick = { onDigit(ch) }, modifier = Modifier.weight(1f)) {
                        Text(
                            text = ch.toString(),
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KeypadKey(onClick = onClear, modifier = Modifier.weight(1f), containerColor = SurfaceSubtle) {
                Text(
                    text = stringResource(Res.string.keypad_clear),
                    style = MaterialTheme.typography.titleSmall,
                    color = TextSecondary,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            KeypadKey(onClick = { onDigit('0') }, modifier = Modifier.weight(1f)) {
                Text(
                    text = '0'.toString(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
            KeypadKey(onClick = onBackspace, modifier = Modifier.weight(1f)) {
                BackspaceGlyph(tint = TextSecondary, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun KeypadKey(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = SurfaceCard,
    content: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        modifier = modifier.height(54.dp).pressScale(interactionSource),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, BorderSubtle),
        interactionSource = interactionSource,
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

// ---------------------------------------------------------------------------
// Waiting (spec §4.3)
// ---------------------------------------------------------------------------

@Composable
private fun MaaWaitingScreen(state: MaaUiState, screen: MaaScreen.Waiting, vm: MaaViewModel) {
    val request = state.activeRequest
    val waitingTitle = stringResource(Res.string.maa_waiting_title)
    val adminName = vm.adminDisplayName()
    val title = if (!screen.queued && request != null && adminName.isNotBlank()) {
        stringResource(Res.string.maa_waiting_asking, adminName)
    } else {
        waitingTitle
    }
    LaunchedEffect(request?.id) { vm.speak(waitingTitle) }
    LaunchedEffect(screen.queued, request?.id) {
        if (!screen.queued && request != null) {
            while (isActive) {
                vm.refreshActive()
                delay(1500)
            }
        }
    }
    val detail = when {
        screen.queued -> stringResource(Res.string.maa_waiting_queued)
        request?.status == RequestStatuses.APPROVING -> {
            val holder = vm.memberName(request.lockHolderId).trim()
            if (request.lockHolderId != null && holder.isNotEmpty()) {
                stringResource(Res.string.lock_held_by, holder)
            } else {
                stringResource(Res.string.maa_waiting_approving)
            }
        }
        request?.status == RequestStatuses.UNCONFIRMED -> stringResource(Res.string.maa_waiting_checking)
        else -> stringResource(Res.string.maa_waiting_detail)
    }
    val adminLabel = stringResource(Res.string.maa_call_admin, adminName.ifBlank { stringResource(Res.string.role_admin_label) })
    val showCancel = request?.status == RequestStatuses.PENDING || screen.queued
    val reduceMotion = LocalReduceMotion.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding(),
    ) {
        MaaBrandRow(
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 4.dp),
        ) {
            SpeakerIconButton(onClick = { vm.speak(title) })
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BreathingShield()
            Text(
                text = title,
                style = brandStyle(ParivaarType.MaaDisplayTitle),
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
            if (request != null) {
                AppCard(radius = 22.dp, contentPadding = 14.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        MoneyText(
                            paise = request.amountPaise,
                            style = MaterialTheme.typography.displayMedium,
                            color = BrandEmerald900,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = request.payeeName ?: request.payeeVpa,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            Crossfade(
                targetState = detail,
                animationSpec = tween(durationMillis = if (reduceMotion) 0 else 400),
                label = "waitingDetail",
            ) { currentDetail ->
                Text(
                    text = currentDetail,
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                text = stringResource(Res.string.maa_waiting_do_not_pay),
                style = MaterialTheme.typography.bodyLarge,
                color = RiskRedText,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            if (!screen.queued) {
                Text(
                    text = stringResource(Res.string.maa_waiting_please_wait),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextTertiary,
                    textAlign = TextAlign.Center,
                )
            }
            ErrorBanner(screen.errorCode)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TintedButton(
                text = adminLabel,
                onClick = { vm.callAdmin() },
                background = InfoBlueBg,
                contentColor = InfoBlueText,
                borderColor = InfoBlueBorder,
                icon = Icons.Filled.Call,
            )
            if (showCancel) {
                SecondaryButton(
                    text = stringResource(if (screen.cancelling) Res.string.cancelling_request else Res.string.btn_cancel_request),
                    onClick = { vm.cancelActiveRequest() },
                    enabled = !screen.cancelling,
                )
            }
            if (request == null && !screen.queued) {
                SecondaryButton(
                    text = stringResource(Res.string.back),
                    onClick = { vm.goHome() },
                )
            }
        }
    }
}

/** Gentle concentric rings with a slow subtle pulse on the shield icon only. */
@Composable
private fun BreathingShield() {
    val pulse = if (LocalReduceMotion.current) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "breathingShield")
        transition.animateFloat(
            initialValue = 0.86f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulse",
        ).value
    }
    Box(modifier = Modifier.size(104.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2f
            drawCircle(color = BrandEmerald600.copy(alpha = 0.08f), radius = maxR)
            drawCircle(color = BrandEmerald600.copy(alpha = 0.14f), radius = maxR * 0.78f)
            drawCircle(color = BrandEmerald50, radius = maxR * 0.54f)
            drawCircle(
                color = BrandEmerald100,
                radius = maxR * 0.54f,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()),
            )
        }
        ShieldGlyph(
            tint = BrandEmerald700,
            check = true,
            modifier = Modifier
                .size(38.dp)
                .graphicsLayer {
                    alpha = 0.72f + 0.28f * pulse
                    val scale = 0.95f + 0.05f * pulse
                    scaleX = scale
                    scaleY = scale
                },
        )
    }
}

// ---------------------------------------------------------------------------
// Full-screen safety warning (spec §4.5, PRODUCT §4.5)
// ---------------------------------------------------------------------------

@Composable
private fun MaaSafetyWarningScreen(screen: MaaScreen.SafetyWarning, vm: MaaViewModel) {
    val state by vm.state.collectAsState()
    val adminName = state.adminName?.takeIf { it.isNotBlank() }
    val title = stringResource(Res.string.maa_safety_title)
    val body = stringResource(
        if (screen.reasonKey == "screen") Res.string.maa_safety_body_screen
        else Res.string.maa_safety_body_call,
    )
    val spoken = "$title $body"
    LaunchedEffect(screen.reasonKey) { vm.speak(spoken) }
    LaunchedEffect(screen.reasonKey, state.activeRequest?.id) {
        if (state.activeRequest != null) {
            while (isActive) {
                vm.refreshActive()
                delay(1500)
            }
        }
    }
    val callLabel = if (adminName != null) {
        stringResource(Res.string.maa_safety_call_admin, adminName)
    } else {
        stringResource(Res.string.maa_safety_call_family)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RiskRedBg)
            .systemBarsPadding()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SpeakerIconButton(
                onClick = { vm.speak(spoken) },
                containerColor = SurfaceCard,
                borderColor = RiskRedBorder,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Surface(
                shape = CircleShape,
                color = SurfaceCard,
                border = BorderStroke(1.5.dp, RiskRedBorder),
                modifier = Modifier.size(96.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = RiskRedText,
                        modifier = Modifier.size(46.dp),
                    )
                }
            }
            Text(
                text = title,
                style = brandStyle(ParivaarType.MaaDisplayTitle),
                color = RiskRedText,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrimaryButton(
                text = callLabel,
                onClick = { vm.callAdminFromWarning() },
                color = RiskRedText,
                icon = Icons.Filled.Call,
            )
            SecondaryButton(
                text = stringResource(Res.string.maa_safety_im_safe),
                onClick = { vm.dismissSafetyWarning() },
                contentColor = TextPrimary,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Paid (spec §4.4) — proof for the shopkeeper, readable from arm's length
// ---------------------------------------------------------------------------

@Composable
private fun MaaPaidScreen(state: MaaUiState, vm: MaaViewModel) {
    val request = state.activeRequest
    val spoken = stringResource(Res.string.maa_paid_spoken_short)
    LaunchedEffect(request?.id) {
        vm.resultFeedback(paid = true)
        vm.speak(spoken)
    }
    val approver = vm.memberName(request?.decidedBy)
    val requester = vm.memberName(request?.requesterId)
    val paidBy = paidByDetail(approver, requester)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 10.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MaaBrandRow {
                SpeakerIconButton(
                    onClick = { vm.speak(spoken) },
                    containerColor = SurfaceCard,
                    borderColor = RiskGreenBorder,
                )
            }

            AppCard(
                radius = CardRadius,
                contentPadding = 0.dp,
                borderColor = RiskGreenBorder,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BrandEmerald50)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PaidTick(size = 64.dp)
                            Text(
                                text = stringResource(Res.string.maa_paid_title),
                                style = brandStyle(ParivaarType.MaaDisplayTitle),
                                color = BrandEmerald900,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    MaaDivider()
                    if (request != null) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            MoneyText(
                                paise = request.amountPaise,
                                style = brandStyle(ParivaarType.MaaAmountHero),
                                color = BrandEmerald900,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = request.payeeName ?: request.payeeVpa,
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(4.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = SurfaceSubtle,
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (paidBy.isNotBlank()) {
                                        ReceiptRow(
                                            label = stringResource(Res.string.maa_paid_paid_by_label),
                                            value = paidBy,
                                        )
                                    }
                                    ReceiptRow(
                                        label = stringResource(Res.string.maa_paid_time_label),
                                        value = vm.formatTime(request.updatedAt),
                                    )
                                    if (!request.upiTxnRef.isNullOrBlank()) {
                                        ReceiptRow(
                                            label = stringResource(Res.string.maa_paid_utr_label),
                                            value = request.upiTxnRef.orEmpty(),
                                            mono = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(color = SurfaceCard, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                MaaDivider()
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SecondaryButton(
                            text = stringResource(Res.string.maa_paid_copy_receipt),
                            onClick = { vm.copyPaidReceipt(request ?: return@SecondaryButton) },
                            modifier = Modifier.weight(1f),
                            minHeight = 52.dp,
                        )
                        SecondaryButton(
                            text = stringResource(Res.string.maa_paid_share_receipt),
                            onClick = { vm.sharePaidReceipt(request ?: return@SecondaryButton) },
                            modifier = Modifier.weight(1f),
                            minHeight = 52.dp,
                        )
                    }
                    PrimaryButton(
                        text = stringResource(Res.string.maa_paid_done),
                        onClick = { vm.goHome() },
                        color = BrandEmerald700,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReceiptRow(label: String, value: String, mono: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier.weight(0.42f),
        )
        Text(
            text = value,
            style = if (mono) {
                brandStyle(ParivaarType.VpaMono)
            } else {
                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
            },
            color = TextPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.58f),
        )
    }
}

// ---------------------------------------------------------------------------
// Not paid (F-CONF-05)
// ---------------------------------------------------------------------------

@Composable
private fun MaaNotPaidScreen(screen: MaaScreen.NotPaid, vm: MaaViewModel) {
    val message = when (screen.status) {
        RequestStatuses.FAILED -> stringResource(Res.string.maa_not_paid_failed)
        RequestStatuses.DECLINED -> stringResource(Res.string.maa_not_paid_declined)
        RequestStatuses.EXPIRED -> stringResource(Res.string.maa_not_paid_expired)
        RequestStatuses.CANCELLED -> stringResource(Res.string.maa_not_paid_cancelled)
        else -> stringResource(Res.string.maa_not_paid_failed)
    }
    val spoken = stringResource(Res.string.maa_not_paid_spoken_short)
    LaunchedEffect(screen.status) {
        vm.resultFeedback(paid = false)
        vm.speak(spoken)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 10.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MaaBrandRow {
            SpeakerIconButton(onClick = { vm.speak(spoken) })
        }
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = CircleShape,
            color = RiskRedBg,
            border = BorderStroke(1.5.dp, RiskRedBorder),
            modifier = Modifier.size(116.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                NotPaidCross(size = 64.dp, tint = RiskRedText)
            }
        }
        Text(
            text = stringResource(Res.string.maa_not_paid_title),
            style = brandStyle(ParivaarType.MaaDisplayTitle),
            color = RiskRedText,
            textAlign = TextAlign.Center,
        )
        AppCard(radius = 22.dp, contentPadding = 18.dp) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(2.dp))
        PrimaryButton(
            text = stringResource(Res.string.maa_not_paid_retry),
            onClick = { vm.closeNotPaid() },
        )
        TintedButton(
            text = stringResource(
                Res.string.maa_call_admin,
                vm.adminDisplayName().ifBlank { stringResource(Res.string.role_admin_label) },
            ),
            onClick = { vm.callAdmin() },
            background = InfoBlueBg,
            contentColor = InfoBlueText,
            borderColor = InfoBlueBorder,
            icon = Icons.Filled.Call,
        )
    }
}

// ---------------------------------------------------------------------------
// My shops
// ---------------------------------------------------------------------------

@Composable
private fun MaaShopsScreen(state: MaaUiState, vm: MaaViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MaaTopBar(
            title = stringResource(Res.string.shops_title),
            onBack = { vm.goHome() },
        )
        ErrorBanner(state.loadErrorCode)
        if (state.shops.isEmpty()) {
            AppCard(radius = 22.dp, contentPadding = 24.dp) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(shape = CircleShape, color = SurfaceSubtle, modifier = Modifier.size(64.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            StorefrontGlyph(tint = TextSecondary, modifier = Modifier.size(30.dp))
                        }
                    }
                    Text(
                        text = stringResource(Res.string.shops_empty, state.adminName.orEmpty()),
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            for (shop in state.shops) {
                AppCard(
                    onClick = { vm.onShopTap(shop) },
                    radius = 20.dp,
                    contentPadding = 14.dp,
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
                            modifier = Modifier.size(46.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                StorefrontGlyph(tint = BrandEmerald700, modifier = Modifier.size(22.dp))
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = shop.localLabel ?: shop.payeeName ?: shop.vpa.substringBefore('@'),
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = shop.vpa,
                                style = brandStyle(ParivaarType.VpaMono),
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(Res.string.shops_tap_to_pay),
                                style = MaterialTheme.typography.labelSmall,
                                color = BrandEmerald700,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = SurfaceSubtle,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = TextTertiary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Settings PIN gate & settings (F-ONB-06)
// ---------------------------------------------------------------------------

@Composable
private fun MaaPinGateScreen(screen: MaaScreen.PinGate, vm: MaaViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MaaTopBar(
            title = stringResource(Res.string.maa_settings_title),
            onBack = { vm.closeSettings() },
        )
        AppCard(radius = 24.dp, contentPadding = 20.dp) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = SurfaceSubtle,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.size(76.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
                Text(
                    text = stringResource(Res.string.maa_settings_pin_prompt),
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
                ErrorBanner(screen.errorCode)
                AppTextField(
                    value = screen.pin,
                    onValueChange = { vm.onPinChange(it) },
                    label = stringResource(Res.string.field_admin_pin),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = !screen.submitting,
                )
            }
        }
        if (screen.submitting) {
            LoadingView(message = stringResource(Res.string.please_wait))
        } else {
            ParivaarButton(
                text = stringResource(Res.string.maa_settings_unlock),
                onClick = { vm.unlockSettings() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun MaaSettingsScreen(screen: MaaScreen.Settings, vm: MaaViewModel) {
    val language = vm.currentLanguage()
    val saved = stringResource(Res.string.maa_settings_language_saved)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MaaTopBar(
            title = stringResource(Res.string.maa_settings_title),
            onBack = { vm.closeSettings() },
        )
        ErrorBanner(screen.errorCode)
        AppCard(radius = 24.dp, contentPadding = 20.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(Res.string.maa_settings_language),
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                )
                Text(
                    text = stringResource(Res.string.maa_settings_current_language, languageLabel(language)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(2.dp))
                LanguageToggle(
                    selected = language,
                    onSelect = { vm.setLanguage(it) },
                )
                if (screen.languageSaving) {
                    LoadingView(message = saved)
                }
            }
        }
        ParivaarButton(
            text = stringResource(Res.string.maa_settings_back),
            onClick = { vm.closeSettings() },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun languageLabel(tag: String): String =
    stringResource(
        when {
            tag.startsWith("hi") -> Res.string.language_hindi
            tag.startsWith("kn") -> Res.string.language_kannada
            else -> Res.string.language_english
        },
    )

@Composable
internal fun formatPaymentTime(vm: MaaViewModel, iso: String): String = vm.formatTime(iso)
