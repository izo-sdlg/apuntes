plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.conexion.apuntes"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.conexion.apuntes"
        minSdk = 24
        targetSdk = 36
        versionCode = (findProperty("apuntes.versionCode") as? String)?.toIntOrNull() ?: 6
        versionName = (findProperty("apuntes.versionName") as? String)?.takeIf { it.isNotBlank() } ?: "1.1.3"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Firmado con la clave de depuracion: es una app personal que se
            // instala a mano, no pasa por Play Store.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all { testTask ->
            if (testTask.name.contains("Debug", ignoreCase = true)) {
                testTask.dependsOn("mergeDebugAssets")
                testTask.classpath += files(layout.buildDirectory.dir("intermediates/assets/debug/mergeDebugAssets"))
            }
        }
    }
}

dependencies {
    implementation("com.conexion.apuntes:nucleo") {
        // Android SDK ya incluye org.xmlpull.v1.* en android.jar; evitar clases duplicadas en DEX
        exclude(group = "net.sf.kxml")
        exclude(group = "xmlpull")
    }

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)

    // Backdrop blur real (RenderEffect en Android 13/14 — Honor Pad 9)
    implementation(libs.haze)

    // Entrada de baja latencia y Jetpack Ink (listas para Fase 3)
    implementation(libs.input.motionprediction)
    implementation(libs.graphics.core)
    implementation(libs.ink.authoring)
    implementation(libs.ink.brush)
    implementation(libs.ink.strokes)
    implementation(libs.ink.rendering)

    implementation(libs.coroutines.android)
    implementation(libs.pdfbox.android)

    testImplementation(libs.junit)
    testImplementation(libs.kxml2)
    testImplementation(libs.json)
}
