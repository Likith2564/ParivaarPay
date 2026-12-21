@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalResourceApi::class)

package com.parivaarpay.composeapp.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.parivaarpay.composeapp.generated.resources.Res
import com.parivaarpay.composeapp.generated.resources.app_name
import com.parivaarpay.composeapp.generated.resources.brand_logo
import com.parivaarpay.composeapp.generated.resources.cd_back
import com.parivaarpay.composeapp.generated.resources.cd_read_aloud
import com.parivaarpay.composeapp.generated.resources.maa_amount_merchant_badge
import com.parivaarpay.composeapp.generated.resources.maa_amount_person_badge
import com.parivaarpay.composeapp.generated.resources.onboarding_subtitle
import com.parivaarpay.composeapp.generated.resources.splash_story_1
import com.parivaarpay.composeapp.generated.resources.splash_story_2
import com.parivaarpay.composeapp.generated.resources.splash_story_3
import com.parivaarpay.composeapp.i18n.errorText
import com.parivaarpay.composeapp.i18n.riskLevelText
import com.parivaarpay.composeapp.i18n.riskPalette
import com.parivaarpay.composeapp.theme.ApplyStatusBarAppearance
import com.parivaarpay.composeapp.theme.BorderSubtle
import com.parivaarpay.composeapp.theme.BrandEmerald100
import com.parivaarpay.composeapp.theme.BrandEmerald50
import com.parivaarpay.composeapp.theme.BrandEmerald600
import com.parivaarpay.composeapp.theme.BrandEmerald700
import com.parivaarpay.composeapp.theme.BrandEmerald900
import com.parivaarpay.composeapp.theme.BrandNavy
import com.parivaarpay.composeapp.theme.InfoBlueBg
import com.parivaarpay.composeapp.theme.InfoBlueBorder
import com.parivaarpay.composeapp.theme.InfoBlueText
import com.parivaarpay.composeapp.theme.LocalMaaMode
import com.parivaarpay.composeapp.theme.ParivaarType
import com.parivaarpay.composeapp.theme.brandStyle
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
import com.parivaarpay.shared.domain.Money
import com.parivaarpay.shared.domain.RiskLevels
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// ---------------------------------------------------------------------------
// Loading / splash
// ---------------------------------------------------------------------------

