import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Signing rilis bersifat opsional: bila keystore.properties ada di root
// proyek (file lokal pemilik, TIDAK masuk repo), build release ditandatangani
// dengannya. Tanpa file itu, build debug dan CI tetap berjalan seperti biasa.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}
val hasReleaseSigning = keystorePropsFile.exists() &&
    keystoreProps.getProperty("storeFile") != null

android {
    namespace = "id.zen.zenread.app"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "id.zen.zenread.native"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "1.1.2"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    dexOptions {
        // CI kehabisan heap D8 saat mergeExtDexDebug (v1.1.1); beri ruang
        // lebih besar untuk dexing. Build lokal offline tetap memakai
        // GRADLE_OPTS yang sama seperti sebelumnya.
        javaMaxHeapSize = "3g"
    }
    lint {
        // Mesin build lokal tidak bisa mengunduh lint-gradle dari proses
        // Java; pemeriksaan rilis tetap lewat unit test + CI.
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    // Lapisan kompatibilitas ekstensi Mihon/Tachiyomi (v1.1): pustaka yang
    // diharapkan ekstensi dari aplikasi induk. Lihat NOTICE.md.
    // OkHttp 4.12: versi 5.3+ dikompilasi Kotlin 2.2, tidak terbaca compiler 2.0 proyek ini.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("io.reactivex:rxjava:1.3.8")
    implementation("uy.kohesive.injekt:injekt-core:1.16.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("androidx.preference:preference-ktx:1.2.1")
    testImplementation("junit:junit:4.13.2")
    // org.json asli untuk unit test JVM; di perangkat memakai org.json bawaan Android.
    testImplementation("org.json:json:20240303")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
