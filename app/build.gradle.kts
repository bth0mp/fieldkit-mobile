import java.security.MessageDigest

plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.3.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.20"
}

// A later commit never has a lower version code, so Android refuses to install an older build over a newer one.
// It is the commit time of what is built, in minutes since 2025: commits made within the same minute share a
// code. -Pfieldkit.versionCode=N sets it by hand (a copy of the sources without Git history needs that);
// without either it is 1.
fun commitVersionCode(): Int {
    (findProperty("fieldkit.versionCode") as String?)?.toIntOrNull()?.let { return it }
    val seconds = runCatching {
        providers.exec {
            commandLine("git", "log", "-1", "--format=%ct")
            isIgnoreExitValue = true
        }.standardOutput.asText.get().trim().toLong()
    }.getOrNull()
    if (seconds == null) {
        logger.warn("Fieldkit: no Git commit time and no -Pfieldkit.versionCode. This build gets version code 1 " +
            "and cannot be installed over a build with a higher one.")
        return 1
    }
    return ((seconds - 1_735_689_600L) / 60).toInt().coerceAtLeast(1)
}

android {
    namespace = "com.bth0mp.fieldkit.mobile"
    compileSdk = 36
    ndkVersion = "27.1.12297006"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    defaultConfig {
        applicationId = "com.bth0mp.fieldkit.mobile.review"
        minSdk = 26
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild { cmake { arguments += "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"; targets += "picture" } }
        targetSdk = 36
        versionCode = commitVersionCode()
        versionName = "0.1.0-dev"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

// Only the single-threaded OCR engine is shipped. Language files are optional.
val ocrBinary by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
val verifyOcrEngine by tasks.registering {
    val archive = ocrBinary.elements.map { it.single().asFile }
    inputs.file(archive)
    doLast {
        val actual = MessageDigest.getInstance("SHA-256").digest(archive.get().readBytes())
        check(actual.joinToString("") { "%02x".format(it) } ==
            "bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a") {
            "Unexpected OCR engine archive. Verify the dependency before updating its pinned digest."
        }
    }
}
tasks.named("preBuild").configure { dependsOn(verifyOcrEngine) }

dependencies {
    implementation(project(":engines"))
    ocrBinary("cz.adaptech.tesseract4android:tesseract4android:4.9.0@aar")
    implementation(files(ocrBinary))
    implementation(platform("androidx.compose:compose-bom:2025.08.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.exifinterface:exifinterface:1.3.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.2")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1")
    implementation("com.github.luben:zstd-jni:1.5.7-6@aar")
    implementation("org.jsoup:jsoup:1.18.3")
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly("com.github.luben:zstd-jni:1.5.7-6@jar")

}

// Local full gate for the unit tests. Every fixture must point at something real, and no test may be skipped.
val fixtureFiles = listOf("ZIM_SAMPLE")
val fixtureFolders = listOf("FIELDKIT_GGUF_FIXTURES", "FIELDKIT_VISION_FIXTURES", "FIELDKIT_VOICE_FIXTURES", "FIELDKIT_CPU_DIR")
// The model tests load the host bridge (fieldkit_cpu) from this folder. Without the variable they skip.
val bridgeFolder = System.getenv("FIELDKIT_CPU_DIR")?.takeIf { it.isNotBlank() }
tasks.withType<Test>().configureEach {
    if (bridgeFolder != null) systemProperty("java.library.path", bridgeFolder)
}
val verifyFixtures by tasks.registering {
    doFirst {
        val missing = fixtureFiles.filterNot { File(System.getenv(it).orEmpty()).isFile } +
            fixtureFolders.filterNot { name -> File(System.getenv(name).orEmpty()).let { it.isDirectory && !it.list().isNullOrEmpty() } }
        if (missing.isNotEmpty()) {
            throw GradleException("fullTest needs these fixtures set to a real file or folder: ${missing.joinToString(", ")}")
        }
        val bridge = File(System.getenv("FIELDKIT_CPU_DIR"), System.mapLibraryName("fieldkit_cpu"))
        if (!bridge.isFile) throw GradleException("fullTest needs the host bridge ${bridge.name} in FIELDKIT_CPU_DIR")
    }
}
val checkNoSkips by tasks.registering {
    // Never judge results that an earlier run left behind.
    dependsOn("testDebugUnitTest")
    doLast {
        val results = layout.buildDirectory.dir("test-results/testDebugUnitTest").get().asFile
        val files = results.listFiles().orEmpty().filter { it.name.startsWith("TEST-") && it.name.endsWith(".xml") }
        if (files.isEmpty()) throw GradleException("fullTest: no test results found, so nothing was checked.")
        val skipped = files
            .sumOf { file -> Regex("<testsuite [^>]*?skipped=\"(\\d+)\"").find(file.readText())?.groupValues?.get(1)?.toInt() ?: 0 }
        if (skipped > 0) throw GradleException("fullTest: $skipped test(s) were skipped. A fixture is probably missing or unreadable.")
    }
}
tasks.matching { it.name == "testDebugUnitTest" }.configureEach { mustRunAfter(verifyFixtures) }
val fullTest by tasks.registering {
    group = "verification"
    description = "Runs every unit test with all fixtures. Fails if a fixture is missing or any test is skipped."
    dependsOn(verifyFixtures, "testDebugUnitTest", checkNoSkips)
}
gradle.taskGraph.whenReady {
    // These must execute the tests, not reuse results from an earlier run with other fixtures.
    if (hasTask(":app:fullTest") || hasTask(":app:checkNoSkips")) tasks.named("testDebugUnitTest") { outputs.upToDateWhen { false } }
}
