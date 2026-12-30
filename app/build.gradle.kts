plugins {
    id("com.android.application") version "8.9.2"
    id("org.jetbrains.kotlin.android") version "2.1.20"
}
android {
    namespace = "org.netpractice.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "org.netpractice.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 41
        versionName = "0.41.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation(files("libs/litert-1.4.1.aar", "libs/litert-api-1.4.1.aar"))
}
