import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(project(":dns"))
    testImplementation(libs.junit)
}

// So the project-wide `./gradlew testDebugUnitTest` also runs this module's tests.
tasks.register("testDebugUnitTest") { dependsOn("test") }
