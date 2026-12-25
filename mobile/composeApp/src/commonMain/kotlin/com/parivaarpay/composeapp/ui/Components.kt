@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalResourceApi::class)

package com.parivaarpay.composeapp.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect as ComposeRoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.parivaarpay.composeapp.generated.resources.Res
import com.parivaarpay.composeapp.generated.resources.app_name
import com.parivaarpay.composeapp.generated.resources.brand_logo
import com.parivaarpay.composeapp.generated.resources.cd_back
import com.parivaarpay.composeapp.generated.resources.cd_read_aloud
import com.parivaarpay.composeapp.generated.resources.keypad_clear
import com.parivaarpay.composeapp.generated.resources.maa_amount_merchant_badge
import com.parivaarpay.composeapp.generated.resources.maa_amount_person_badge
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
import com.parivaarpay.composeapp.theme.InfoBlueBg
import com.parivaarpay.composeapp.theme.InfoBlueBorder
import com.parivaarpay.composeapp.theme.InfoBlueText
import com.parivaarpay.composeapp.theme.LocalMaaMode
import com.parivaarpay.composeapp.theme.LocalReduceMotion
import com.parivaarpay.composeapp.theme.ParivaarType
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
import com.parivaarpay.shared.domain.Money
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.painterResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

// ---------------------------------------------------------------------------
// Layout tokens (UI plan §4: flat colour, card radius 20, button radius 16,
// touch target 64 parent / 52 family)
// ---------------------------------------------------------------------------

val CardRadius = 20.dp
val ButtonRadius = 16.dp
val ScreenPaddingMaa = 20.dp
val ScreenPaddingFamily = 16.dp

/** Horizontal screen padding for the active mode. */
val screenHPad: Dp
    @Composable @ReadOnlyComposable get() = if (LocalMaaMode.current) ScreenPaddingMaa else ScreenPaddingFamily

/** Minimum touch target for the active mode. */
val touchTarget: Dp
    @Composable @ReadOnlyComposable get() = if (LocalMaaMode.current) 64.dp else 52.dp

// ---------------------------------------------------------------------------
// Motion & interaction helpers (UI plan: calm, short, never blocks taps)
// ---------------------------------------------------------------------------

const val ScreenTransitionMillis = 280

/** Short horizontal slide + fade for screen changes; reversed when going back. */
fun screenTransitionSpec(forward: Boolean, reduceMotion: Boolean): ContentTransform {
    if (reduceMotion) return fadeIn(tween(0)) togetherWith fadeOut(tween(0))
    val enter = fadeIn(tween(ScreenTransitionMillis)) +
        slideInHorizontally(tween(ScreenTransitionMillis)) { full ->
            if (forward) full / 4 else -(full / 4)
        }
    val exit = fadeOut(tween(ScreenTransitionMillis)) +
        slideOutHorizontally(tween(ScreenTransitionMillis)) { full ->
            if (forward) -(full / 4) else full / 4
        }
    return enter togetherWith exit
}

