// Reference PICO Spatial SDK (PICO OS 6) Gradle configuration.
// Run `pico-cli project create --sdk-type spatial --template planar` to generate
// the full Android wrapper and vendor Maven repositories from your PICO SDK install.

plugins {
    id("com.android.application") version "8.7.0"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

android {
    namespace = "dev.lekh.picodispatch"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.lekh.picodispatch"
        minSdk = 32
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(platform("com.pico.spatial:bom:6.3.4"))
    implementation("com.pico.spatial.core:core")
    implementation("com.pico.spatial.foundation:foundation")
    implementation("com.pico.spatial.ui:foundation")
    implementation("com.pico.spatial.ui:platform")
    implementation("com.pico.spatial.ui:design")

    testImplementation("junit:junit:4.13.2")
}
