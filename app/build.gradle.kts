plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "br.fiesta.launcher"
    compileSdk = 34
    defaultConfig {
        applicationId = "br.fiesta.launcher"
        minSdk = 24
        targetSdk = 34
        versionCode = 17
        versionName = "0.17"
    }
    signingConfigs {
        create("release") {
            // A chave fica fora do repositório; a senha vem do montar_release.ps1 (DPAPI do Windows).
            storeFile = file("../../chaves/fiesta-release.keystore")
            storePassword = System.getenv("FIESTA_KS_PASS")
            keyAlias = "fiesta"
            keyPassword = System.getenv("FIESTA_KS_PASS")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
    lint { checkReleaseBuilds = false; abortOnError = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
}
