plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Robolectric's Android runtime, fetched by Gradle so tests work offline / behind proxies.
val roboJars: Configuration by configurations.creating
val copyRoboJars by tasks.registering(Copy::class) {
    from(roboJars)
    into(layout.buildDirectory.dir("robolectric-jars"))
}

android {
    namespace = "tv.obsidian.home"
    compileSdk = 36

    defaultConfig {
        applicationId = "tv.obsidian.home"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "1.0.11"
        // GitHub "owner/repo" whose Releases hold new APKs (Settings > Updates).
        buildConfigField("String", "UPDATE_REPO", "\"${providers.gradleProperty("obsidian.repo").getOrElse("")}\"")
    }

    signingConfigs {
        // A fixed key lives in the repo so every build can update the copy already on the TV.
        create("obsidian") {
            storeFile = file("obsidian.keystore")
            storePassword = "obsidian"
            keyAlias = "obsidian"
            keyPassword = "obsidian"
        }
    }

    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("obsidian") }
        getByName("release") {
            // R8 optimizes Compose and the other libraries, which is most of the smoothness win.
            // Our own code and the small libraries are kept whole (see proguard-rules.pro).
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("obsidian")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources { excludes += setOf("META-INF/*.kotlin_module", "META-INF/versions/**", "META-INF/LICENSE*", "META-INF/NOTICE*") } }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roborazzi.test.record", "true")
                it.dependsOn(copyRoboJars)
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric-jars").get().asFile.absolutePath)
                it.maxHeapSize = "3g"
            }
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.05.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.tv:tv-material:1.1.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.zxing:core:3.5.3")
    implementation("dev.mobile:dadb:2.0.0")

    roboJars("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.50.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.50.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