/** 0.97 press scale for cards/buttons; skipped when system animations are removed. */
@Composable
fun Modifier.pressScale(interactionSource: InteractionSource, enabled: Boolean = true): Modifier {
    if (!enabled || LocalReduceMotion.current) return this
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(100),
        label = "pressScale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Fades/expands a list row when it first appears; pair with animateContentSize on list cards. */
@Composable
fun AnimatedListRow(itemKey: Any?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (LocalReduceMotion.current) {
        key(itemKey) {
            Box(modifier) { content() }
        }
    } else {
        key(itemKey) {
            var shown by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { shown = true }
            AnimatedVisibility(
                visible = shown,
                enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                exit = fadeOut(tween(120)) + shrinkVertically(tween(160)),
            ) {
                Box(modifier) { content() }
            }
        }
    }
}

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

/** Flat emerald house/Rupee mark used across app, splash and onboarding. */
@Composable
fun BrandMark(size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(Res.drawable.brand_logo),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}

/** Bounds (px, root coordinates) of the Home header logo for the splash handoff. */
val LocalBrandMarkBounds = staticCompositionLocalOf<MutableState<Rect?>?> { null }

/** Keeps the static Home header mark hidden while the splash tile flies into it. */
val LocalHomeBrandMarkAlpha = staticCompositionLocalOf { 1f }

/**
 * Cold-start brand reveal, pixel-matched to the approved HTML demo:
 * 500ms still tile, 1500ms linear timeline (house/₹ contour draw via
 * PathMeasure, pulse, rotated clipped shine, wordmark rise, glide into the
 * Home header). Tap anywhere to skip straight to the target screen.
 */
@Composable
fun BrandSplash(
    modifier: Modifier = Modifier,
    onFinish: () -> Unit = {},
    headerBounds: Rect? = null,
) {
    ApplyStatusBarAppearance(darkChrome = false)
    val elapsed = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        delay(500)
        elapsed.animateTo(
            targetValue = 1500f,
            animationSpec = tween(durationMillis = 1500, easing = LinearEasing),
        )
        onFinish()
    }

    fun progress(t: Float, a: Float, b: Float): Float =
        ((t - a) / (b - a)).coerceIn(0f, 1f)

    fun easeInOutCubic(v: Float): Float {
        if (v < 0.5f) return 4f * v * v * v
        val c = -2f * v + 2f
        return 1f - (c * c * c) / 2f
    }

    fun easeOutCubic(v: Float): Float {
        val c = 1f - v
        return 1f - c * c * c
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinish,
            ),
    ) {
        val ms = elapsed.value
        val houseP = easeInOutCubic(progress(ms, 100f, 550f))
        val barOneP = easeOutCubic(progress(ms, 450f, 560f))
        val barTwoP = easeOutCubic(progress(ms, 520f, 630f))
        val curveP = easeOutCubic(progress(ms, 590f, 800f))
        val pulse = 1f + 0.04f * kotlin.math.sin(kotlin.math.PI.toFloat() * progress(ms, 800f, 950f))
        val handoffP = easeInOutCubic(progress(ms, 1150f, 1500f))
        val shineP = progress(ms, 850f, 1100f)
        val wordInP = easeOutCubic(progress(ms, 850f, 1100f))
        val wordOutP = progress(ms, 1150f, 1300f)
        val wordAlpha = wordInP * (1f - wordOutP)

        // Snapshot the real header slot when the handoff begins (1150ms).
        val target = remember(ms >= 1150f) { if (ms >= 1150f) headerBounds else null }
        val density = LocalDensity.current
        val centerX = maxWidth / 2f
        val centerY = maxHeight / 2f
        val startLeft = centerX - 56.dp * pulse
        val startTop = centerY - 56.dp * pulse
        val startSize = 112.dp * pulse
        val targetLeft = target?.let { with(density) { it.left.toDp() } }
        val targetTop = target?.let { with(density) { it.top.toDp() } }
        val targetSize = target?.let { with(density) { it.width.toDp() } }

        val tileLeft = if (target != null) startLeft * (1f - handoffP) + targetLeft!! * handoffP else startLeft
        val tileTop = if (target != null) startTop * (1f - handoffP) + targetTop!! * handoffP else startTop
        val tileSize = if (target != null) startSize * (1f - handoffP) + targetSize!! * handoffP else startSize
        val tileAlpha = if (target != null) 1f else 1f - handoffP
        val wordTop = centerY - 56.dp + 130.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SurfaceCanvas.copy(alpha = 1f - handoffP)),
        )

        Canvas(
            modifier = Modifier
                .offset(x = tileLeft, y = tileTop)
                .size(tileSize)
                .graphicsLayer { alpha = tileAlpha },
        ) {
            val k = size.width / 96f
            val rounded = Path().apply {
                addRoundRect(
                    ComposeRoundRect(
                        rect = Rect(0f, 0f, 96f * k, 96f * k),
                        cornerRadius = CornerRadius(24f * k, 24f * k),
                    ),
                )
            }

            drawRoundRect(
                color = BrandEmerald700,
                size = Size(96f * k, 96f * k),
                cornerRadius = CornerRadius(24f * k, 24f * k),
            )

            fun trim(path: Path, fraction: Float, strokeWidth: Float) {
                if (fraction <= 0f) return
                val measure = PathMeasure()
                measure.setPath(path, false)
                val length = measure.length
                if (length <= 0f) return
                val piece = Path()
                measure.getSegment(0f, length * fraction.coerceIn(0f, 1f), piece, true)
                drawPath(
                    path = piece,
                    color = Color.White,
                    style = Stroke(width = strokeWidth * k, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }

            // M20 75V44L48 21l28 23v31H20z, stroke 6.
            val house = Path().apply {
                moveTo(20f * k, 75f * k)
                lineTo(20f * k, 44f * k)
                lineTo(48f * k, 21f * k)
                lineTo(76f * k, 44f * k)
                lineTo(76f * k, 75f * k)
                close()
            }
            trim(house, houseP, 6f)

            // M38 43H59, stroke 4.5.
            val barOne = Path().apply {
                moveTo(38f * k, 43f * k)
                lineTo(59f * k, 43f * k)
            }
            trim(barOne, barOneP, 4.5f)

            // M38 50H59, stroke 4.5.
            val barTwo = Path().apply {
                moveTo(38f * k, 50f * k)
                lineTo(59f * k, 50f * k)
            }
            trim(barTwo, barTwoP, 4.5f)

            // M38 43H44C57 43 57 57 44 57H39L54 68, stroke 4.5.
            val curve = Path().apply {
                moveTo(38f * k, 43f * k)
                lineTo(44f * k, 43f * k)
                cubicTo(57f * k, 43f * k, 57f * k, 57f * k, 44f * k, 57f * k)
                lineTo(39f * k, 57f * k)
                lineTo(54f * k, 68f * k)
            }
            trim(curve, curveP, 4.5f)

            // White 20% rectangle, rotated 20° around (48,48), clipped to the tile.
            clipPath(rounded) {
                rotate(degrees = 20f, pivot = Offset(48f * k, 48f * k)) {
                    drawRect(
                        color = Color.White.copy(alpha = 0.20f),
                        topLeft = Offset((-60f + 190f * shineP) * k, -30f * k),
                        size = Size(22f * k, 160f * k),
                    )
                }
            }
        }

        Text(
            text = stringResource(Res.string.app_name),
            style = brandStyle(
                TextStyle(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 29.sp,
                ),
            ),
            color = TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = wordTop)
                .graphicsLayer {
                    alpha = wordAlpha
                    translationY = 12.dp.toPx() * (1f - wordInP)
                },
        )
    }
}

