import java.util.Properties

plugins {
    id("com.android.application")
}

// The key that signs the releases lives outside the repository: its path is in VAULT_KEYSTORE_PROPS, otherwise
// ~/.config/vault-tools/pdf-studio.properties (storeFile, storePassword, keyAlias, keyPassword). Without it the debug key is used.
val releaseProps = Properties().apply {
    val f = file(System.getenv("VAULT_KEYSTORE_PROPS") ?: "${System.getProperty("user.home")}/.config/vault-tools/pdf-studio.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}

android {
    namespace = "com.vaultsemplice.pdfstudio"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vaultsemplice.pdfstudio"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.1.0"
        testInstrumentationRunner = "com.vaultsemplice.pdfstudio.UiTest"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (releaseProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(releaseProps.getProperty("storeFile"))
                storePassword = releaseProps.getProperty("storePassword")
                keyAlias = releaseProps.getProperty("keyAlias")
                keyPassword = releaseProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    // Google adds an encrypted list of libraries to the package: there are no libraries here, and nothing unreadable goes in
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        checkReleaseBuilds = false
        disable += listOf("SetTextI18n", "ClickableViewAccessibility")
    }
}
