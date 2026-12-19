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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.parivaarpay.composeapp.generated.resources.Res
import com.parivaarpay.composeapp.generated.resources.*
import com.parivaarpay.composeapp.i18n.errorText
import com.parivaarpay.composeapp.state.MaaPayee
import com.parivaarpay.composeapp.state.MaaScreen
import com.parivaarpay.composeapp.state.MaaUiState
import com.parivaarpay.composeapp.state.MaaViewModel
import com.parivaarpay.composeapp.theme.BrandBlue
import com.parivaarpay.composeapp.theme.BrandBlueDark
import com.parivaarpay.composeapp.theme.BrandCard
import com.parivaarpay.composeapp.theme.BrandGreen
import com.parivaarpay.composeapp.theme.BrandGreenSoft
import com.parivaarpay.composeapp.theme.BrandMuted
import com.parivaarpay.composeapp.theme.BrandSurface
import com.parivaarpay.composeapp.theme.BrandText
import com.parivaarpay.composeapp.theme.MaaTheme
import com.parivaarpay.shared.data.PaymentRequest
import com.parivaarpay.shared.domain.Money
import com.parivaarpay.shared.domain.RequestStatuses
import com.parivaarpay.shared.domain.RiskLevels
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.stringResource

@Composable
fun MaaModeRoot(vm: MaaViewModel) {
    val state by vm.state.collectAsState()
    MaaTheme {
        when (val screen = state.screen) {
            MaaScreen.Loading -> Box(
                Modifier.fillMaxSize().background(BrandSurface),
                contentAlignment = Alignment.Center,
            ) { LoadingView(message = stringResource(Res.string.loading)) }

            is MaaScreen.Home -> MaaHomeScreen(state, screen, vm)
            is MaaScreen.ScanError -> MaaScanErrorScreen(screen, vm)
            is MaaScreen.Amount -> MaaAmountScreen(state, screen, vm)
            is MaaScreen.Waiting -> MaaWaitingScreen(state, screen, vm)
            MaaScreen.Paid -> MaaPaidScreen(state, vm)
            is MaaScreen.NotPaid -> MaaNotPaidScreen(screen, vm)
            MaaScreen.Shops -> MaaShopsScreen(state, vm)
            is MaaScreen.PinGate -> MaaPinGateScreen(screen, vm)
            is MaaScreen.Settings -> MaaSettingsScreen(screen, vm)
        }
    }
}