@Composable
fun LoadingView(modifier: Modifier = Modifier, message: String? = null) {
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(color = BrandEmerald700, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
        if (message != null) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Brand mark used on splash / onboarding: the ParivaarPay family-shield tile. */
@Composable
fun BrandMark(size: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(size * 0.225f)
    Image(
        painter = painterResource(Res.drawable.brand_logo),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(size)
            .shadow(
                elevation = size * 0.16f,
                shape = shape,
                clip = false,
                ambientColor = Color(0x3324436F),
                spotColor = Color(0x3324436F),
            )
            .clip(shape),
    )
}

/** Calm branded splash: mark, wordmark, tagline and a short story of how ParivaarPay works. */
@Composable
fun BrandSplash(modifier: Modifier = Modifier) {
    ApplyStatusBarAppearance(darkChrome = false)
    val logoScale = remember { Animatable(0.72f) }
    val logoAlpha = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    val textShift = remember { Animatable(24f) }
    var storyIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        launch { logoAlpha.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing)) }
        launch { logoScale.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 360f)) }
        launch {
            delay(220)
            textAlpha.animateTo(1f, tween(durationMillis = 480, easing = FastOutSlowInEasing))
            textShift.animateTo(0f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
        }
        launch {
            delay(1000)
            storyIndex = 1
            delay(750)
            storyIndex = 2
        }
    }

    val halo = rememberInfiniteTransition(label = "splashHalo")
    val haloScale by halo.animateFloat(
        initialValue = 1f,
        targetValue = 1.26f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "haloScale",
    )
    val haloAlpha by halo.animateFloat(
        initialValue = 0.36f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "haloAlpha",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFFDFCF9), SurfaceCanvas, Color(0xFFF0F5F1)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(modifier = Modifier.size(172.dp), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(132.dp)
                        .graphicsLayer {
                            scaleX = haloScale
                            scaleY = haloScale
                            alpha = haloAlpha * logoAlpha.value
                        }
                        .border(1.5.dp, BrandEmerald700, CircleShape),
                )
                BrandMark(
                    size = 112.dp,
                    modifier = Modifier.graphicsLayer {
                        alpha = logoAlpha.value
                        scaleX = logoScale.value
                        scaleY = logoScale.value
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(Res.string.app_name),
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                ),
                color = BrandNavy,
                modifier = Modifier.graphicsLayer {
                    alpha = textAlpha.value
                    translationY = textShift.value
                },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(Res.string.onboarding_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp).graphicsLayer {
                    alpha = textAlpha.value
                    translationY = textShift.value
                },
            )
            Spacer(Modifier.height(40.dp))
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 24.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                AnimatedContent(
                    targetState = storyIndex,
                    transitionSpec = {
                        fadeIn(tween(durationMillis = 360)) togetherWith fadeOut(tween(durationMillis = 220))
                    },
                    label = "splashStory",
                ) { index ->
                    val story = when (index) {
                        0 -> Res.string.splash_story_1
                        1 -> Res.string.splash_story_2
                        else -> Res.string.splash_story_3
                    }
                    Text(
                        text = stringResource(story),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = BrandNavy.copy(alpha = 0.86f),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(3) { index ->
                    val active = index == storyIndex
                    Box(
                        modifier = Modifier
                            .height(4.dp)
                            .width(if (active) 20.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (active) BrandEmerald700 else BorderSubtle),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Banners
// ---------------------------------------------------------------------------

@Composable
private fun BannerCard(
    text: String,
    background: Color,
    border: Color,
    foreground: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(if (LocalMaaMode.current) 18.dp else 14.dp),
        color = background,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.padding(top = 2.dp).size(18.dp))
            Text(
                text = text,
                color = foreground,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun ErrorBanner(code: String?, modifier: Modifier = Modifier) {
    if (code.isNullOrBlank()) return
    ErrorMessageBanner(errorText(code), modifier)
}

@Composable
fun ErrorMessageBanner(text: String, modifier: Modifier = Modifier) {
    BannerCard(text, RiskRedBg, RiskRedBorder, RiskRedText, Icons.Filled.Warning, modifier)
}

@Composable
fun ValidationBanner(text: String?, modifier: Modifier = Modifier) {
    if (text.isNullOrBlank()) return
    BannerCard(text, RiskYellowBg, RiskYellowBorder, RiskYellowText, Icons.Filled.Warning, modifier)
}

@Composable
fun NoticeBanner(text: String, modifier: Modifier = Modifier) {
    BannerCard(text, InfoBlueBg, InfoBlueBorder, InfoBlueText, Icons.Filled.Info, modifier)
}

// ---------------------------------------------------------------------------
// Buttons
// ---------------------------------------------------------------------------

/**
 * Primary action button. 68.dp in Maa mode and 54.dp in Family mode with a
 * light haptic tick. Use [minHeight] only when a screen needs extra height.
 */
@Composable
fun ParivaarButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = Color.White,
    borderColor: Color? = null,
    minHeight: Dp? = null,
    radius: Dp? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val isMaa = LocalMaaMode.current
    val height = minHeight ?: if (isMaa) 68.dp else 54.dp
    val shape = RoundedCornerShape(radius ?: if (isMaa) 20.dp else 12.dp)
    val haptics = LocalHapticFeedback.current
    val interactive = enabled && !isLoading
    Button(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        },
        enabled = interactive,
        modifier = modifier.heightIn(min = height),
        shape = shape,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        border = borderColor?.let { BorderStroke(1.dp, it) },
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = if (borderColor != null) SurfaceSubtle else containerColor.copy(alpha = 0.32f),
            disabledContentColor = if (borderColor != null) TextTertiary else contentColor.copy(alpha = 0.9f),
        ),
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = contentColor,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
        } else if (leading != null) {
            leading()
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
    minHeight: Dp? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    ParivaarButton(
        text = text,
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        containerColor = color,
        contentColor = Color.White,
        minHeight = minHeight,
        icon = icon,
    )
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    minHeight: Dp? = null,
    contentColor: Color = TextPrimary,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    ParivaarButton(
        text = text,
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        containerColor = SurfaceCard,
        contentColor = contentColor,
        borderColor = BorderSubtle,
        minHeight = minHeight,
        icon = icon,
        leading = leading,
    )
}

@Composable
fun TintedButton(
    text: String,
    onClick: () -> Unit,
    background: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    borderColor: Color? = null,
    minHeight: Dp? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    ParivaarButton(
        text = text,
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        containerColor = background,
        contentColor = contentColor,
        borderColor = borderColor ?: contentColor.copy(alpha = 0.22f),
        minHeight = minHeight,
        icon = icon,
    )
}

@Composable
fun TextLinkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = BrandEmerald700,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Text(text = text, style = MaterialTheme.typography.labelMedium, color = if (enabled) color else TextTertiary)
    }
}

// ---------------------------------------------------------------------------
// Cards & containers
// ---------------------------------------------------------------------------

/** Flat card with a hairline border; no heavy drop shadows (spec §3). */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    containerColor: Color = SurfaceCard,
    borderColor: Color = BorderSubtle,
    borderWidth: Dp = 1.dp,
    radius: Dp? = null,
    shadowElevation: Dp = 0.dp,
    contentPadding: Dp? = null,
    contentColor: Color = TextPrimary,
    content: @Composable () -> Unit,
) {
    val isMaa = LocalMaaMode.current
    val shape = RoundedCornerShape(radius ?: if (isMaa) 24.dp else 20.dp)
    val padding = contentPadding ?: if (isMaa) 20.dp else 16.dp
    val border = BorderStroke(borderWidth, borderColor)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            border = border,
            shadowElevation = shadowElevation,
            tonalElevation = 0.dp,
        ) {
            Box(Modifier.padding(padding)) { content() }
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            border = border,
            shadowElevation = shadowElevation,
            tonalElevation = 0.dp,
        ) {
            Box(Modifier.padding(padding)) { content() }
        }
    }
}

