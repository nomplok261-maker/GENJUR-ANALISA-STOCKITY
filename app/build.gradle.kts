plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

android {
    // Keep the source namespace so the copied Kotlin code and generated R references remain compatible.
    namespace = "com.genjur.stokityrobot"
    compileSdk = 35
    defaultConfig {
        // New application ID: installs separately from the original GENJUR APK.
        applicationId = "com.genjur.analisa.stockity"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }
    buildTypes { getByName("release") { isMinifyEnabled = false } }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    testImplementation("junit:junit:4.13.2")
}