// ---------------------------------------------------------------------------
// Scaffold & chrome
// ---------------------------------------------------------------------------

/**
 * Shared page frame: background, system-bar insets, optional compact top bar,
 * scrollable body and optional pinned footer. All screens scroll instead of
 * clipping at large font sizes.
 */
@Composable
fun AppScaffold(
    modifier: Modifier = Modifier,
    topBar: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    scroll: Boolean = true,
    ime: Boolean = false,
    background: Color = SurfaceCanvas,
    contentPadding: PaddingValues? = null,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val hPad = screenHPad
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(background)
            .systemBarsPadding()
            .then(if (ime) Modifier.imePadding() else Modifier),
    ) {
        if (topBar != null) {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = hPad).padding(top = 8.dp, bottom = 4.dp)) {
                topBar()
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(contentPadding ?: PaddingValues(horizontal = hPad, vertical = 8.dp)),
            verticalArrangement = verticalArrangement,
        ) {
            content()
        }
        if (bottomBar != null) {
            Box(modifier = Modifier.fillMaxWidth()) { bottomBar() }
        }
    }
}

/** Compact top bar: inline arrow + title on the left, actions on the right. */
@Composable
fun AppTopBar(
    title: String? = null,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val touch = touchTarget
    val backDescription = if (onBack != null) stringResource(Res.string.cd_back) else null
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onBack != null) {
            val backInteraction = remember { MutableInteractionSource() }
            val haptics = LocalHapticFeedback.current
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = touch, minHeight = touch)
                    .pressScale(backInteraction)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = backInteraction,
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onBack()
                        },
                    )
                    .semantics { contentDescription = backDescription ?: "" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (trailing != null) trailing()
    }
}

