import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("com.conexion.apuntes:nucleo")

    implementation(compose.desktop.currentOs)
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.ui)

    // Blur real 26dp sobre Skiko Desktop (SkImageFilter::MakeBlur)
    implementation(libs.haze)
    implementation(libs.coroutines.swing)

    testImplementation(libs.junit)
}

compose.desktop {
    application {
        mainClass = "com.conexion.apuntes.desktop.MainDesktopKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Apuntes"
            packageVersion = "1.0.0"
            description = "Apuntes Papel Calmo para Windows (PC + 2-en-1)"
            vendor = "Apuntes"
            modules("java.desktop", "java.logging", "java.xml", "jdk.unsupported")
        }
    }
}
