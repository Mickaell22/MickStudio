import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** Ajustes de este equipo, con claves incluidas: local.properties, que no va a Git. */
val ajustes = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val twitchClientId = (ajustes.getProperty("twitch.clientId") ?: System.getenv("TWITCH_CLIENT_ID") ?: "").trim()
require(twitchClientId.all { it.isLetterOrDigit() }) { "twitch.clientId tiene caracteres inválidos" }

android {
    namespace = "com.mickaell.mickstudio"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mickaell.mickstudio"
        // Android 10: desde ahi existen el estado termico y el audio interno.
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0"
        buildConfigField("String", "REPO", "\"${providers.gradleProperty("actualizaciones.repo").get()}\"")
        buildConfigField("String", "TWITCH_CLIENT_ID", "\"$twitchClientId\"")
    }

    // Sin firma configurada, assembleRelease deja un APK sin firmar en vez de fallar.
    ajustes.getProperty("firma.archivo")?.let { archivo ->
        signingConfigs.create("propia") {
            storeFile = file(archivo)
            storePassword = ajustes.getProperty("firma.clave")
            keyAlias = "mickstudio"
            keyPassword = storePassword
        }
        buildTypes.getByName("release") { signingConfig = signingConfigs.getByName("propia") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.github.pedroSG94.RootEncoder:library:2.8.2")
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    testImplementation("junit:junit:4.13.2")
    // En los tests de la PC el org.json de Android es un cascaron vacio.
    testImplementation("org.json:json:20240303")
}
