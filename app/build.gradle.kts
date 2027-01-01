plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.g501.inputcapture"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.g501.inputcapture"
        minSdk = 28
        targetSdk = 32
        versionCode = 2
        versionName = "0.2"
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val ndkBuild = providers.environmentVariable("ANDROID_NDK_HOME")
    .orElse(providers.environmentVariable("ANDROID_NDK_ROOT"))

val buildInputHelper by tasks.registering(Exec::class) {
    val ndk = ndkBuild.orNull
    if (ndk == null) {
        throw GradleException(
            "ANDROID_NDK_HOME tanımlı değil. Android NDK 27.2.12479018 kurup ANDROID_NDK_HOME değişkenini ayarlayın."
        )
    }
    commandLine(
        "$ndk/ndk-build",
        "NDK_PROJECT_PATH=${project.projectDir.parentFile}",
        "APP_BUILD_SCRIPT=${project.projectDir}/src/main/cpp/Android.mk",
        "NDK_APPLICATION_MK=${project.projectDir}/src/main/cpp/Application.mk",
        "NDK_LIBS_OUT=${layout.buildDirectory.get().asFile}/native-libs"
    )
    doLast {
        val libs = layout.buildDirectory.dir("native-libs").get().asFile
        val assets = file("src/main/assets").apply { mkdirs() }
        listOf("arm64-v8a", "armeabi-v7a").forEach { abi ->
            val binary = file("${libs.absolutePath}/$abi/input_capture")
            if (!binary.exists()) {
                throw GradleException("Native yardımcı dosya oluşturulamadı: $binary")
            }
            binary.copyTo(file("${assets.absolutePath}/input_capture-$abi"), overwrite = true)
        }
    }
}

tasks.named("preBuild").configure { dependsOn(buildInputHelper) }
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    kotlinOptions {
        jvmTarget = "17"
    }
}
