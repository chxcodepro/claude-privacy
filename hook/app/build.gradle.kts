import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseStore = rootProject.file("../.signing/claude-privacy-release.p12")
val releaseProperties = rootProject.file("../.signing/release.properties")
val releaseCertificate = rootProject.file("release-certificate.pem")
val releaseAlias = "claude-privacy-release"
val releasePassword = Properties().apply {
    if (releaseProperties.isFile) releaseProperties.inputStream().use { load(it) }
}.getProperty("storePassword")

val verifyReleaseIdentity by tasks.registering {
    doLast {
        check(releaseStore.isFile && !releasePassword.isNullOrBlank() && releaseCertificate.isFile) {
            "Release signing files missing. Restore .signing/ from backup; see docs/SIGNING.md."
        }
        val store = KeyStore.getInstance("PKCS12").apply {
            releaseStore.inputStream().use { load(it, releasePassword.toCharArray()) }
        }
        val expected = releaseCertificate.inputStream().use {
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        }
        check(store.isKeyEntry(releaseAlias) && store.getCertificate(releaseAlias) == expected) {
            "Release key does not match hook/release-certificate.pem. Restore the original signing key."
        }
    }
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(verifyReleaseIdentity) }

tasks.withType<Test>().configureEach {
    // The APK contract test reads external samples that are not on the test classpath.
    for (key in listOf("CLAUDE_PREVIOUS_APK", "CLAUDE_CURRENT_APK", "CLAUDE_DUET_APK")) {
        inputs.file(providers.environmentVariable(key)).withPropertyName(key).optional()
    }
}

android {
    namespace = "dev.chx.claudeprivacy"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.chx.claudeprivacy"
        minSdk = 32
        targetSdk = 35
        versionCode = 30
        versionName = "0.2.9"

        val versions = rootProject.file("../apps/web/src/compact-claude-versions.txt")
        resValue("string", "compact_claude_versions", versions.readText().trim())
    }

    signingConfigs {
        create("release") {
            storeFile = releaseStore
            storeType = "PKCS12"
            storePassword = releasePassword
            keyAlias = releaseAlias
            keyPassword = releasePassword
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isDebuggable = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.android.tools.smali:smali-dexlib2:3.0.10")
    testImplementation("junit:junit:4.13.2")
    testImplementation("de.robv.android.xposed:api:82")
    testImplementation("org.json:json:20260814")
}
