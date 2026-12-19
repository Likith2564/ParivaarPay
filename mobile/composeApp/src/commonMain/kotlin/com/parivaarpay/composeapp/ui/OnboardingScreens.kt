@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalResourceApi::class)

package com.parivaarpay.composeapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.parivaarpay.composeapp.generated.resources.Res
import com.parivaarpay.composeapp.generated.resources.*
import com.parivaarpay.composeapp.i18n.errorText
import com.parivaarpay.composeapp.i18n.roleLabel
import com.parivaarpay.composeapp.i18n.validationText
import com.parivaarpay.composeapp.state.AppState
import com.parivaarpay.composeapp.state.AppViewModel
import com.parivaarpay.composeapp.theme.BrandMuted
import com.parivaarpay.composeapp.theme.BrandSurface
import com.parivaarpay.composeapp.theme.BrandText
import com.parivaarpay.shared.domain.Roles
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.stringResource

@Composable
fun OnboardingScreen(state: AppState.Onboarding, vm: AppViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(Res.string.onboarding_title),
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = stringResource(Res.string.onboarding_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = BrandMuted,
        )

        LanguageToggle(
            selected = state.language,
            onSelect = { vm.setLanguage(it) },
        )

        ErrorBanner(state.errorCode)
        ErrorBanner(validationText(state.validationKey))

        PrimaryButton(
            text = stringResource(Res.string.onboarding_admin),
            onClick = { vm.chooseAdmin() },
            enabled = !state.busy,
            minHeight = 68.dp,
        )
        SecondaryButton(
            text = stringResource(Res.string.onboarding_join_protected),
            onClick = { vm.chooseJoin(Roles.PROTECTED) },
            enabled = !state.busy,
            minHeight = 68.dp,
        )
        SecondaryButton(
            text = stringResource(Res.string.onboarding_join_approver),
            onClick = { vm.chooseJoin(Roles.APPROVER) },
            enabled = !state.busy,
            minHeight = 68.dp,
        )

        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(Res.string.onboarding_server_label),
            style = MaterialTheme.typography.titleMedium,
            color = BrandText,
        )
        OutlinedTextField(
            value = state.serverInput,
            onValueChange = { vm.onServerInputChange(it) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.onboarding_server_label)) },
            supportingText = {
                Text(
                    stringResource(
                        if (state.serverSaved) Res.string.onboarding_server_saved
                        else Res.string.onboarding_server_help,
                    ),
                )
            },
        )
        SecondaryButton(
            text = stringResource(Res.string.onboarding_server_save),
            onClick = { vm.saveServer() },
        )
    }
}

@Composable
fun LanguageToggle(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(Res.string.language_label),
            style = MaterialTheme.typography.labelMedium,
            color = BrandMuted,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val english = selected.startsWith("en")
            val hindi = selected.startsWith("hi")
            if (english) {
                PrimaryButton(
                    text = stringResource(Res.string.language_english),
                    onClick = { onSelect("en") },
                    modifier = Modifier.weight(1f),
                    minHeight = 48.dp,
                )
            } else {
                SecondaryButton(
                    text = stringResource(Res.string.language_english),
                    onClick = { onSelect("en") },
                    modifier = Modifier.weight(1f),
                    minHeight = 48.dp,
                )
            }
            if (hindi) {
                PrimaryButton(
                    text = stringResource(Res.string.language_hindi),
                    onClick = { onSelect("hi") },
                    modifier = Modifier.weight(1f),
                    minHeight = 48.dp,
                )
            } else {
                SecondaryButton(
                    text = stringResource(Res.string.language_hindi),
                    onClick = { onSelect("hi") },
                    modifier = Modifier.weight(1f),
                    minHeight = 48.dp,
                )
            }
        }
    }
}