/** Numbered/wordmark brand row used on Home. */
@Composable
fun BrandHeader(
    modifier: Modifier = Modifier,
    title: String = stringResource(Res.string.app_name),
    trailing: (@Composable () -> Unit)? = null,
) {
    val markAlpha = LocalHomeBrandMarkAlpha.current
    val boundsState = LocalBrandMarkBounds.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BrandMark(
            size = 36.dp,
            modifier = Modifier
                .graphicsLayer { alpha = markAlpha }
                .then(
                    if (boundsState != null) {
                        Modifier.onGloballyPositioned { boundsState.value = it.boundsInRoot() }
                    } else {
                        Modifier
                    },
                ),
        )
        Text(
            text = title,
            style = brandStyle(
                TextStyle(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 24.sp,
                ),
            ),
            color = TextPrimary,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) trailing()
    }
}

/** Round icon button with hairline border (back, speaker, close). */
@Composable
fun CircleIconSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = SurfaceCard,
    borderColor: Color = BorderSubtle,
    size: Dp = if (LocalMaaMode.current) 48.dp else 40.dp,
    contentDescription: String? = null,
    content: @Composable () -> Unit,
) {
    val touch = touchTarget
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = modifier
            .sizeIn(minWidth = touch, minHeight = touch)
            .pressScale(interactionSource)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            )
            .then(semanticsModifier),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(size),
            shape = CircleShape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = 0.dp,
        ) {
            Box(contentAlignment = Alignment.Center) { content() }
        }
    }
}

@Composable
fun SpeakerIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = stringResource(Res.string.cd_read_aloud),
    containerColor: Color = SurfaceCard,
    borderColor: Color = BorderSubtle,
) {
    CircleIconSurface(
        onClick = onClick,
        modifier = modifier,
        containerColor = containerColor,
        borderColor = borderColor,
        size = if (LocalMaaMode.current) 48.dp else 40.dp,
        contentDescription = contentDescription,
    ) {
        SpeakerGlyph(tint = TextPrimary, modifier = Modifier.size(if (LocalMaaMode.current) 26.dp else 22.dp))
    }
}

/** Legacy top bar name retained for shared dialogs/sheets. */
@Composable
fun ScreenTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    AppTopBar(title = title, onBack = onBack, modifier = modifier, trailing = trailing)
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
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = background,
        border = BorderStroke(1.dp, border),
        shadowElevation = 0.dp,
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
    BannerCard(text, RiskRedBg, RiskRedBorder, RiskRedText, Icons.Rounded.Warning, modifier)
}

@Composable
fun ValidationBanner(text: String?, modifier: Modifier = Modifier) {
    if (text.isNullOrBlank()) return
    BannerCard(text, RiskYellowBg, RiskYellowBorder, RiskYellowText, Icons.Rounded.Warning, modifier)
}

@Composable
fun NoticeBanner(text: String, modifier: Modifier = Modifier) {
    BannerCard(text, InfoBlueBg, InfoBlueBorder, InfoBlueText, Icons.Rounded.Info, modifier)
}

@Composable
fun SuccessBanner(text: String, modifier: Modifier = Modifier) {
    BannerCard(text, BrandEmerald50, BrandEmerald100, BrandEmerald700, Icons.Rounded.Check, modifier)
}

// ---------------------------------------------------------------------------
// Buttons — one filled primary per screen; everything else outlined or text
// ---------------------------------------------------------------------------

