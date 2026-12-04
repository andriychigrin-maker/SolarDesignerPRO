plugins {
    alias(libs.plugins.android.application)
}

// Release APKs must always use the same private signing key. Keep the keystore
// outside the repository and provide these values through environment variables
// or GitHub Actions Secrets.
val releaseKeystorePath = System.getenv("SOLAR_KEYSTORE_PATH")
val releaseKeystorePassword = System.getenv("SOLAR_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("SOLAR_KEY_ALIAS")
val releaseKeyPassword = System.getenv("SOLAR_KEY_PASSWORD")
val releaseSigningReady = listOf(
    releaseKeystorePath,
    releaseKeystorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { !it.isNullOrBlank() }

val configuredVersionCode = providers.gradleProperty("VERSION_CODE").orNull?.toIntOrNull() ?: 10036
val configuredVersionName = providers.gradleProperty("VERSION_NAME").orNull ?: "1.0.36"

android {
    namespace = "com.solardesigner.pro"
    compileSdk {
        version = release(37)
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    defaultConfig {
        applicationId = "com.solardesigner.pro"
        minSdk = 24
        targetSdk = 37
        versionCode = configuredVersionCode
        versionName = configuredVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}