/** Round icon button with hairline border (back, speaker, close). */
@Composable
fun CircleIconSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = SurfaceCard,
    borderColor: Color = BorderSubtle,
    size: Dp = 46.dp,
    contentDescription: String? = null,
    content: @Composable () -> Unit,
) {
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Surface(
        onClick = onClick,
        modifier = modifier.size(size).then(semanticsModifier),
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
fun SpeakerIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = stringResource(Res.string.cd_read_aloud),
    containerColor: Color = SurfaceSubtle,
    borderColor: Color = BorderSubtle,
) {
    CircleIconSurface(
        onClick = onClick,
        modifier = modifier,
        containerColor = containerColor,
        borderColor = borderColor,
        size = 48.dp,
        contentDescription = contentDescription,
    ) {
        SpeakerGlyph(tint = TextPrimary, modifier = Modifier.size(24.dp))
    }
}

/** Header row with an optional back button, title and trailing action. */
@Composable
fun ScreenTopBar(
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
            CircleIconSurface(
                onClick = onBack,
                size = 44.dp,
                contentDescription = stringResource(Res.string.cd_back),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) trailing()
    }
}

// ---------------------------------------------------------------------------
// Risk, status, money & payee
// ---------------------------------------------------------------------------

@Composable
fun RiskBadge(level: String, modifier: Modifier = Modifier) {
    val palette = riskPalette(level)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = palette.background,
        border = BorderStroke(1.dp, palette.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(palette.foreground),
            )
            Text(
                text = riskLevelText(level).uppercase(),
                color = palette.foreground,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
            )
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    background: Color = SurfaceSubtle,
    foreground: Color = TextSecondary,
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = background,
        border = BorderStroke(1.dp, borderColor ?: foreground.copy(alpha = 0.28f)),
    ) {
        Text(
            text = text,
            color = foreground,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

/** Distinguishes a real merchant from a person to prevent spoofed names. */
@Composable
fun PayeeBadge(isMerchant: Boolean, modifier: Modifier = Modifier) {
    val bg = if (isMerchant) BrandEmerald50 else RiskYellowBg
    val border = if (isMerchant) BrandEmerald100 else RiskYellowBorder
    val fg = if (isMerchant) BrandEmerald700 else RiskYellowText
    val label = stringResource(
        if (isMerchant) Res.string.maa_amount_merchant_badge else Res.string.maa_amount_person_badge,
    )
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (isMerchant) {
                StorefrontGlyph(tint = fg, modifier = Modifier.size(14.dp))
            } else {
                Icon(Icons.Filled.Person, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            }
            Text(
                text = label.uppercase(),
                color = fg,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
            )
        }
    }
}

/** Formats integer paise using Indian grouping and tabular numerals. */
@Composable
fun MoneyText(
    paise: Long,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
) {
    Text(
        text = Money.formatIndian(paise),
        style = style.copy(fontFeatureSettings = "tnum"),
        color = color,
        fontWeight = fontWeight,
        textAlign = textAlign,
        modifier = modifier,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = TextSecondary) {
    Text(
        text = text.uppercase(),
        style = brandStyle(ParivaarType.SectionLabel),
        color = color,
        modifier = modifier,
    )
}

// ---------------------------------------------------------------------------
// Outcome marks
// ---------------------------------------------------------------------------

@Composable
fun PaidTick(modifier: Modifier = Modifier, size: Dp = 88.dp, tint: Color = BrandEmerald700) {
    Canvas(modifier = modifier.size(size)) {
        drawCircle(color = tint)
        val w = this.size.width
        val stroke = w * 0.075f
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.28f, w * 0.52f),
            end = androidx.compose.ui.geometry.Offset(w * 0.44f, w * 0.68f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.44f, w * 0.68f),
            end = androidx.compose.ui.geometry.Offset(w * 0.73f, w * 0.35f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun NotPaidCross(modifier: Modifier = Modifier, size: Dp = 88.dp, tint: Color = RiskRedText) {
    Canvas(modifier = modifier.size(size)) {
        drawCircle(color = tint)
        val w = this.size.width
        val stroke = w * 0.075f
        drawLine(
            Color.White,
            androidx.compose.ui.geometry.Offset(w * 0.32f, w * 0.32f),
            androidx.compose.ui.geometry.Offset(w * 0.68f, w * 0.68f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            Color.White,
            androidx.compose.ui.geometry.Offset(w * 0.68f, w * 0.32f),
            androidx.compose.ui.geometry.Offset(w * 0.32f, w * 0.68f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

// ---------------------------------------------------------------------------
// Inputs & misc
// ---------------------------------------------------------------------------

@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    supportingText: String? = null,
    enabled: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
) {
    val isMaa = LocalMaaMode.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        maxLines = maxLines,
        shape = RoundedCornerShape(if (isMaa) 18.dp else 14.dp),
        label = { Text(label) },
        supportingText = supportingText?.let { { Text(it) } },
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = BrandEmerald700,
            unfocusedBorderColor = BorderSubtle,
            disabledBorderColor = BorderSubtle,
            focusedContainerColor = SurfaceCard,
            unfocusedContainerColor = SurfaceCard,
            disabledContainerColor = SurfaceSubtle,
            cursorColor = BrandEmerald700,
            focusedLabelColor = BrandEmerald700,
            unfocusedLabelColor = TextSecondary,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedSupportingTextColor = TextSecondary,
            unfocusedSupportingTextColor = TextSecondary,
        ),
    )
}

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        color = TextPrimary,
        fontWeight = FontWeight.Bold,
        modifier = modifier,
    )
}

@Composable
fun RowActions(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}
