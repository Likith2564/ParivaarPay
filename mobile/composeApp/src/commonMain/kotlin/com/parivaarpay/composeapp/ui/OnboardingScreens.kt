@file:OptIn(ExperimentalResourceApi::class)

package com.parivaarpay.composeapp.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import com.parivaarpay.composeapp.theme.ApplyStatusBarAppearance
import com.parivaarpay.composeapp.theme.BorderSubtle
import com.parivaarpay.composeapp.theme.BrandEmerald100
import com.parivaarpay.composeapp.theme.BrandEmerald50
import com.parivaarpay.composeapp.theme.BrandEmerald700
import com.parivaarpay.composeapp.theme.BrandEmerald900
import com.parivaarpay.composeapp.theme.BrandNavyDeep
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
import com.parivaarpay.shared.domain.Roles
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.stringResource

// ---------------------------------------------------------------------------
// Shared branded chrome for onboarding / setup / join / recovery
// ---------------------------------------------------------------------------

@Composable
private fun HeroBand(title: String, subtitle: String?, compact: Boolean = false) {
    if (compact) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceCanvas)
                .padding(horizontal = 20.dp)
                .padding(top = 14.dp, bottom = 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BrandMark(size = 44.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceCanvas)
                .padding(horizontal = 24.dp)
                .padding(top = 20.dp, bottom = 24.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BrandMark(size = 64.dp)
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.3).sp,
                    ),
                    color = TextPrimary,
                    textAlign = TextAlign.Center,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.BrandedSheet(
    ime: Boolean = false,
    content: @Composable () -> Unit,
) {
    var sheetModifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
        .background(SurfaceCanvas)
    if (ime) {
        sheetModifier = sheetModifier.imePadding()
    }
    sheetModifier = sheetModifier
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp)
        .padding(top = 20.dp, bottom = 28.dp)
    Column(
        modifier = sheetModifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) { content() }
}

// ---------------------------------------------------------------------------
// Onboarding (spec §5 intro: crisp fintech, warm linen canvas, brand mark)
// ---------------------------------------------------------------------------

