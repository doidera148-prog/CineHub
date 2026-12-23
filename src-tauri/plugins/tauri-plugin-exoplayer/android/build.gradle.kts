plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
    id("org.jlleitschuh.gradle.ktlint") version "12.1.2"
}

android {
    buildFeatures {
        compose = true
    }

    namespace = "com.cinehub.exoplayer"
    compileSdk = 37

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
}

// Extensão FFmpeg do Media3 (áudio que o aparelho não decodifica). Não está no Maven: é compilada
// pelo workflow "ffmpeg-extension" e publicada no release "ffmpeg-ext-1.4.1". O job Android baixa o AAR
// e o desempacota aqui: classes.jar em libs/ e as bibliotecas nativas em src/main/jniLibs/.
// Sem esses arquivos, o app compila normalmente e usa só os decodificadores do aparelho.
val ffmpegClasses = file("libs/media3-decoder-ffmpeg-1.4.1-classes.jar")

dependencies {
    if (ffmpegClasses.exists()) {
        implementation(files(ffmpegClasses))
    }
    api(project(":tauri-android"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity:1.10.1")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3.adaptive:adaptive:1.3.0")
    // TV Material 1.0.1 inclui a correção de composição que evita ocultar o ExoPlayer em Surface.
    implementation("androidx.tv:tv-material:1.0.1")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    testImplementation("junit:junit:4.13.2")
    // The Tauri Android library keeps AppCompat as an implementation dependency.
    // Lifecycle host activities in this module's instrumented tests extend AppCompatActivity.
    androidTestImplementation("androidx.appcompat:appcompat:1.6.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.7.6")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.7.6")
}
