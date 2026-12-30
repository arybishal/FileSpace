import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Dedicated release signing key, kept OUTSIDE git in <project>/keystore/
// (never in repo/zip/release assets; backed up to the private
// private backup arranged separately). Same package + same key
// every release => updates install over the old app, no uninstall.
val keystorePropsFile = rootProject.file("keystore/keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}
val hasReleaseKeystore = keystorePropsFile.exists() &&
    rootProject.file("keystore/${keystoreProps.getProperty("storeFile", "")}").exists()
val appId = "com.arybishal.filespace"

android {
    namespace = appId
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = appId
        minSdk = 26
        targetSdk = 35
        versionCode = 17
        versionName = "0.4.0"
    }
    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file("keystore/${keystoreProps.getProperty("storeFile")}")
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // No debug-signing fallback (Batch C): without the
            // dedicated keystore a release build fails loudly below
            // instead of silently producing a wrong-key APK that
            // would not install over user installs.
            signingConfig = if (hasReleaseKeystore) signingConfigs.getByName("release")
                            else null
        }
    }
    lint { checkReleaseBuilds = false; abortOnError = false }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // Official Google Material icons (Material Symbols Rounded, Apache-2.0).
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
tasks.withType<JavaCompile>().configureEach { options.isFork = false }

// Release packaging without the dedicated keystore is a hard error;
// debug builds and unit-test compiles are unaffected.
gradle.taskGraph.whenReady {
    val releasePackaging = allTasks.any {
        it.name.matches(Regex("(assemble|bundle|package).*Release.*"))
    }
    if (releasePackaging && !hasReleaseKeystore) {
        throw GradleException(
            "FileSpace release build refused: dedicated release keystore " +
            "is missing (keystore/keystore.properties + store file). " +
            "Refusing to fall back to debug signing — a wrong-key APK " +
            "would not install over existing installs. Restore the " +
            "private keystore backup, or build the debug variant.")
    }
}
