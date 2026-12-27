import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "gr.addressai"
    compileSdk = 35
    defaultConfig {
        applicationId = "gr.addressai"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

// Free Greek OCR model, downloaded once at build time (Apache 2.0).
val downloadTessdata by tasks.registering {
    val dir = file("src/main/assets/tessdata")
    doLast {
        dir.mkdirs()
        mapOf(
            "ell.traineddata" to "https://github.com/tesseract-ocr/tessdata_best/raw/main/ell.traineddata"
        ).forEach { (name, url) ->
            val target = dir.resolve(name)
            if (!target.exists()) {
                val part = dir.resolve("$name.part")
                URI(url).toURL().openStream().use { Files.copy(it, part.toPath(), StandardCopyOption.REPLACE_EXISTING) }
                check(part.renameTo(target)) { "Could not save $name" }
            }
            check(target.length() > 500_000) { "$name is incomplete" }
        }
    }
}
tasks.named("preBuild") { dependsOn(downloadTessdata) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
