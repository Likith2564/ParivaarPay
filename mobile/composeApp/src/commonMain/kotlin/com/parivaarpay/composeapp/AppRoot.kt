package com.parivaarpay.composeapp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.parivaarpay.composeapp.state.AppState
import com.parivaarpay.composeapp.state.AppViewModel
import com.parivaarpay.composeapp.state.FamilyViewModel
import com.parivaarpay.composeapp.state.MaaViewModel
import com.parivaarpay.composeapp.theme.ParivaarPayTheme
import com.parivaarpay.composeapp.ui.AdminSetupScreen
import com.parivaarpay.composeapp.ui.BlockedScreen
import com.parivaarpay.composeapp.ui.BrandSplash
import com.parivaarpay.composeapp.ui.FamilyModeRoot
import com.parivaarpay.composeapp.ui.FatalScreen
import com.parivaarpay.composeapp.ui.JoinScreen
import com.parivaarpay.composeapp.ui.LoadingView
import com.parivaarpay.composeapp.ui.MaaModeRoot
import com.parivaarpay.composeapp.ui.OnboardingScreen
import com.parivaarpay.composeapp.ui.PendingScreen
import com.parivaarpay.composeapp.ui.RecoveryScreen
import com.parivaarpay.shared.data.AppContainer
import com.parivaarpay.shared.domain.Roles
import kotlinx.coroutines.delay

/**
 * Root composable hosted by androidApp's MainActivity. Owns the app-level
 * view model and switches between auth/onboarding, MAA mode and FAMILY mode.
 */
@Composable
fun AppRoot(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val appVm = remember(container) { AppViewModel(container, scope) }
    LaunchedEffect(appVm) { appVm.start() }
    val state by appVm.state.collectAsState()
    val realtimeEnabled = state is AppState.Ready
    LaunchedEffect(realtimeEnabled) { container.realtime.setEnabled(realtimeEnabled) }
    DisposableEffect(Unit) {
        onDispose {
            container.realtime.setEnabled(false)
            container.platform.setSecureScreen(false)
        }
    }
    // Keep the brand story on screen briefly even when local auth resolves instantly.
    var splashElapsed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(2500)
        splashElapsed = true
    }
    if (state is AppState.Loading || !splashElapsed) {
        ParivaarPayTheme { BrandSplash() }
    } else {
        when (val s = state) {
            AppState.Loading -> ParivaarPayTheme { BrandSplash() }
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
