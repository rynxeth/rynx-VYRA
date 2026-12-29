import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.rynx.workspace"
    compileSdk = 35

    defaultConfig {
        applicationId = "os.aryan.browser1"
        minSdk = 28
        targetSdk = 35
        versionCode = 46
        versionName = "2.9.2"
    }

    val keystorePath = System.getenv("KEYSTORE_FILE")
    val storePasswordEnv = System.getenv("KEYSTORE_PASSWORD")
    val keyAliasEnv = System.getenv("KEY_ALIAS")
    val keyPasswordEnv = System.getenv("KEY_PASSWORD")
    // Use a keystore file if CI provides one, otherwise decode the base64 secret.
    val keystoreBase64 = System.getenv("KEYSTORE_BASE64")
    val releaseStore = when {
        !keystorePath.isNullOrBlank() -> file(keystorePath)
        !keystoreBase64.isNullOrBlank() -> layout.buildDirectory.file("signing/release.jks").get().asFile.apply {
            parentFile.mkdirs()
            writeBytes(Base64.getMimeDecoder().decode(keystoreBase64))
        }
        else -> null
    }
    if (releaseStore != null &&
        releaseStore.exists() &&
        !storePasswordEnv.isNullOrBlank() &&
        !keyAliasEnv.isNullOrBlank() &&
        !keyPasswordEnv.isNullOrBlank()
    ) {
        signingConfigs {
            create("release") {
                storeFile = releaseStore
                storePassword = storePasswordEnv
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Never silently sign a release with the debug key.
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    testOptions {
        unitTests.isIncludeAndroidResources = false
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
