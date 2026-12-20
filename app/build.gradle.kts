import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Every GitHub build gets a higher version number, so a new APK installs over the old one.
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

// The same signing key on every build is what lets updates install over the old app.
// CI writes it to keystore/applejuice.jks from a repository secret.
val sharedKeystore = rootProject.file("keystore/applejuice.jks")

android {
    namespace = "com.piwza.applejuice"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.piwza.applejuice"
        minSdk = 29
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
    }

    signingConfigs {
        if (sharedKeystore.exists()) {
            create("shared") {
                storeFile = sharedKeystore
                storePassword = System.getenv("AJ_KEYSTORE_PASSWORD") ?: "applejuice"
                keyAlias = "applejuice"
                keyPassword = System.getenv("AJ_KEYSTORE_PASSWORD") ?: "applejuice"
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (sharedKeystore.exists()) signingConfig = signingConfigs.getByName("shared")
        }
        getByName("release") {
            isMinifyEnabled = false
            if (sharedKeystore.exists()) signingConfig = signingConfigs.getByName("shared")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
