import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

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
            dependencies {
                implementation(compose.desktop.currentOs)
                // Ubuntu’s system WebKitGTK, not a bundled browser or a runtime download.
                implementation("net.java.dev.jna:jna:5.18.1")
            }
        }
    }
}

// The same public client configuration used by the portal. No server credentials.
val webKey = providers.environmentVariable("EMENU_FIREBASE_WEB_KEY").orElse("")
val desktopVersion = "1.2.2"
val clientConfig = tasks.register("desktopClientConfig") {
    inputs.property("webKey", webKey)
    inputs.property("version", desktopVersion)
    val file = layout.buildDirectory.file("generated/desktopClient/emenu.properties")
    outputs.file(file)
    doLast {
        file.get().asFile.apply {
            parentFile.mkdirs()
            writeText("version=$desktopVersion\napiKey=${webKey.get()}\n")
        }
    }
}
tasks.named<ProcessResources>("desktopProcessResources") { from(clientConfig) }
tasks.matching { it.name in setOf("packageMsi", "packageDeb", "createDistributable") }.configureEach {
    doFirst {
        check(webKey.get().matches(Regex("AIza[\\w-]{35}"))) { "Use firebase-tests/checkout/desktop.py package" }
    }
}

compose.desktop {
    application {
        mainClass = "com.touch.ordering.ui.DesktopKt"
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Msi)
            packageName = "E-Menu"
            packageVersion = desktopVersion
            vendor = "Touch"
            description = "Branch menu and Pay at Counter ordering"
            modules("java.net.http", "jdk.crypto.ec", "jdk.unsupported", "java.management")
            linux {
                packageName = "e-menu"
                debMaintainer = "touch.support1@gmail.com"
                menuGroup = "Office"
                shortcut = true
            }
            windows {
                menuGroup = "E-Menu"
                menu = true
                shortcut = true
                upgradeUuid = "4165f70d-16d8-422c-aaf8-5e9e645cef92"
            }
        }
    }
}