@Composable
private fun MaaHomeScreen(state: MaaUiState, screen: MaaScreen.Home, vm: MaaViewModel) {
    val name = state.me?.displayName ?: ""
    val adminName = state.adminName ?: ""
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(
            text = stringResource(Res.string.maa_greeting, name),
            style = MaterialTheme.typography.headlineLarge,
            color = BrandText,
        )
        ErrorBanner(state.loadErrorCode)
        PrimaryButton(
            text = stringResource(Res.string.maa_scan_and_pay),
            onClick = { vm.scanQr() },
            minHeight = 92.dp,
        )
        PrimaryButton(
            text = stringResource(Res.string.maa_my_shops),
            onClick = { vm.openShops() },
            color = BrandBlueDark,
            minHeight = 92.dp,
        )
        PrimaryButton(
            text = stringResource(Res.string.maa_call_admin, adminName),
            onClick = { vm.callAdmin() },
            color = BrandGreen,
            minHeight = 92.dp,
        )
        TextLinkButton(
            text = stringResource(Res.string.maa_settings),
            onClick = { vm.openSettings() },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

@Composable
private fun MaaScanErrorScreen(screen: MaaScreen.ScanError, vm: MaaViewModel) {
    val message = stringResource(
        if (screen.messageKey == "scan_not_payment_qr") Res.string.scan_not_payment_qr else Res.string.scan_invalid_qr,
    )
    LaunchedEffect(screen.messageKey) { vm.speak(message) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        NotPaidCross()
        Text(
            text = message,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        PrimaryButton(
            text = stringResource(Res.string.scan_again),
            onClick = { vm.scanQr() },
            minHeight = 80.dp,
        )
        SecondaryButton(
            text = stringResource(Res.string.back),
            onClick = { vm.dismissScanError() },
            minHeight = 68.dp,
        )
    }
}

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
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.maa_amount_payee_label),
            style = MaterialTheme.typography.labelMedium,
            color = BrandMuted,
        )
        Text(
            text = screen.payee.name,
            style = MaterialTheme.typography.displayMedium,
            color = BrandText,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusPill(
                text = stringResource(
                    if (screen.payee.isMerchant) Res.string.maa_amount_merchant_badge
                    else Res.string.maa_amount_person_badge,
                ),
                background = if (screen.payee.isMerchant) BrandGreenSoft else MaterialTheme.colorScheme.primaryContainer,
                foreground = if (screen.payee.isMerchant) BrandGreen else BrandBlueDark,
            )
            Text(
                text = "${stringResource(Res.string.payee_vpa_label)}: ${screen.payee.vpa}",
                style = MaterialTheme.typography.bodyMedium,
                color = BrandMuted,
            )
        }
        Text(
            text = stringResource(Res.string.maa_amount_limit, Money.formatIndian(maxAmount)),
            style = MaterialTheme.typography.bodyMedium,
            color = BrandMuted,
        )
        if (screen.payee.minAmountPaise != null && screen.payee.minAmountPaise > 0) {
            Text(
                text = stringResource(Res.string.maa_amount_min, Money.formatIndian(screen.payee.minAmountPaise)),
                style = MaterialTheme.typography.bodyMedium,
                color = BrandMuted,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (fixed) stringResource(Res.string.maa_amount_fixed) else stringResource(Res.string.maa_amount_ask),
            style = MaterialTheme.typography.titleMedium,
            color = BrandMuted,
        )
        Text(
            text = Money.formatIndian(amount ?: 0L),
            style = MaterialTheme.typography.displayLarge,
            color = BrandBlueDark,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
        ErrorBanner(screen.errorCode)
        if (validation != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp))
                    .padding(14.dp),
            ) {
                Text(validation, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (!fixed) {
            MaaKeypad(
                onDigit = { vm.onAmountDigit(it) },
                onBackspace = { vm.onAmountBackspace() },
            )
        }
        if (screen.submitting) {
            Row(
                modifier = Modifier.fillMaxWidth().height(84.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(color = BrandBlue)
                Spacer(Modifier.width(16.dp))
                Text(stringResource(Res.string.sending_request), style = MaterialTheme.typography.titleMedium)
            }
        } else {
            PrimaryButton(
                text = stringResource(Res.string.btn_ask_family),
                onClick = { vm.submitRequest() },
                minHeight = 84.dp,
            )
        }
        SecondaryButton(
            text = stringResource(Res.string.cancel),
            onClick = { vm.goHome() },
            minHeight = 64.dp,
        )
    }
}

@Composable
private fun MaaKeypad(onDigit: (Char) -> Unit, onBackspace: () -> Unit) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (ch in row) {
                    KeypadButton(text = ch.toString(), onClick = { onDigit(ch) }, modifier = Modifier.weight(1f))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KeypadButton(text = stringResource(Res.string.keypad_backspace), onClick = onBackspace, modifier = Modifier.weight(1f))
            KeypadButton(text = "0", onClick = { onDigit('0') }, modifier = Modifier.weight(1f))
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun KeypadButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(
        onClick = onClick,
        modifier = modifier.height(72.dp).background(BrandCard, RoundedCornerShape(16.dp)),
    ) {
        Text(text = text, style = MaterialTheme.typography.headlineMedium, color = BrandText)
    }
}

@Composable
private fun MaaWaitingScreen(state: MaaUiState, screen: MaaScreen.Waiting, vm: MaaViewModel) {
    val request = state.activeRequest
    val waitingTitle = stringResource(Res.string.maa_waiting_title)
    LaunchedEffect(request?.id) { vm.speak(waitingTitle) }
    LaunchedEffect(true) {
        while (isActive) {
            vm.refreshActive()
            delay(1500)
        }
    }
    val detail = when (request?.status) {
        RequestStatuses.APPROVING -> stringResource(Res.string.maa_waiting_approving)
        RequestStatuses.UNCONFIRMED -> stringResource(Res.string.maa_waiting_checking)
        else -> stringResource(Res.string.maa_waiting_detail)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        CircularProgressIndicator(color = BrandBlue, modifier = Modifier.size(64.dp), strokeWidth = 6.dp)
        Text(
            text = stringResource(Res.string.maa_waiting_title),
            style = MaterialTheme.typography.headlineLarge,
            color = BrandText,
            textAlign = TextAlign.Center,
        )
        if (request != null) {
            Text(
                text = Money.formatIndian(request.amountPaise),
                style = MaterialTheme.typography.displayLarge,
                color = BrandBlueDark,
            )
            Text(
                text = request.payeeName ?: request.payeeVpa,
                style = MaterialTheme.typography.titleLarge,
                color = BrandText,
                textAlign = TextAlign.Center,
            )
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyLarge,
            color = BrandMuted,
            textAlign = TextAlign.Center,
        )
        ErrorBanner(screen.errorCode)
        PrimaryButton(
            text = stringResource(Res.string.maa_call_admin, vm.adminDisplayName()),
            onClick = { vm.callAdmin() },
            color = BrandGreen,
            minHeight = 76.dp,
        )
        if (request?.status == RequestStatuses.PENDING) {
            SecondaryButton(
                text = stringResource(if (screen.cancelling) Res.string.cancelling_request else Res.string.btn_cancel_request),
                onClick = { vm.cancelActiveRequest() },
                enabled = !screen.cancelling,
                minHeight = 68.dp,
            )
        }
    }
}

@Composable
private fun MaaPaidScreen(state: MaaUiState, vm: MaaViewModel) {
    val request = state.activeRequest
    val spoken = stringResource(Res.string.maa_paid_spoken)
    LaunchedEffect(request?.id) { vm.speak(spoken) }
    val approver = vm.memberName(request?.decidedBy)
    val requester = vm.memberName(request?.requesterId)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandGreenSoft)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        PaidTick()
        Text(
            text = stringResource(Res.string.maa_paid_title),
            style = MaterialTheme.typography.displayMedium,
            color = BrandGreen,
            textAlign = TextAlign.Center,
        )
        if (request != null) {
            Text(
                text = "${Money.formatIndian(request.amountPaise)} ${stringResource(Res.string.maa_paid_to, request.payeeName ?: request.payeeVpa)}",
                style = MaterialTheme.typography.headlineMedium,
                color = BrandText,
                textAlign = TextAlign.Center,
            )
            if (approver.isNotBlank()) {
                Text(
                    text = stringResource(
                        Res.string.maa_paid_by_for,
                        approver,
                        requester.ifBlank { request.payeeName ?: "" },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = BrandText,
                    textAlign = TextAlign.Center,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BrandCard, RoundedCornerShape(18.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "${stringResource(Res.string.maa_paid_time_label)}: ${vm.formatTime(request.updatedAt)}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = BrandText,
                )
                if (!request.upiTxnRef.isNullOrBlank()) {
                    Text(
                        text = "${stringResource(Res.string.maa_paid_utr_label)}: ${request.upiTxnRef}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = BrandText,
                    )
                }
            }
        }
        PrimaryButton(
            text = stringResource(Res.string.maa_paid_done),
            onClick = { vm.goHome() },
            color = BrandGreen,
            minHeight = 84.dp,
        )
    }
}

@Composable
private fun MaaNotPaidScreen(screen: MaaScreen.NotPaid, vm: MaaViewModel) {
    val message = when (screen.status) {
        RequestStatuses.FAILED -> stringResource(Res.string.maa_not_paid_failed)
        RequestStatuses.DECLINED -> stringResource(Res.string.maa_not_paid_declined)
        RequestStatuses.EXPIRED -> stringResource(Res.string.maa_not_paid_expired)
        RequestStatuses.CANCELLED -> stringResource(Res.string.maa_not_paid_cancelled)
        else -> stringResource(Res.string.maa_not_paid_failed)
    }
    val spoken = stringResource(Res.string.maa_not_paid_spoken)
    LaunchedEffect(screen.status) { vm.speak(spoken) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.errorContainer)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        NotPaidCross()
        Text(
            text = stringResource(Res.string.maa_not_paid_title),
            style = MaterialTheme.typography.displayMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.titleLarge,
            color = BrandText,
            textAlign = TextAlign.Center,
        )
        PrimaryButton(
            text = stringResource(Res.string.maa_call_admin, vm.adminDisplayName()),
            onClick = { vm.callAdmin() },
            color = BrandGreen,
            minHeight = 76.dp,
        )
        PrimaryButton(
            text = stringResource(Res.string.maa_not_paid_retry),
            onClick = { vm.closeNotPaid() },
            minHeight = 76.dp,
        )
    }
}

@Composable
private fun MaaShopsScreen(state: MaaUiState, vm: MaaViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextLinkButton(text = stringResource(Res.string.back), onClick = { vm.goHome() })
        }
        Text(
            text = stringResource(Res.string.shops_title),
            style = MaterialTheme.typography.headlineLarge,
            color = BrandText,
        )
        ErrorBanner(state.loadErrorCode)
        if (state.shops.isEmpty()) {
            Text(
                text = stringResource(Res.string.shops_empty, state.adminName ?: ""),
                style = MaterialTheme.typography.bodyLarge,
                color = BrandMuted,
            )
        } else {
            for (shop in state.shops) {
                AppCard(onClick = { vm.onShopTap(shop) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = shop.localLabel ?: shop.payeeName ?: shop.vpa.substringBefore('@'),
                            style = MaterialTheme.typography.titleLarge,
                            color = BrandText,
                        )
                        Text(
                            text = shop.vpa,
                            style = MaterialTheme.typography.bodyMedium,
                            color = BrandMuted,
                        )
                        Text(
                            text = stringResource(Res.string.shops_tap_to_pay),
                            style = MaterialTheme.typography.labelMedium,
                            color = BrandBlue,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MaaPinGateScreen(screen: MaaScreen.PinGate, vm: MaaViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextLinkButton(text = stringResource(Res.string.back), onClick = { vm.closeSettings() })
        }
        Text(
            text = stringResource(Res.string.maa_settings_title),
            style = MaterialTheme.typography.headlineLarge,
            color = BrandText,
        )
        Text(
            text = stringResource(Res.string.maa_settings_pin_prompt),
            style = MaterialTheme.typography.bodyLarge,
            color = BrandMuted,
        )
        ErrorBanner(screen.errorCode)
        OutlinedTextField(
            value = screen.pin,
            onValueChange = { vm.onPinChange(it) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.field_admin_pin)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            visualTransformation = PasswordVisualTransformation(),
            textStyle = MaterialTheme.typography.headlineMedium,
        )
        if (screen.submitting) {
            LoadingView(message = stringResource(Res.string.please_wait))
        } else {
            PrimaryButton(
                text = stringResource(Res.string.maa_settings_unlock),
                onClick = { vm.unlockSettings() },
                minHeight = 76.dp,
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
            .background(BrandSurface)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(
            text = stringResource(Res.string.maa_settings_title),
            style = MaterialTheme.typography.headlineLarge,
            color = BrandText,
        )
        ErrorBanner(screen.errorCode)
        Text(
            text = stringResource(Res.string.maa_settings_language),
            style = MaterialTheme.typography.titleLarge,
            color = BrandText,
        )
        Text(
            text = stringResource(Res.string.maa_settings_current_language, languageLabel(language)),
            style = MaterialTheme.typography.bodyLarge,
            color = BrandMuted,
        )
        LanguageToggle(
            selected = language,
            onSelect = { vm.setLanguage(it) },
        )
        if (screen.languageSaving) {
            LoadingView(message = saved)
        }
        PrimaryButton(
            text = stringResource(Res.string.maa_settings_back),
            onClick = { vm.closeSettings() },
            minHeight = 76.dp,
        )
    }
}

@Composable
private fun languageLabel(tag: String): String =
    stringResource(if (tag.startsWith("hi")) Res.string.language_hindi else Res.string.language_english)

@Composable
internal fun formatPaymentTime(vm: MaaViewModel, iso: String): String = vm.formatTime(iso)
