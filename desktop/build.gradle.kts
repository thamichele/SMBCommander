import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// SMBCommander for Linux: the SMB engine of :core under a Compose window. The .deb and the Arch package are made by
// packaging/linux from the folder that createDistributable leaves in build/compose/binaries/main/app
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

val appVersion = providers.gradleProperty("appVersion")

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// the line icons are the ones of the Android app, taken from there: one drawing for both
val sharedIcons = tasks.register<Sync>("sharedIcons") {
    from(rootProject.file("app/src/main/java/io/github/thamichele/smbcommander/ui/Icons.kt"))
    into(layout.buildDirectory.dir("shared-icons"))
}
kotlin.sourceSets.main { kotlin.srcDir(sharedIcons) }

tasks.processResources {
    from(rootProject.file("fdroid/icon.png")) { rename { "smbcommander.png" } }
    val version = appVersion.get()
    inputs.property("version", version)
    from(resources.text.fromString("version=$version\n").asFile()) { rename { "smbcommander-version.properties" } }
}

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.desktop.material3)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.jna)
    runtimeOnly(libs.slf4j.nop)
    testImplementation(libs.junit)
}

compose.desktop {
    application {
        mainClass = "io.github.thamichele.smbcommander.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.AppImage)
            packageName = "smbcommander"
            packageVersion = appVersion.get()
            // what the code and smbj use, from suggestRuntimeModules
            modules(
                "java.compiler", "java.instrument", "java.management", "java.naming", "java.rmi", "java.security.jgss",
                "java.sql", "jdk.crypto.ec", "jdk.unsupported",
            )
        }
    }
}
