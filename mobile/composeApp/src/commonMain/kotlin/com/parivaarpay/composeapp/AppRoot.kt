package com.parivaarpay.composeapp

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import com.parivaarpay.composeapp.state.AppState
import com.parivaarpay.composeapp.state.AppViewModel
import com.parivaarpay.composeapp.state.FamilyViewModel
import com.parivaarpay.composeapp.state.MaaViewModel
import com.parivaarpay.composeapp.theme.LocalReduceMotion
import com.parivaarpay.composeapp.theme.ParivaarPayTheme
import com.parivaarpay.composeapp.theme.SurfaceCanvas
import com.parivaarpay.composeapp.ui.AdminSetupScreen
import com.parivaarpay.composeapp.ui.BlockedScreen
import com.parivaarpay.composeapp.ui.BrandSplash
import com.parivaarpay.composeapp.ui.FamilyModeRoot
import com.parivaarpay.composeapp.ui.FatalScreen
import com.parivaarpay.composeapp.ui.JoinScreen
import com.parivaarpay.composeapp.ui.LoadingView
import com.parivaarpay.composeapp.ui.LocalBrandMarkBounds
import com.parivaarpay.composeapp.ui.LocalHomeBrandMarkAlpha
import com.parivaarpay.composeapp.ui.MaaModeRoot
import com.parivaarpay.composeapp.ui.OnboardingScreen
import com.parivaarpay.composeapp.ui.PendingScreen
import com.parivaarpay.composeapp.ui.RecoveryScreen
import com.parivaarpay.shared.data.AppContainer
import com.parivaarpay.shared.domain.Roles

/**
 * Root composable hosted by androidApp's MainActivity. Owns the app-level
 * view model and switches between auth/onboarding, MAA mode and FAMILY mode.
 *
 * The real target screen composes (and loads data) underneath the cold-start
 * brand reveal; from 1150ms the reveal fades it in while the tile glides into
 * the Home header slot.
 */
@Composable
fun AppRoot(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val appVm = remember(container) { AppViewModel(container, scope) }
    LaunchedEffect(appVm) { appVm.start() }
    DisposableEffect(container.platform) {
        container.platform.setInviteLinkListener { link -> appVm.openInviteLink(link) }
        container.platform.consumeInviteLink()?.let { link -> appVm.openInviteLink(link) }
        onDispose { container.platform.setInviteLinkListener(null) }
    }
    val state by appVm.state.collectAsState()
    val reduceMotion = container.platform.reduceMotion()
    var splashDone by remember { mutableStateOf(reduceMotion) }
    val headerMarkBounds = remember { mutableStateOf<Rect?>(null) }

    val realtimeEnabled = state is AppState.Ready
    LaunchedEffect(realtimeEnabled) { container.realtime.setEnabled(realtimeEnabled) }
    DisposableEffect(Unit) {
        onDispose {
            container.realtime.setEnabled(false)
            container.platform.setSecureScreen(false)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(SurfaceCanvas)) {
        CompositionLocalProvider(
            LocalBrandMarkBounds provides headerMarkBounds,
            LocalHomeBrandMarkAlpha provides if (splashDone) 1f else 0f,
            LocalReduceMotion provides reduceMotion,
        ) {
            AnimatedContent(
                targetState = state,
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(tween(0)).togetherWith(fadeOut(tween(0)))
                    } else {
                        fadeIn(tween(280)).togetherWith(fadeOut(tween(220)))
                    }
                },
                modifier = Modifier.fillMaxSize(),
                label = "appStateTransition",
            ) { s ->
                when (s) {
                    AppState.Loading -> ParivaarPayTheme { LoadingView() }
                    is AppState.Onboarding -> ParivaarPayTheme { OnboardingScreen(s, appVm) }
                    is AppState.AdminSetup -> ParivaarPayTheme { AdminSetupScreen(s, appVm) }
                    is AppState.Recovery -> ParivaarPayTheme { RecoveryScreen(s, appVm) }
                    is AppState.Join -> ParivaarPayTheme { JoinScreen(s, appVm) }
                    is AppState.Pending -> ParivaarPayTheme { PendingScreen(s, appVm) }
                    AppState.Blocked -> ParivaarPayTheme { BlockedScreen() }
                    is AppState.Fatal -> ParivaarPayTheme { FatalScreen(s, appVm) }
                    is AppState.Ready -> {
                        LaunchedEffect(s.memberId) {
                            container.platform.syncPushToken()
                            container.platform.ensureNotificationPermission()
                        }
                        if (s.role == Roles.PROTECTED) {
                            val maaVm = remember(s.memberId) { MaaViewModel(container, s.memberId, scope) }
                            LaunchedEffect(maaVm) { maaVm.start() }
                            MaaModeRoot(maaVm)
                        } else {
                            val familyVm = remember(s.memberId) { FamilyViewModel(container, s.memberId, scope) }
                            FamilyModeRoot(familyVm)
                        }
                    }
                }
            }
        }
        if (!splashDone) {
            ParivaarPayTheme {
                BrandSplash(
                    onFinish = { splashDone = true },
                    headerBounds = headerMarkBounds.value,
                )
            }
        }
    }
}
