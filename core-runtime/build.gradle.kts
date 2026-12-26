plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Pure Kotlin JVM module: depends only on JVM contracts (:core-domain, :provider-adapters).
dependencies {
    implementation(project(":core-domain"))
    implementation(project(":provider-adapters"))
    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
}
