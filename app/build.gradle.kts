plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.koala.colis"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.koala.colis"
        minSdk = 26
        targetSdk = 35
        versionCode = 37
        versionName = "1.13.3"
    }

    signingConfigs {
        create("release") {
            storeFile = file("koalacolis.jks")
            storePassword = "koalacolis"
            keyAlias = "koalacolis"
            keyPassword = "koalacolis"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
        unitTests.all { it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2") }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    // Actualisation automatique en arrière-plan
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    // Scanner de code-barres Google (interface fournie, sans autorisation caméra)
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // Lecture d'une photo d'étiquette (code-barres + texte), sur le téléphone, sans connexion
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Injection du script de capture avant le chargement des pages de suivi
    implementation("androidx.webkit:webkit:1.12.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
