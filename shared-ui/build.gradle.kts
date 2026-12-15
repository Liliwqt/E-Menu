import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
    alias(libs.plugins.kotlin.compose)
    id("org.jetbrains.compose") version "1.10.0"
}

kotlin {
    jvm("desktop") {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
    if (System.getProperty("os.name").startsWith("Mac")) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
            target.binaries.framework {
                baseName = "MenuPreview"
                isStatic = true
            }
        }
    }
    sourceSets {
        // Keep the offline sample catalog and its screens out of the Android APK.
        commonMain { kotlin.srcDir("src/previewMain/kotlin") }
        commonMain.dependencies {
            implementation(project(":shared"))
            implementation(libs.kotlinx.serialization.json)
            implementation("org.jetbrains.compose.runtime:runtime:1.10.0")
            implementation("org.jetbrains.compose.foundation:foundation:1.10.0")
            implementation("org.jetbrains.compose.material3:material3:1.9.0")
            implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
        }
        val desktopTest by getting {
            dependencies {
                implementation(libs.junit)
                implementation("org.jetbrains.compose.ui:ui-test-junit4:1.10.0")
            }
        }
        val desktopMain by getting {
            dependencies { implementation(compose.desktop.currentOs) }
        }
    }
}

compose.desktop {
    application { mainClass = "com.touch.ordering.ui.DesktopKt" }
}
