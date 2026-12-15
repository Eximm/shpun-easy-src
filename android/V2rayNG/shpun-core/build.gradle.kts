// Shpun Easy — platform-independent core logic (slots, network policy, activation payload).
// Shpun-owned module: not part of upstream v2rayNG. Keep it free of Android framework calls
// so that everything here is covered by plain JVM unit tests.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "online.shpyn.easy.core"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
            it.systemProperty("junit.platform.discovery.issue.severity.critical", "WARNING")
            // Optional real-APK check, see ApkInjectionManualTest
            System.getenv("SHPUN_TEST_APK")?.let { apk -> it.environment("SHPUN_TEST_APK", apk) }
            System.getenv("SHPUN_TEST_ENVELOPE")?.let { env -> it.environment("SHPUN_TEST_ENVELOPE", env) }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.gson)
    // Ed25519 verification on API 24+ (platform Ed25519 only exists from API 33).
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
