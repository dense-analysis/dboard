import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import com.android.build.api.artifact.SingleArtifact
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application") version "8.9.1"
    kotlin("android") version "2.1.20"
}

val downloadPermissions = listOf(
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
    "android.permission.INTERNET",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.RECORD_AUDIO",
)

android {
    namespace = "org.dboard"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    androidResources.noCompress += "gzip"
    // Compress both ABIs and DEX in the universal APK. Android extracts
    // the device's native libraries at install time.
    packaging {
        jniLibs.useLegacyPackaging = true
        dex.useLegacyPackaging = true
    }
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "org.dboard"
        minSdk = 28
        targetSdk = 35
        versionCode = 10
        versionName = "0.4.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_static"
                targets += listOf("dboard_language", "dboard_audio")
            }
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    externalNativeBuild {
        cmake {
            path = file("CMakeLists.txt")
            version = "3.22.1"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
        create("offline") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
        }
    }
    for (type in listOf("debug", "release")) {
        sourceSets.getByName(type) {
            manifest.srcFile("src/downloads/AndroidManifest.xml")
            java.srcDir("src/downloads/kotlin")
            res.srcDir("src/downloads/res")
        }
    }
    for (source in listOf("testDebug", "testRelease")) {
        sourceSets.getByName(source).java.srcDir("src/testDownloads/kotlin")
    }
    testOptions.unitTests.all {
        it.maxHeapSize = "4g"
        it.workingDir = projectDir
        it.systemProperty("java.library.path", file("build/host").absolutePath)
        it.systemProperty("dboard.models", providers.gradleProperty("testModels").orNull.orEmpty())
        it.systemProperty("dboard.swipe", providers.gradleProperty("swipeModels").orNull.orEmpty())
        it.systemProperty("dboard.sentences", providers.gradleProperty("swipeSentences").orNull.orEmpty())
        it.systemProperty("dboard.strokes", providers.gradleProperty("swipeStrokes").orNull.orEmpty())
        it.systemProperty("dboard.compareHistory", providers.gradleProperty("compareSwipeHistory").orNull.orEmpty())
        it.systemProperty("dboard.transfer", providers.gradleProperty("swipeTransfer").orNull.orEmpty())
        it.systemProperty("dboard.profiles", providers.gradleProperty("swipeProfiles").orNull.orEmpty())
        it.systemProperty("dboard.verifyDownloads", providers.gradleProperty("verifyDownloads").orNull.orEmpty())
        it.systemProperty("dboard.speech", providers.gradleProperty("speechData").orNull.orEmpty())
        it.systemProperty("dboard.meeting", providers.gradleProperty("meeting").orNull.orEmpty())
        it.systemProperty("dboard.engine", providers.gradleProperty("engine").orNull.orEmpty())
        it.systemProperty("dboard.limit", providers.gradleProperty("limit").orNull.orEmpty())
        it.systemProperty("dboard.probe", providers.gradleProperty("probe").orNull.orEmpty())
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation("org.futo.ml:swipe-library:0.5.2")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.28.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

fun InputStream.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(65536)
    while (true) {
        val size = read(buffer)
        if (size < 0) break
        digest.update(buffer, 0, size)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun File.sha256() = inputStream().use { it.sha256() }

fun checkAssets(archive: ZipFile, inventory: File, gpl: File, apache: File) {
    val expected = inventory.readLines().associate { line ->
        line.substringAfter("  ") to line.substringBefore("  ")
    }
    check(expected["licenses/GPL-3.0.txt"] == gpl.sha256()) { "App GPL must match LICENSE" }
    check(expected["licenses/Apache-2.0.txt"] == apache.sha256()) { "App Apache licence mismatch" }
    val entries = archive.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("assets/") }
    val seen = mutableSetOf<String>()
    for (entry in entries) {
        val name = entry.name.removePrefix("assets/")
        check(seen.add(name) && expected[name] == archive.getInputStream(entry).use { it.sha256() }) {
            "Unreviewed, changed or duplicate asset: $name. Review provenance and licence."
        }
    }
    check(seen == expected.keys) { "Missing APK assets: ${expected.keys - seen}" }
}

fun checkManifest(file: File, release: Boolean, expectedPermissions: List<String>) {
    val xml = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(file)
    fun Element.android(name: String) = getAttributeNS("http://schemas.android.com/apk/res/android", name)
    fun elements(tag: String): List<Element> {
        val nodes = xml.getElementsByTagName(tag)
        return List(nodes.length) { nodes.item(it) as Element }
    }
    val permissions = elements("*").filter { it.tagName.startsWith("uses-permission") }
    check(permissions.map { it.android("name") }.sorted() == expectedPermissions)
    val app = elements("application").single()
    check(app.android("allowBackup") == "false" && app.android("fullBackupContent") == "false")
    check(app.android("dataExtractionRules") == "@xml/no_backup" && app.android("usesCleartextTraffic") == "false")
    if (release) {
        check(app.android("debuggable") != "true")
        check(app.android("networkSecurityConfig").isEmpty()) { "Release must use system certificate trust" }
    }
    val services = elements("service")
    val online = "android.permission.INTERNET" in expectedPermissions
    check(services.size == if (online) 2 else 1)
    val ime = services.single { it.android("name") == "org.dboard.Board" }
    check(ime.android("exported") == "true")
    check(ime.android("permission") == "android.permission.BIND_INPUT_METHOD")
    if (online) {
        val downloads = services.single { it.android("name") == "org.dboard.models.DownloadService" }
        check(downloads.android("exported") == "false" && downloads.android("foregroundServiceType") == "dataSync")
        check(downloads.getElementsByTagName("intent-filter").length == 0)
    }
    check(listOf("provider", "receiver", "activity-alias").all { elements(it).isEmpty() })
    check(elements("activity").associate { it.android("name") to it.android("exported") } == mapOf(
        "org.dboard.Settings" to "true", "org.dboard.voice.MicrophonePermission" to "false"
    ))
}

// Both supported ABIs use little-endian ELF64. ZIP entry alignment alone
// does not guarantee that the loader can map the library on a 16 KiB phone.
fun checkLoadAlignment(data: ByteArray, path: String) {
    val elf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    check(elf.getInt(0) == 0x464c457f && elf.get(4).toInt() == 2 && elf.get(5).toInt() == 1)
    val table = elf.getLong(32).toInt()
    val size = elf.getShort(54).toInt()
    val count = elf.getShort(56).toInt()
    val loads = (0 until count).map { table + size * it }.filter { elf.getInt(it) == 1 }
    check(loads.isNotEmpty() && loads.all { elf.getLong(it + 48) >= 16384 }) { "Unaligned library $path" }
}

androidComponents.onVariants { variant ->
    val name = variant.name.replaceFirstChar { it.uppercase() }
    val expectedPermissions = if (variant.buildType == "offline") {
        listOf("android.permission.RECORD_AUDIO")
    } else downloadPermissions
    val merged = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
    val runtime = configurations.named("${variant.name}RuntimeClasspath")
    val checksums = file("gradle/runtime.sha256")
    val privacyCheck = tasks.register("check${name}Privacy") {
        inputs.property("permissions", expectedPermissions)
        inputs.file(merged)
        inputs.file(checksums)
        inputs.files(runtime)
        doLast {
            checkManifest(merged.get().asFile, name != "Debug", expectedPermissions)
            val expected = checksums.readLines().map { it.trim() }.sorted()
            val found = runtime.get().files.map { "${it.sha256()}  ${it.name}" }.sorted()
            check(expected == found) { "Review changed runtime dependencies and licences. Found $found" }
        }
    }
    tasks.matching { it.name == "package$name" || it.name == "check" }.configureEach {
        dependsOn(privacyCheck)
    }
    val apks = variant.artifacts.get(SingleArtifact.APK)
    val assetInventory = file("gradle/assets.sha256")
    val gpl = file("LICENSE")
    val apache = file("LICENSE-Apache-2.0")
    val sdk = androidComponents.sdkComponents.sdkDirectory
    val audit = tasks.register("audit${name}Apk") {
        inputs.property("permissions", expectedPermissions)
        inputs.dir(apks)
        inputs.files(assetInventory, gpl, apache)
        doLast {
            val tools = sdk.get().asFile.resolve("build-tools/35.0.0")
            val packages = apks.get().asFile.walk().filter { it.extension == "apk" }.toList()
            check(packages.isNotEmpty())
            for (apk in packages) {
                fun runTool(tool: String, vararg args: String): String {
                    val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
                    val process = ProcessBuilder(tools.resolve(tool + suffix).path, *args, apk.path)
                        .redirectErrorStream(true).start()
                    val output = process.inputStream.bufferedReader().readText()
                    check(process.waitFor() == 0) { "$tool failed for $apk $output" }
                    return output
                }
                runTool("zipalign", "-c", "-P", "16", "4")
                val output = runTool("aapt", "dump", "permissions")
                val permissions = output.lines().filter { it.startsWith("uses-permission") }
                check(permissions.sorted() == expectedPermissions.map { "uses-permission: name='$it'" }) {
                    "Unexpected permissions $permissions"
                }
                ZipFile(apk).use { archive ->
                    val entries = archive.entries().asSequence().map { it.name }.toSet()
                    if (name == "Offline") {
                        // The offline APK should omit the downloader even if
                        // someone accidentally moves it into shared sources.
                        for (path in entries.filter { it.endsWith(".dex") }) {
                            val code = archive.getInputStream(archive.getEntry(path)).use {
                                it.readBytes().toString(Charsets.ISO_8859_1)
                            }
                            check("Lorg/dboard/models/HuggingFace;" !in code &&
                                "Lorg/dboard/models/DownloadService;" !in code) { "Downloader in offline APK" }
                        }
                    }
                    check(entries.none { it.endsWith(".pte") || it.endsWith(".onnx") || it.endsWith(".bin") })
                    val expected = setOf("libdboard_audio.so", "libdboard_language.so", "libswipe_jni.so",
                        "libc++_shared.so", "libonnxruntime.so", "libonnxruntime4j_jni.so")
                    val allowed = listOf("arm64-v8a", "x86_64").flatMap { abi ->
                        expected.map { "lib/$abi/$it" }
                    }.toSet()
                    check(entries.filter { it.endsWith(".so") }.toSet() == allowed) { "Unexpected native files" }
                    for (path in allowed) {
                        archive.getInputStream(archive.getEntry(path)).use { checkLoadAlignment(it.readBytes(), path) }
                    }
                    checkAssets(archive, assetInventory, gpl, apache)
                }
            }
        }
    }
    tasks.matching { it.name == "assemble$name" || it.name == "check" }.configureEach {
        dependsOn(audit)
    }
}
