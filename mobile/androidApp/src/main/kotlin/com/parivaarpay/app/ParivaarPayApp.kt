package com.parivaarpay.app

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.parivaarpay.safety.SafetySnapshotCollector
import com.parivaarpay.shared.data.ApiClient
import com.parivaarpay.shared.data.AppContainer
import com.parivaarpay.shared.data.AuthRepository
import com.parivaarpay.shared.data.DeviceSigner
import com.parivaarpay.shared.data.FamilyRepository
import com.parivaarpay.shared.data.KtorRealtimeSocketFactory
import com.parivaarpay.shared.data.OutboxStore
import com.parivaarpay.shared.data.PlatformServices
import com.parivaarpay.shared.data.PushRepository
import com.parivaarpay.shared.data.RealtimeChannel
import com.parivaarpay.shared.data.RealtimeClient
import com.parivaarpay.shared.data.RealtimeSocketFactory
import com.parivaarpay.shared.data.RequestOutbox
import com.parivaarpay.shared.data.RequestRepository
import com.parivaarpay.shared.data.SessionStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.qualifier.named
import org.koin.dsl.module
import java.util.concurrent.TimeUnit

class ParivaarPayApp : Application() {

    val container: AppContainer
        get() = GlobalContext.get().get()

    /** App-lifetime scope for realtime/outbox workers (no Activity leak). */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var firebaseReady = false

    override fun onCreate() {
        super.onCreate()
        val app = this
        firebaseReady = initializeFirebase()
        startKoin {
            modules(
                module {
                    single { AndroidSessionStore(app, BuildConfig.API_BASE_URL) }
                    single<SessionStore> { get<AndroidSessionStore>() }
                    single { KeystoreDeviceSigner() }
                    single<DeviceSigner> { get<KeystoreDeviceSigner>() }
                    single { SafetySnapshotCollector(app) }
                    single<PlatformServices> { AndroidPlatformServices(app, get(), get()) }
                    single(named("rest")) {
                        HttpClient(OkHttp) {
                            expectSuccess = false
                            engine {
                                config {
                                    connectTimeout(15, TimeUnit.SECONDS)
                                    readTimeout(25, TimeUnit.SECONDS)
                                    writeTimeout(25, TimeUnit.SECONDS)
                                }
                            }
                        }
                    }
                    // The WebSocket client needs its own long-lived HTTP client:
                    // no read timeout (server pings every 30 s) and the
                    // WebSockets plugin installed.
                    single(named("ws")) {
                        HttpClient(OkHttp) {
                            expectSuccess = false
                            install(WebSockets)
                            engine {
                                config {
                                    connectTimeout(15, TimeUnit.SECONDS)
                                    readTimeout(0, TimeUnit.MILLISECONDS)
                                    writeTimeout(25, TimeUnit.SECONDS)
                                }
                            }
                        }
                    }
                    single { ApiClient(get(named("rest")), get()) }
                    single {
                        AuthRepository(
                            api = get(),
                            signer = get(),
                            session = get(),
                            deviceInfo = { get<PlatformServices>().deviceInfo() },
                        )
                    }
                    single { FamilyRepository(get(), get()) }
                    single { RequestRepository(get()) }
                    single<OutboxStore> { SqliteOutboxStore(app) }
                    single {
                        RequestOutbox(
                            api = get(),
                            store = get(),
                            scope = app.applicationScope,
                            nowMillis = { System.currentTimeMillis() },
                        )
                    }
                    single { PushRepository(get()) }
                    single<RealtimeSocketFactory> { KtorRealtimeSocketFactory(get(named("ws"))) }
                    single<RealtimeChannel> {
                        RealtimeClient(
                            session = get(),
                            socketFactory = get(),
                            refreshAccessToken = { get<ApiClient>().refreshAccessToken() },
                            scope = app.applicationScope,
                        )
                    }
                    single {
                        AppContainer(
                            session = get(),
                            platform = get(),
                            api = get(),
                            auth = get(),
                            family = get(),
                            requests = get(),
                            realtime = get(),
                            outbox = get(),
                            push = get(),
                        )
                    }
                },
            )
        }
        // Apply the persisted app language before the first screen renders.
        val locale = runCatching { GlobalContext.get().get<SessionStore>().locale }.getOrNull() ?: "en"
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(locale))
        runCatching { MessagingNotifications.ensureChannels(this, locale) }
    }

    /** Manual Firebase options from BuildConfig (no google-services.json). */
    private fun initializeFirebase(): Boolean {
        val projectId = BuildConfig.FCM_PROJECT_ID.trim()
        val applicationId = BuildConfig.FCM_APPLICATION_ID.trim()
        val apiKey = BuildConfig.FCM_API_KEY.trim()
        val senderId = BuildConfig.FCM_SENDER_ID.trim()
        if (projectId.isEmpty() || applicationId.isEmpty() || apiKey.isEmpty() || senderId.isEmpty()) {
            return false
        }
        return try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                val options = FirebaseOptions.Builder()
                    .setProjectId(projectId)
                    .setApplicationId(applicationId)
                    .setApiKey(apiKey)
                    .setGcmSenderId(senderId)
                    .build()
                FirebaseApp.initializeApp(this, options)
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Fetches the current FCM registration token and uploads it for the
     * signed-in device (PUT /v1/devices/me/push-token). No-op when Firebase is
     * not configured at build time or the device is not signed in.
     */
    fun syncPushToken() {
        if (!firebaseReady) return
        val current = runCatching { container }.getOrNull() ?: return
        if (current.session.accessToken == null && current.session.refreshToken == null) return
        val task = runCatching { FirebaseMessaging.getInstance().token }.getOrNull() ?: return
        task.addOnCompleteListener { completed ->
            if (!completed.isSuccessful) return@addOnCompleteListener
            val token = completed.result?.trim().orEmpty()
            if (token.isNotEmpty()) uploadPushToken(token)
        }
    }

    fun uploadPushToken(token: String) {
        val clean = token.trim()
        if (clean.isEmpty()) return
        val current = runCatching { container }.getOrNull() ?: return
        if (current.session.accessToken == null && current.session.refreshToken == null) return
        applicationScope.launch {
            val session = current.session
            if (session.accessToken == null && session.refreshToken == null) return@launch
            // Best effort: the token is re-synced on next Ready/onNewToken.
            runCatching { current.push.registerToken(clean) }
        }
    }
}
