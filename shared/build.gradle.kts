import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
}

// Only ordinary Kotlin sources are supported here, never Kotlin scripts.
configurations.configureEach {
    if (name.startsWith("kotlinCompilerPluginClasspathJvm")) {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-scripting-compiler-embeddable")
    }
}

kotlin {
    // The pure JVM artifact serves Android and future desktop clients.
    jvm {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
    }
    sourceSets.jvmTest.dependencies {
        implementation(libs.junit)
    }
    if (System.getProperty("os.name").startsWith("Mac")) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
            target.binaries.framework {
                baseName = "MenuOrdering"
                isStatic = true
            }
        }
    }
}
