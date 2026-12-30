import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jlleitschuh.gradle.ktlint") version "12.1.2"
}

android {
    namespace = "com.cinehub.exoplayer"
    compileSdk = 37

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.fromTarget("17")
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

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    testImplementation("junit:junit:4.13.2")
    // The Tauri Android library keeps AppCompat as an implementation dependency.
    // Lifecycle host activities in this module's instrumented tests extend AppCompatActivity.
    androidTestImplementation("androidx.appcompat:appcompat:1.6.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