@Composable
fun OnboardingScreen(state: AppState.Onboarding, vm: AppViewModel) {
    ApplyStatusBarAppearance(darkChrome = true)
    var showServer by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .statusBarsPadding(),
    ) {
        HeroBand(
            title = stringResource(Res.string.onboarding_title),
            subtitle = stringResource(Res.string.onboarding_subtitle),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(SurfaceCanvas)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(top = 18.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LanguageToggle(
                selected = state.language,
                onSelect = { vm.setLanguage(it) },
            )

            SectionLabel(stringResource(Res.string.onboarding_choose_role))

            RoleCard(
                title = stringResource(Res.string.onboarding_admin),
                description = stringResource(Res.string.onboarding_admin_desc),
                emphasized = true,
                enabled = !state.busy,
                onClick = { vm.chooseAdmin() },
                icon = {
                    ShieldGlyph(
                        tint = Color.White,
                        check = true,
                        modifier = Modifier.size(26.dp),
                    )
                },
                iconBackground = BrandEmerald700,
            )
            RoleCard(
                title = stringResource(Res.string.onboarding_join_protected),
                description = stringResource(Res.string.onboarding_join_protected_desc),
                emphasized = false,
                enabled = !state.busy,
                onClick = { vm.chooseJoin(Roles.PROTECTED) },
                icon = { PeopleGlyph(tint = BrandEmerald700, modifier = Modifier.size(26.dp)) },
                iconBackground = BrandEmerald50,
            )
            RoleCard(
                title = stringResource(Res.string.onboarding_join_approver),
                description = stringResource(Res.string.onboarding_join_approver_desc),
                emphasized = false,
                enabled = !state.busy,
                onClick = { vm.chooseJoin(Roles.APPROVER) },
                icon = { ShieldGlyph(tint = BrandEmerald700, modifier = Modifier.size(24.dp)) },
                iconBackground = BrandEmerald50,
            )

            if (state.busy) {
                LoadingView(message = stringResource(Res.string.please_wait))
            }

            ErrorBanner(state.errorCode)
            ErrorBanner(validationText(state.validationKey))

            Spacer(Modifier.height(2.dp))
            TextLinkButton(
                text = stringResource(Res.string.onboarding_server_advanced),
                onClick = { showServer = !showServer },
                modifier = Modifier.align(Alignment.CenterHorizontally),
                color = TextSecondary,
            )
            AnimatedVisibility(visible = showServer) {
                AppCard(radius = 20.dp, contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppTextField(
                            value = state.serverInput,
                            onValueChange = { vm.onServerInputChange(it) },
                            label = stringResource(Res.string.onboarding_server_label),
                            supportingText = stringResource(
                                if (state.serverSaved) Res.string.onboarding_server_saved
                                else Res.string.onboarding_server_help,
                            ),
                        )
                        SecondaryButton(
                            text = stringResource(Res.string.onboarding_server_save),
                            onClick = { vm.saveServer() },
                            minHeight = 48.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoleCard(
    title: String,
    description: String,
    emphasized: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    iconBackground: Color,
) {
    val container = when {
        !enabled -> SurfaceSubtle
        emphasized -> BrandEmerald700
        else -> SurfaceCard
    }
    val border = when {
        emphasized -> BrandEmerald700
        else -> BorderSubtle
    }
    val titleColor = when {
        emphasized -> Color.White
        enabled -> TextPrimary
        else -> TextTertiary
    }
    val descriptionColor = when {
        emphasized -> Color.White.copy(alpha = 0.84f)
        enabled -> TextSecondary
        else -> TextTertiary
    }
    val tileColor = if (emphasized) Color.White.copy(alpha = 0.14f) else iconBackground
    val arrowTint = if (emphasized) Color.White else TextTertiary
    val arrowTile = if (emphasized) Color.White.copy(alpha = 0.16f) else SurfaceSubtle

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        shape = RoundedCornerShape(CardRadius),
        color = container,
        border = BorderStroke(1.dp, border),
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = tileColor,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) { icon() }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = titleColor,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = descriptionColor,
                )
            }
            Surface(shape = CircleShape, color = arrowTile, modifier = Modifier.size(32.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = arrowTint,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun LanguageToggle(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val options = listOf(
        "en" to stringResource(Res.string.language_english),
        "hi" to stringResource(Res.string.language_hindi),
        "kn" to stringResource(Res.string.language_kannada),
    )
    val haptics = LocalHapticFeedback.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(Res.string.language_label),
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSubtle,
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for ((tag, label) in options) {
                    val isSelected = selected.startsWith(tag)
                    val interactionSource = remember(tag) { MutableInteractionSource() }
                    Surface(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(tag)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 46.dp)
                            .pressScale(interactionSource),
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) SurfaceCard else Color.Transparent,
                        border = if (isSelected) BorderStroke(1.dp, BrandEmerald100) else null,
                        shadowElevation = 0.dp,
                        interactionSource = interactionSource,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isSelected) BrandEmerald900 else TextSecondary,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Admin setup
// ---------------------------------------------------------------------------

@Composable
fun AdminSetupScreen(state: AppState.AdminSetup, vm: AppViewModel) {
    ApplyStatusBarAppearance(darkChrome = true)
    var adminName by remember { mutableStateOf("") }
    var familyName by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .statusBarsPadding(),
    ) {
        HeroBand(
            title = stringResource(Res.string.admin_setup_title),
            subtitle = stringResource(Res.string.admin_setup_subtitle),
            compact = true,
        )
        BrandedSheet(ime = true) {
            ErrorBanner(state.errorCode)
            ErrorBanner(validationText(state.validationKey))

            AppCard(radius = CardRadius, contentPadding = 18.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppTextField(
                        value = adminName,
                        onValueChange = { if (it.length <= 60) adminName = it },
                        label = stringResource(Res.string.field_your_name),
                    )
                    AppTextField(
                        value = familyName,
                        onValueChange = { if (it.length <= 60) familyName = it },
                        label = stringResource(Res.string.field_family_name),
                    )
                    AppTextField(
                        value = pin,
                        onValueChange = { value -> pin = value.filter { it.isDigit() }.take(6) },
                        label = stringResource(Res.string.field_admin_pin),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        supportingText = stringResource(Res.string.admin_pin_help),
                    )
                    AppTextField(
                        value = confirmPin,
                        onValueChange = { value -> confirmPin = value.filter { it.isDigit() }.take(6) },
                        label = stringResource(Res.string.field_confirm_pin),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            }

            if (state.busy) {
                LoadingView(message = stringResource(Res.string.creating_family))
            } else {
                PrimaryButton(
                    text = stringResource(Res.string.btn_create_family),
                    onClick = { vm.createFamily(adminName, familyName, pin, confirmPin) },
                )
            }
            TextLinkButton(
                text = stringResource(Res.string.back),
                onClick = { vm.backToOnboarding() },
                modifier = Modifier.align(Alignment.CenterHorizontally),
                color = TextSecondary,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Recovery code
// ---------------------------------------------------------------------------

@Composable
fun RecoveryScreen(state: AppState.Recovery, vm: AppViewModel) {
    ApplyStatusBarAppearance(darkChrome = true)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .statusBarsPadding(),
    ) {
        HeroBand(
            title = stringResource(Res.string.recovery_title),
            subtitle = null,
            compact = true,
        )
        BrandedSheet {
            AppCard(
                containerColor = RiskYellowBg,
                borderColor = RiskYellowBorder,
                radius = 18.dp,
                contentPadding = 14.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = RiskYellowText,
                        modifier = Modifier.padding(top = 1.dp).size(18.dp),
                    )
                    Text(
                        text = stringResource(Res.string.recovery_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = RiskYellowText,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            AppCard(radius = 24.dp, contentPadding = 22.dp) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SectionLabel(stringResource(Res.string.recovery_code_label))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = SurfaceSubtle,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = state.code,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp,
                            lineHeight = 32.sp,
                            textAlign = TextAlign.Center,
                            color = BrandEmerald900,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
                        )
                    }
                }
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
}

// ---------------------------------------------------------------------------
// Join family
// ---------------------------------------------------------------------------

@Composable
fun JoinScreen(state: AppState.Join, vm: AppViewModel) {
    ApplyStatusBarAppearance(darkChrome = true)
    var inviteInput by remember(state.inviteInput) { mutableStateOf(state.inviteInput) }
    var displayName by remember { mutableStateOf("") }
    val titleRes = when (state.targetRole) {
        Roles.PROTECTED -> Res.string.join_title_protected
        Roles.APPROVER -> Res.string.join_title_approver
        else -> Res.string.join_title
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .statusBarsPadding(),
    ) {
        HeroBand(
            title = stringResource(titleRes),
            subtitle = stringResource(Res.string.join_instructions),
            compact = true,
        )
        BrandedSheet(ime = true) {
            ErrorBanner(state.errorCode)
            ErrorBanner(validationText(state.validationKey))

            AppCard(radius = CardRadius, contentPadding = 18.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondaryButton(
                        text = stringResource(Res.string.btn_scan_invite),
                        onClick = { vm.scanInvite() },
                        enabled = !state.busy,
                        leading = { QrGlyph(tint = TextPrimary, modifier = Modifier.size(22.dp)) },
                    )
                    AppTextField(
                        value = inviteInput,
                        onValueChange = {
                            inviteInput = it
                            vm.onInviteInputChange(it)
                        },
                        label = stringResource(Res.string.field_invite_link),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Next,
                            keyboardType = KeyboardType.Uri,
                        ),
                    )
                    AppTextField(
                        value = displayName,
                        onValueChange = { if (it.length <= 60) displayName = it },
                        label = stringResource(Res.string.field_display_name),
                    )
                }
            }

            if (state.busy) {
                LoadingView(message = stringResource(Res.string.joining))
            } else {
                PrimaryButton(
                    text = stringResource(Res.string.btn_join_family),
                    onClick = { vm.joinWithInvite(displayName) },
                )
            }
            TextLinkButton(
                text = stringResource(Res.string.back),
                onClick = { vm.backToOnboarding() },
                modifier = Modifier.align(Alignment.CenterHorizontally),
                color = TextSecondary,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Pending confirmation / Blocked / Fatal
// ---------------------------------------------------------------------------

@Composable
private fun PulsingBrandMark(size: androidx.compose.ui.unit.Dp) {
    val transition = rememberInfiniteTransition(label = "pendingPulse")
    val scale by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pendingScale",
    )
    Canvas(modifier = Modifier.size(size + 36.dp)) {
        val r = this.size.minDimension / 2f
        drawCircle(color = BrandEmerald50, radius = r * scale)
        drawCircle(color = BrandEmerald100.copy(alpha = 0.7f), radius = r * 0.8f * scale)
        drawCircle(color = BrandEmerald100.copy(alpha = 0.45f), radius = r * 0.62f)
    }
    BrandMark(
        size = size,
        modifier = Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
    )
}

@Composable
fun PendingScreen(state: AppState.Pending, vm: AppViewModel) {
    ApplyStatusBarAppearance(darkChrome = false)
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
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 36.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            PulsingBrandMark(size = 68.dp)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(Res.string.pending_title),
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        if (state.displayName.isNotBlank()) {
            Text(
                text = state.displayName,
                style = MaterialTheme.typography.titleLarge,
                color = BrandEmerald900,
                textAlign = TextAlign.Center,
            )
        }
        StatusPill(
            text = stringResource(Res.string.pending_you_joined_as, roleLabel(state.role)),
            background = BrandEmerald50,
            foreground = BrandEmerald700,
            borderColor = BrandEmerald100,
        )
        AppCard(radius = CardRadius, contentPadding = 18.dp) {
            Text(
                text = stringResource(Res.string.pending_message),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        LoadingView(message = checkingText)
        ErrorBanner(state.errorCode)
    }
}

@Composable
fun BlockedScreen() {
    ApplyStatusBarAppearance(darkChrome = false)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 48.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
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
        ScreenTitle(stringResource(Res.string.blocked_title))
        AppCard(radius = CardRadius, contentPadding = 18.dp) {
            Text(
                text = stringResource(Res.string.error_device_revoked),
                style = MaterialTheme.typography.bodyLarge,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun FatalScreen(state: AppState.Fatal, vm: AppViewModel) {
    ApplyStatusBarAppearance(darkChrome = false)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 48.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandMark(size = 64.dp)
        ScreenTitle(stringResource(Res.string.app_name))
        AppCard(
            containerColor = RiskRedBg,
            borderColor = RiskRedBorder,
            radius = 18.dp,
            contentPadding = 14.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = RiskRedText,
                    modifier = Modifier.padding(top = 1.dp).size(18.dp),
                )
                Text(
                    text = errorText(state.errorCode),
                    style = MaterialTheme.typography.bodyMedium,
                    color = RiskRedText,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        PrimaryButton(text = stringResource(Res.string.retry), onClick = { vm.retryBoot() })
    }
}