@Composable
fun ParivaarButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    containerColor: Color = BrandEmerald700,
    contentColor: Color = Color.White,
    borderColor: Color? = null,
    minHeight: Dp? = null,
    radius: Dp? = null,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val isMaa = LocalMaaMode.current
    val height = minHeight ?: if (isMaa) 64.dp else 52.dp
    val shape = RoundedCornerShape(radius ?: ButtonRadius)
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val interactive = enabled && !isLoading
    val outlined = borderColor != null
    Button(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        },
        enabled = interactive,
        modifier = modifier.heightIn(min = height).pressScale(interactionSource, enabled = interactive),
        shape = shape,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        border = borderColor?.let { BorderStroke(1.dp, it) },
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = if (outlined) SurfaceCard else SurfaceSubtle,
            disabledContentColor = TextTertiary,
        ),
        elevation = null,
        interactionSource = interactionSource,
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = if (interactive) contentColor else TextTertiary,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
        } else if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = BrandEmerald700,
    minHeight: Dp? = null,
    icon: ImageVector? = null,
    isLoading: Boolean = false,
) {
    ParivaarButton(
        text = text,
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        isLoading = isLoading,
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
    borderColor: Color = BorderSubtle,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    ParivaarButton(
        text = text,
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        containerColor = SurfaceCard,
        contentColor = contentColor,
        borderColor = borderColor,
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
    icon: ImageVector? = null,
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
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    TextButton(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        modifier = modifier.heightIn(min = touchTarget).pressScale(interactionSource, enabled = enabled),
        interactionSource = interactionSource,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) color else TextTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------------------
// Cards & containers
// ---------------------------------------------------------------------------

/** Flat white card with one corner radius (20dp) and hairline border. */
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
    val shape = RoundedCornerShape(radius ?: CardRadius)
    val padding = contentPadding ?: 16.dp
    val border = BorderStroke(borderWidth, borderColor)
    if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        val haptics = LocalHapticFeedback.current
        Surface(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
            enabled = enabled,
            modifier = modifier.fillMaxWidth().pressScale(interactionSource, enabled = enabled),
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            border = border,
            shadowElevation = shadowElevation,
            tonalElevation = 0.dp,
            interactionSource = interactionSource,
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

/** Flat action card: icon + label only, the whole card is the button. */
@Composable
fun ActionCard(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    caption: String? = null,
    enabled: Boolean = true,
    horizontal: Boolean = false,
) {
    AppCard(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        radius = CardRadius,
        contentPadding = if (horizontal) 16.dp else 18.dp,
    ) {
        if (horizontal) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                icon()
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!caption.isNullOrBlank()) {
                        Text(
                            text = caption,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                icon()
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!caption.isNullOrBlank()) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Single centred empty state: icon, one sentence, optional action. */
@Composable
fun EmptyState(
    text: String,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = SurfaceSubtle,
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { icon() }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )
        if (actionText != null && onAction != null) {
            SecondaryButton(
                text = actionText,
                onClick = onAction,
                modifier = Modifier.fillMaxWidth(),
                minHeight = if (LocalMaaMode.current) 64.dp else 52.dp,
            )
        }
    }
}

/** Tinted risk panel with an icon, title and bullet content. */
@Composable
fun RiskBox(
    level: String? = null,
    title: String? = null,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = if (level != null) riskPalette(level) else null
    val bg = palette?.background ?: SurfaceCard
    val border = palette?.border ?: BorderSubtle
    val fg = palette?.foreground ?: TextSecondary
    val headerIcon = icon ?: if (level == "GREEN") Icons.Rounded.Check else Icons.Rounded.Warning
    AppCard(
        modifier = modifier,
        containerColor = bg,
        borderColor = border,
        radius = CardRadius,
        contentPadding = 16.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(headerIcon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = fg,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            content()
        }
    }
}

/** One payment row used in history lists and recents. */
@Composable
fun PaymentRow(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    amountPaise: Long? = null,
    trailingText: String? = null,
    trailingSub: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val rowModifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)
    val inner: @Composable () -> Unit = {
        Row(
            modifier = rowModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) { icon() }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (amountPaise != null) {
                    MoneyText(
                        paise = amountPaise,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                } else if (!trailingText.isNullOrBlank()) {
                    Text(
                        text = trailingText,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (!trailingSub.isNullOrBlank()) {
                    Text(
                        text = trailingSub,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
    if (onClick != null) {
        Surface(onClick = onClick, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) { inner() }
    } else {
        inner()
    }
}

/** Centred status layout: calm icon, title, optional message/extra and actions. */
@Composable
fun StatusScreen(
    icon: @Composable () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    iconBackground: Color = BrandEmerald50,
    iconBorder: Color? = null,
    titleColor: Color = TextPrimary,
    message: String? = null,
    messageColor: Color = TextSecondary,
    iconSize: Dp = if (LocalMaaMode.current) 112.dp else 88.dp,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = iconBackground,
            border = iconBorder?.let { BorderStroke(1.dp, it) },
            modifier = Modifier.size(iconSize),
        ) {
            Box(contentAlignment = Alignment.Center) { icon() }
        }
        Text(
            text = title,
            style = brandStyle(if (LocalMaaMode.current) ParivaarType.MaaDisplayTitle else ParivaarType.FamilyHeadline),
            color = titleColor,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (!message.isNullOrBlank()) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = messageColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (extra != null) extra()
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
                PeopleGlyph(tint = fg, modifier = Modifier.size(14.dp))
            }
            Text(
                text = label,
                color = fg,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Formats integer paise using Indian grouping and tabular numerals. */
@Composable
fun MoneyText(
    paise: Long,
    style: TextStyle,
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
fun PaidTick(modifier: Modifier = Modifier, size: Dp = 96.dp, tint: Color = BrandEmerald700) {
    val reduceMotion = LocalReduceMotion.current
    val progress = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            progress.snapTo(1f)
        } else {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
        }
    }
    Canvas(modifier = modifier.size(size)) {
        drawCircle(color = tint)
        val w = this.size.width
        val stroke = w * 0.085f
        val p = progress.value
        val start = androidx.compose.ui.geometry.Offset(w * 0.28f, w * 0.52f)
        val mid = androidx.compose.ui.geometry.Offset(w * 0.44f, w * 0.68f)
        val end = androidx.compose.ui.geometry.Offset(w * 0.73f, w * 0.35f)
        val first = (p / 0.45f).coerceIn(0f, 1f)
        if (first > 0f) {
            drawLine(
                color = Color.White,
                start = start,
                end = androidx.compose.ui.geometry.Offset(
                    start.x + (mid.x - start.x) * first,
                    start.y + (mid.y - start.y) * first,
                ),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
        val second = ((p - 0.4f) / 0.6f).coerceIn(0f, 1f)
        if (second > 0f) {
            drawLine(
                color = Color.White,
                start = mid,
                end = androidx.compose.ui.geometry.Offset(
                    mid.x + (end.x - mid.x) * second,
                    mid.y + (end.y - mid.y) * second,
                ),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun NotPaidCross(modifier: Modifier = Modifier, size: Dp = 96.dp, tint: Color = RiskRedText) {
    Canvas(modifier = modifier.size(size)) {
        drawCircle(color = tint)
        val w = this.size.width
        val stroke = w * 0.085f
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
// Inputs & keypad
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
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        maxLines = maxLines,
        shape = RoundedCornerShape(ButtonRadius),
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

/** Shared numeric keypad (Amount entry and Admin PIN). */
@Composable
fun Keypad(
    onDigit: (Char) -> Unit,
    onClear: () -> Unit,
    onBackspace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
    )
    val keyHeight = if (LocalMaaMode.current) 64.dp else 56.dp
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (row in rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (ch in row) {
                    KeypadKey(onClick = { onDigit(ch) }, modifier = Modifier.weight(1f), height = keyHeight) {
                        Text(
                            text = ch.toString(),
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KeypadKey(onClick = onClear, modifier = Modifier.weight(1f), height = keyHeight) {
                Text(
                    text = stringResource(Res.string.keypad_clear),
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                )
            }
            KeypadKey(onClick = { onDigit('0') }, modifier = Modifier.weight(1f), height = keyHeight) {
                Text(
                    text = "0",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium,
                )
            }
            KeypadKey(onClick = onBackspace, modifier = Modifier.weight(1f), height = keyHeight) {
                BackspaceGlyph(tint = TextPrimary, modifier = Modifier.size(26.dp))
            }
        }
    }
}

@Composable
fun KeypadKey(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 60.dp,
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
        modifier = modifier.height(height).pressScale(interactionSource),
        shape = RoundedCornerShape(ButtonRadius),
        color = containerColor,
        border = BorderStroke(1.dp, BorderSubtle),
        shadowElevation = 0.dp,
        interactionSource = interactionSource,
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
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

/** Thin 1dp divider used between grouped rows. */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().height(1.dp).background(BorderSubtle))
}
