plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

group = "dev.lekh.picodispatch"
version = "0.3.0"

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

application {
    mainClass.set("dev.lekh.picodispatch.core.DispatchCliKt")
}

dependencies {
    testImplementation(libs.junit)
}

tasks.test {
    testLogging {
        events("passed", "skipped", "failed")
    }
}