@Composable
fun AdminSetupScreen(state: AppState.AdminSetup, vm: AppViewModel) {
    var adminName by remember { mutableStateOf("") }
    var familyName by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenTitle(stringResource(Res.string.admin_setup_title))
        ErrorBanner(state.errorCode)
        ErrorBanner(validationText(state.validationKey))

        OutlinedTextField(
            value = adminName,
            onValueChange = { if (it.length <= 60) adminName = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.field_your_name)) },
        )
        OutlinedTextField(
            value = familyName,
            onValueChange = { if (it.length <= 60) familyName = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.field_family_name)) },
        )
        OutlinedTextField(
            value = pin,
            onValueChange = { value -> pin = value.filter { it.isDigit() }.take(6) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.field_admin_pin)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            visualTransformation = PasswordVisualTransformation(),
            supportingText = { Text(stringResource(Res.string.admin_pin_help)) },
        )
        OutlinedTextField(
            value = confirmPin,
            onValueChange = { value -> confirmPin = value.filter { it.isDigit() }.take(6) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.field_confirm_pin)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            visualTransformation = PasswordVisualTransformation(),
        )
        if (state.busy) {
            LoadingView(message = stringResource(Res.string.creating_family))
        } else {
            PrimaryButton(
                text = stringResource(Res.string.btn_create_family),
                onClick = { vm.createFamily(adminName, familyName, pin, confirmPin) },
            )
        }
        TextLinkButton(text = stringResource(Res.string.back), onClick = { vm.backToOnboarding() })
    }
}

@Composable
fun RecoveryScreen(state: AppState.Recovery, vm: AppViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenTitle(stringResource(Res.string.recovery_title))
        Text(
            text = stringResource(Res.string.recovery_warning),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White, RoundedCornerShape(16.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = state.code,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                textAlign = TextAlign.Center,
                color = BrandText,
            )
        }
        SecondaryButton(
            text = stringResource(Res.string.recovery_copy),
            onClick = { vm.copyRecoveryCode() },
        )
        PrimaryButton(
            text = stringResource(Res.string.recovery_saved),
            onClick = { vm.acknowledgeRecovery() },
        )
    }
}

@Composable
fun JoinScreen(state: AppState.Join, vm: AppViewModel) {
    var displayName by remember { mutableStateOf("") }
    val protectedJoin = state.targetRole == Roles.PROTECTED
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenTitle(
            stringResource(
                if (protectedJoin) Res.string.join_title_protected else Res.string.join_title_approver,
            ),
        )
        Text(
            text = stringResource(Res.string.join_instructions),
            style = MaterialTheme.typography.bodyLarge,
            color = BrandMuted,
        )
        ErrorBanner(state.errorCode)
        ErrorBanner(validationText(state.validationKey))
        SecondaryButton(
            text = stringResource(Res.string.btn_scan_invite),
            onClick = { vm.scanInvite() },
            enabled = !state.busy,
        )
        OutlinedTextField(
            value = state.inviteInput,
            onValueChange = { vm.onInviteInputChange(it) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(Res.string.field_invite_link)) },
        )
        OutlinedTextField(
            value = displayName,
            onValueChange = { if (it.length <= 60) displayName = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.field_display_name)) },
        )
        if (state.busy) {
            LoadingView(message = stringResource(Res.string.joining))
        } else {
            PrimaryButton(
                text = stringResource(Res.string.btn_join_family),
                onClick = { vm.joinWithInvite(displayName) },
            )
        }
        TextLinkButton(text = stringResource(Res.string.back), onClick = { vm.backToOnboarding() })
    }
}

@Composable
fun PendingScreen(state: AppState.Pending, vm: AppViewModel) {
    val checkingText = stringResource(Res.string.pending_checking)
    LaunchedEffect(state.memberId) {
        while (true) {
            vm.checkPending()
            delay(1500)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        ScreenTitle(stringResource(Res.string.pending_title))
        LoadingView(message = checkingText)
        Text(
            text = state.displayName,
            style = MaterialTheme.typography.titleLarge,
            color = BrandText,
        )
        Text(
            text = stringResource(Res.string.pending_you_joined_as, roleLabel(state.role)),
            style = MaterialTheme.typography.bodyLarge,
            color = BrandMuted,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(Res.string.pending_message),
            style = MaterialTheme.typography.bodyLarge,
            color = BrandText,
            textAlign = TextAlign.Center,
        )
        ErrorBanner(state.errorCode)
    }
}

@Composable
fun BlockedScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        NotPaidCross()
        ScreenTitle(stringResource(Res.string.blocked_title))
        Text(
            text = stringResource(Res.string.error_device_revoked),
            style = MaterialTheme.typography.bodyLarge,
            color = BrandMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun FatalScreen(state: AppState.Fatal, vm: AppViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandSurface)
            .systemBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        ScreenTitle(stringResource(Res.string.app_name))
        Text(
            text = errorText(state.errorCode),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        PrimaryButton(text = stringResource(Res.string.retry), onClick = { vm.retryBoot() })
    }
}
