import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

val apuntesVersionCode: Int = (findProperty("apuntes.versionCode") as? String)?.toIntOrNull() ?: 2
val apuntesVersionName: String = (findProperty("apuntes.versionName") as? String)?.takeIf { it.isNotBlank() } ?: "1.0.2"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

val generatedVersionResDir = layout.buildDirectory.dir("generated/resources/version")

val generateVersionProperties by tasks.registering {
    val outDir = generatedVersionResDir
    inputs.property("versionCode", apuntesVersionCode)
    inputs.property("versionName", apuntesVersionName)
    outputs.dir(outDir)
    doLast {
        val dir = outDir.get().asFile
        dir.mkdirs()
        dir.resolve("version_app.properties").writeText(
            "versionCode=$apuntesVersionCode\nversionName=$apuntesVersionName\n",
            Charsets.UTF_8,
        )
    }
}

sourceSets.named("main") {
    resources.srcDir(generateVersionProperties)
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

    // Renderizado nítido de PDFs de fondo y exportación PDF vectorial (AppendMode.APPEND)
    implementation(libs.pdfbox)

    // Índice local SQLite + FTS5 (en %LOCALAPPDATA%\Apuntes\indice.sqlite3, nunca en Drive)
    implementation(libs.sqlite.jdbc)

    testImplementation(libs.junit)
}

compose.desktop {
    application {
        mainClass = "com.conexion.apuntes.desktop.MainDesktopKt"
        jvmArgs(
            "-Xms64m",
            "-Xmx1024m",
            "-Dfile.encoding=UTF-8",
            "-Dsun.stdout.encoding=UTF-8",
            "-Dsun.stderr.encoding=UTF-8",
        )

        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Apuntes"
            packageVersion = apuntesVersionName
            description = "Apuntes Papel Calmo para Windows (PC + 2-en-1)"
            vendor = "Apuntes"
            copyright = "Apuntes Papel Calmo"

            // JRE minimo via jlink (0 dependencias de Java en la maquina destino)
            includeAllModules = false
            modules(
                "java.desktop",
                "java.logging",
                "java.sql",
                "java.xml",
                "jdk.httpserver",
                "jdk.unsupported",
            )

            fileAssociation(
                mimeType = "application/x-xopp",
                extension = "xopp",
                description = "Cuaderno Apuntes (Xournal++)",
            )

            windows {
                iconFile.set(project.file("iconos/Apuntes.ico"))
                menu = true
                menuGroup = "Apuntes"
                shortcut = true
                perUserInstall = true
                dirChooser = true
                upgradeUuid = "9B7E4F12-6C38-4A51-A31D-4F8C2E9D10A5"
            }
        }
    }
}
