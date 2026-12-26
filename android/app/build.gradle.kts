import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val shared = rootProject.file("../shared")
val contract = rootProject.file("../contract")

fun properties(name: String) = Properties().apply { shared.resolve(name).reader(Charsets.UTF_8).use { load(it) } }

val brand = properties("brand.properties")
val releaseVersion = properties("release.properties")
val releaseStore: String? = System.getenv("ONEPUNCH_KEYSTORE_PATH")

android {
    namespace = "app.onepunch"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.onepunch"
        minSdk = 26
        targetSdk = 36
        versionCode = releaseVersion.getProperty("androidVersionCode").toInt()
        versionName = releaseVersion.getProperty("version")
        resValue("string", "app_name", brand.getProperty("displayName"))
        buildConfigField("String", "BRAND", "\"${brand.getProperty("name")}\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].assets.srcDir(shared)
    signingConfigs {
        if (!releaseStore.isNullOrBlank()) {
            create("ownerRelease") {
                storeFile = file(releaseStore)
                storePassword = System.getenv("ONEPUNCH_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ONEPUNCH_KEY_ALIAS")
                keyPassword = System.getenv("ONEPUNCH_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("release") {
            isDebuggable = false
            // Without the owner's credentials Gradle can still build an unsigned file.
            if (!releaseStore.isNullOrBlank()) signingConfig = signingConfigs.getByName("ownerRelease")
        }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "1g"
            it.inputs.dir(contract)
            it.inputs.dir(shared)
            // Where screen tests leave their pictures, when someone wants to look.
            System.getenv("ONEPUNCH_SCREENS")?.let { folder -> it.environment("ONEPUNCH_SCREENS", folder) }
        }
    }
    lint {
        abortOnError = true
        // The app is in Brazilian Portuguese only, and dependencies are updated by hand.
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable")
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
}
