package com.parivaarpay.app

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.parivaarpay.safety.SafetySnapshotCollector
import com.parivaarpay.shared.data.ApiClient
import com.parivaarpay.shared.data.AppContainer
import com.parivaarpay.shared.data.AuthRepository
import com.parivaarpay.shared.data.DeviceSigner
import com.parivaarpay.shared.data.FamilyRepository
import com.parivaarpay.shared.data.PlatformServices
import com.parivaarpay.shared.data.RequestRepository
import com.parivaarpay.shared.data.SessionStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.dsl.module
import java.util.concurrent.TimeUnit

class ParivaarPayApp : Application() {

    val container: AppContainer
        get() = GlobalContext.get().get()

    override fun onCreate() {
        super.onCreate()
        val app = this
        startKoin {
            modules(
                module {
                    single { AndroidSessionStore(app, BuildConfig.API_BASE_URL) }
                    single<SessionStore> { get<AndroidSessionStore>() }
                    single<DeviceSigner> { KeystoreDeviceSigner() }
                    single { SafetySnapshotCollector(app) }
                    single<PlatformServices> { AndroidPlatformServices(app, get(), get()) }
                    single {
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
                    single { ApiClient(get(), get()) }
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
                    single {
                        AppContainer(
                            session = get(),
                            platform = get(),
                            api = get(),
                            auth = get(),
                            family = get(),
                            requests = get(),
                        )
                    }
                },
            )
        }
        // Apply the persisted app language before the first screen renders.
        val locale = GlobalContext.get().get<SessionStore>().locale ?: "en"
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(locale))
    }
}
