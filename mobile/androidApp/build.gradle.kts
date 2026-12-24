import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinAndroid)
    alias(libs.plugins.composeCompiler)
}

val apiBaseUrl: String = providers.gradleProperty("parivaarpay.apiBaseUrl")
    .orElse(providers.environmentVariable("PARIVAARPAY_API_BASE_URL"))
    .orElse("http://10.0.2.2:8080")
    .get()
val apiUri: URI? = runCatching { URI(apiBaseUrl) }.getOrNull()

// Release signing is supplied at build time (CI secrets or local env), never
// committed. When absent, assembleRelease produces an unsigned APK.
val releaseKeystoreFile: String = providers.gradleProperty("parivaarpay.keystore.file")
    .orElse(providers.environmentVariable("PARIVAARPAY_KEYSTORE_FILE"))
    .orElse("")
    .get()
val releaseKeystorePassword: String = providers.gradleProperty("parivaarpay.keystore.password")
    .orElse(providers.environmentVariable("PARIVAARPAY_KEYSTORE_PASSWORD"))
    .orElse("")
    .get()
val releaseKeyAlias: String = providers.gradleProperty("parivaarpay.key.alias")
    .orElse(providers.environmentVariable("PARIVAARPAY_KEY_ALIAS"))
    .orElse("")
    .get()
val releaseKeyPassword: String = providers.gradleProperty("parivaarpay.key.password")
    .orElse(providers.environmentVariable("PARIVAARPAY_KEY_PASSWORD"))
    .orElse("")
    .get()
val hasReleaseKeystore: Boolean = releaseKeystoreFile.isNotBlank() && file(releaseKeystoreFile).exists()

// Firebase/FCM is optional at build time: pass values via Gradle properties or
// environment variables instead of committing google-services.json
// (PRODUCT §17.3). Empty values disable FCM gracefully at runtime.
fun firebaseValue(prop: String, env: String): String =
    providers.gradleProperty(prop)
        .orElse(providers.environmentVariable(env))
        .orElse("")
        .get()
        .let { if (it.contains("PENDING") || it.contains("REPLACE")) "" else it }

fun kotlinString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val fcmProjectId = firebaseValue("parivaarpay.firebase.projectId", "PARIVAARPAY_FIREBASE_PROJECT_ID")
val fcmApplicationId = firebaseValue("parivaarpay.firebase.applicationId", "PARIVAARPAY_FIREBASE_APPLICATION_ID")
val fcmApiKey = firebaseValue("parivaarpay.firebase.apiKey", "PARIVAARPAY_FIREBASE_API_KEY")
val fcmSenderId = firebaseValue("parivaarpay.firebase.gcmSenderId", "PARIVAARPAY_FIREBASE_GCM_SENDER_ID")

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

android {
    namespace = "com.parivaarpay.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.parivaarpay.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0-m3"
        manifestPlaceholders["apiScheme"] = apiUri?.scheme ?: "http"
        manifestPlaceholders["apiHost"] = apiUri?.host ?: "10.0.2.2"
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "FCM_PROJECT_ID", kotlinString(fcmProjectId))
        buildConfigField("String", "FCM_APPLICATION_ID", kotlinString(fcmApplicationId))
        buildConfigField("String", "FCM_API_KEY", kotlinString(fcmApiKey))
        buildConfigField("String", "FCM_SENDER_ID", kotlinString(fcmSenderId))
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(releaseKeystoreFile)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":composeApp"))
    implementation(project(":androidSafety"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.security.crypto)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.core)

    implementation(libs.zxing.core)
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mlkit.barcode)
    implementation(libs.firebase.messaging)
}
