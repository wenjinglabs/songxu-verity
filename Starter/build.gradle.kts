import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseName = "0.4.25"
val pins = layout.buildDirectory.dir("generated/engine")
val core = rootProject.file("FCL/build/outputs/apk/preview/FCL-preview-$releaseName-arm64-v8a.apk")
// Previous signed engines are release inputs, never packaged in the starter.
val oldEngines = providers.gradleProperty("verityDeltaBases").orNull?.let { path ->
    rootProject.fileTree(path) { include("engine-*.apk") }.files.sortedBy { it.name }
}.orEmpty()
val pinEngine = tasks.register<Exec>("pinEngine") {
    dependsOn(":FCL:assemblePreview")
    inputs.files(core, rootProject.file("scripts/pin-engine.py"), rootProject.file("scripts/verity_delta.py"))
    inputs.files(oldEngines)
    outputs.dir(pins)
    commandLine("python3", "-B", rootProject.file("scripts/pin-engine.py"), core, pins.get().asFile, *oldEngines.toTypedArray())
}
tasks.named("preBuild") { dependsOn(pinEngine) }

android {
    namespace = "cn.songxu.start"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "cn.songxu.verity.debug"
        minSdk = 29
        ndk { abiFilters += "arm64-v8a" }
        targetSdk = 34
        versionCode = 1389
        versionName = releaseName
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    sourceSets.getByName("main").kotlin.srcDir("../shared/src/main/kotlin")
    sourceSets.getByName("main") {
        java.srcDirs("../shared/src/main/java", pins.get().dir("java").asFile)
        jniLibs.srcDir(pins.get().dir("jni").asFile)
    }
    packaging {
        dex { useLegacyPackaging = true }
        jniLibs { useLegacyPackaging = true }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity:1.13.0")
    implementation("com.github.HaoZai000.NexioUI:nexioui-android:0.1.7")
    implementation("com.github.HaoZai000.SoftGlass:softglass-android:0.1.6")
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
}
