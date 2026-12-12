import java.net.Inet4Address
import java.net.NetworkInterface

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

fun detectHostLanIp(): String = runCatching {
    NetworkInterface.getNetworkInterfaces().toList()
        .asSequence()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .filterNot { iface ->
            val name = iface.displayName.lowercase()
            name.contains("vethernet") || name.contains("wsl") || name.contains("docker") || name.contains("virtual")
        }
        .flatMap { it.inetAddresses.toList().asSequence() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress && !it.isLoopbackAddress }
        ?.hostAddress
}.getOrNull() ?: "127.0.0.1"

android {
    namespace = "in.samadhansetu.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "in.samadhansetu.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField(
            "String",
            "CLOUD_API_BASE_URL",
            "\"https://ais-pre-wjyvumhdyji3gkejck4p2g-197793498941.asia-southeast1.run.app\"",
        )
        buildConfigField(
            "String",
            "LAN_API_BASE_URL",
            "\"http://${detectHostLanIp()}:8000\"",
        )
        buildConfigField(
            "String",
            "DEFAULT_API_BASE_URL",
            "\"https://ais-pre-wjyvumhdyji3gkejck4p2g-197793498941.asia-southeast1.run.app\"",
        )
        val googleWebClientId = (project.findProperty("GOOGLE_WEB_CLIENT_ID") as? String)
            ?: System.getenv("GOOGLE_CLIENT_ID")
            ?: ""
        buildConfigField(
            "String",
            "GOOGLE_WEB_CLIENT_ID",
            "\"$googleWebClientId\"",
        )
    }

    buildTypes {
        debug {
            buildConfigField(
                "String",
                "DEFAULT_API_BASE_URL",
                "\"http://10.0.2.2:8000\"",
            )
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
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
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.gson)
    implementation(libs.coil.compose)

    implementation(libs.play.services.location)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)

    debugImplementation(libs.androidx.ui.tooling)
}
