// Optional workstation packaging only. Never part of the Android application.
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

tasks.register("prepareModel") {
    group = "distribution"
    description = "Prepare a verified, separately licensed model. Supply -Pmodel=SWIPE etc."
    val choice = providers.gradleProperty("model")
    val from = providers.gradleProperty("from")
    val catalog = file("src/main/assets/catalog.tsv")
    val outputDir = layout.buildDirectory.dir("models")
    doLast {
        val pack = choice.orNull?.uppercase() ?: error("Choose -Pmodel=SWIPE, PARAKEET, ULTRA, TINY, BASE or SMALL")
        val entries = catalog.readLines().map { it.split('\t') }.filter { it.first() == pack }
        check(entries.isNotEmpty()) { "Unsupported model" }
        val upstream = when (pack) {
            "SWIPE" -> "futo-org/futo-swipe/resolve/0a9a44bbe4d5b8aa8d1ff579ffc40d4861ae2467"
            "PARAKEET" -> "istupakov/parakeet-tdt-0.6b-v3-onnx/resolve/676e7dfc730a954fba4463b3c03611ab513fa273"
            "ULTRA" -> "Olicorne/parakeet-tdt-0.6b-v3-ultra-onnx/resolve/1024c48eabd5238be40858ec784ddd2c67ab0a5a"
            else -> "ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1"
        }
        val output = outputDir.get().asFile.apply { mkdirs() }
        val binary = entries.size == 1
        val target = output.resolve(if (binary) entries.single()[1] else "$pack.zip")
        val tmp = output.resolve("$pack.partial")
        try {
            tmp.outputStream().buffered().use { stream ->
                val zip = if (binary) null else ZipOutputStream(stream).apply { setLevel(1) }
                val buffer = ByteArray(128 * 1024)
                for ((_, name, bytes, sha) in entries) {
                    val path = if (pack == "ULTRA" && name.endsWith("int8.onnx")) "int8/$name" else name
                    val digest = MessageDigest.getInstance("SHA-256")
                    var count = 0L
                    zip?.putNextEntry(ZipEntry(name).apply { time = 0 })
                    val input = from.orNull?.let { file(it).resolve(name).inputStream() }
                        ?: URI("https://huggingface.co/$upstream/$path").toURL().openConnection().apply {
                            connectTimeout = 30000
                            readTimeout = 120000
                        }.getInputStream()
                    input.use {
                        while (true) {
                            val n = it.read(buffer)
                            if (n < 0) break
                            count += n
                            check(count <= bytes.toLong())
                            digest.update(buffer, 0, n)
                            (zip ?: stream).write(buffer, 0, n)
                        }
                    }
                    zip?.closeEntry()
                    check(count == bytes.toLong() && digest.digest().joinToString("") { "%02x".format(it) } == sha) {
                        "Integrity check failed for $name"
                    }
                    println("Verified $name")
                }
                zip?.close()
            }
            check(tmp.renameTo(target))
            println("Ready to import: $target")
        } finally {
            tmp.delete()
        }
    }
}
