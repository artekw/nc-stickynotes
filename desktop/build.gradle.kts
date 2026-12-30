import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

// Ekrany, synchronizacja i teksty są wspólne z Androidem; te pliki zastępuje kod z src/main/kotlin.
val androidOnly = listOf("Alarms.kt", "App.kt", "MainActivity.kt", "Platform.kt", "Voice.kt", "WidgetSetup.kt", "Widgets.kt")
val res = rootDir.resolve("app/src/main/res")

/** Odpowiednik R z Androida: numer to miejsce na liście nazw. */
val generateR by tasks.registering {
    val files = fileTree(res) + fileTree("src/main/res")
    val out = layout.buildDirectory.dir("generated/r")
    inputs.files(files)
    outputs.dir(out)
    doLast {
        val names = sortedSetOf<String>()
        for (f in files) when (f.parentFile.name.substringBefore("-")) {
            "values" -> Regex("""<string name="(\w+)"""").findAll(f.readText()).forEach { names += "string/" + it.groupValues[1] }
            "drawable", "font" -> names += f.parentFile.name.substringBefore("-") + "/" + f.nameWithoutExtension
        }
        val list = names.toList()
        out.get().file("R.kt").asFile.writeText(buildString {
            appendLine("package pl.karteczki\n\nobject R {")
            for ((type, all) in list.withIndex().groupBy { it.value.substringBefore("/") }) {
                appendLine("    object $type {")
                for ((i, name) in all) appendLine("        const val ${name.substringAfter("/")} = ${i + 1}")
                appendLine("    }")
            }
            appendLine("    val names = listOf(\"\", ${list.joinToString { "\"$it\"" }})\n}")
        })
    }
}

kotlin {
    jvmToolchain(21)
    sourceSets {
        main {
            kotlin.srcDir(rootDir.resolve("app/src/main/java"))
            kotlin.srcDir(generateR)
            kotlin.exclude(androidOnly)
            kotlin.exclude { it.file.name in androidOnly }
        }
        test {
            kotlin.srcDir(rootDir.resolve("app/src/test/java"))
            kotlin.exclude { it.file.path.startsWith(rootDir.resolve("app/src/test").path) && it.file.extension == "kt" && it.file.name !in listOf("SyncScenarios.kt", "ChecklistTest.kt", "FormatTest.kt") }
        }
    }
}

tasks.processResources {
    from(res) { include("drawable*/**", "font/**", "values/strings.xml", "values-pl/strings.xml") }
    from("src/main/res") { into("linux") } // nadpisuje teksty o telefonie
    from("icon.png")
    from(rootDir.resolve("app/src/main/assets"))
}
tasks.processTestResources { from(rootDir.resolve("app/src/test/resources")) { include("*.jex") } }

dependencies {
    implementation(if (hasProperty("windows")) compose.desktop.windows_x64 else compose.desktop.currentOs) // -Pwindows: patrz windows/build.sh
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.json:json:20261213")
    implementation("org.xerial:sqlite-jdbc:3.55.0.0")
    implementation("io.github.kdroidfilter:composenativetray:1.3.3") // ikona w zasobniku (StatusNotifierItem)
    implementation("io.github.kdroidfilter:nucleus.darkmode-detector:1.12.0")
    runtimeOnly("org.slf4j:slf4j-nop:2.0.17")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.compose.ui:ui-test-junit4:1.13.0")
}

compose.desktop.application {
    mainClass = "pl.karteczki.MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Rpm)
        packageName = "Karteczki"
        packageVersion = "1.9.2"
        description = "Notatki synchronizowane z Nextcloud"
        vendor = "Artur Wronowski"
        licenseFile = rootDir.resolve("LICENSE")
        // sql: baza; crypto.ec: HTTPS; localedata: polskie daty i sortowanie
        modules("java.sql", "java.naming", "jdk.crypto.ec", "jdk.localedata", "jdk.unsupported")
        linux {
            packageName = "karteczki"
            iconFile = file("icon.png")
            menuGroup = "Office;Utility"
            appCategory = "Applications/Productivity"
            rpmLicenseType = "MIT"
            shortcut = true
        }
    }
    buildTypes.release.proguard.isEnabled = false
}

/** Pliki .jar programu dla Windows; resztę instalatora składa windows/build.sh. */
tasks.register<Sync>("windowsJars") {
    val jars = files(tasks.jar, configurations.runtimeClasspath)
    from(jars)
    into(layout.buildDirectory.dir("windows/app"))
    // Numer trzyma kolejność i rozdziela pliki o tej samej nazwie z androidx i org.jetbrains.
    eachFile { name = "%03d-%s".format(jars.files.indexOf(file), name) }
    duplicatesStrategy = DuplicatesStrategy.FAIL
}
