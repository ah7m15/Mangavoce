plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.mangavoice"
    compileSdk = 34
    defaultConfig {
        applicationId = "ru.mangavoice"
        minSdk = 24
        targetSdk = 34
        versionCode = 7
        versionName = "0.7"
        // только процессоры телефонов: так APK заметно меньше
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += listOf("onnx", "bin") }
}

dependencies {
    // файл скачивает сборка, см. tools/fetch_voice.sh
    implementation(files("libs/sherpa-onnx.aar"))
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.7.0")
}
