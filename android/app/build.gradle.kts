plugins {
    id("com.android.application")
    id("dev.flutter.flutter-gradle-plugin")
}

val releaseSigning = listOf(
    "ROADTRACK_KEYSTORE_PATH",
    "ROADTRACK_KEYSTORE_PASSWORD",
    "ROADTRACK_KEY_ALIAS",
    "ROADTRACK_KEY_PASSWORD",
).associateWith { providers.environmentVariable(it).orNull }
val hasReleaseSigning = releaseSigning.values.any { it != null }
require(!hasReleaseSigning || releaseSigning.values.all { !it.isNullOrBlank() }) {
    "Set all ROADTRACK release signing environment variables or none of them."
}

android {
    namespace = "com.strakarce.carmetrics"
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "com.strakarce.carmetrics"
        minSdk = flutter.minSdkVersion
        targetSdk = flutter.targetSdkVersion
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("production") {
                storeFile = file(releaseSigning.getValue("ROADTRACK_KEYSTORE_PATH")!!)
                storePassword = releaseSigning.getValue("ROADTRACK_KEYSTORE_PASSWORD")
                keyAlias = releaseSigning.getValue("ROADTRACK_KEY_ALIAS")
                keyPassword = releaseSigning.getValue("ROADTRACK_KEY_PASSWORD")
                require(storeFile!!.isFile) { "The ROADTRACK release keystore does not exist." }
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (hasReleaseSigning) "production" else "debug")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
