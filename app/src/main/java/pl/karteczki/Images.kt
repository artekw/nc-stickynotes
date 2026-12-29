package pl.karteczki

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

val IMAGE = Regex("""!\[[^]\n]*]\(([^)\s]+)\)""")
private val TAIL = Regex("""(?:^|\n+)(?:!\[[^]\n]*]\([^)\s]+\)[ \t]*(?:\n+|$))+$""")
private val LOCAL = Regex("""local:[\w-]+\.jpg""")

/** Zdjęcia z notatki. Obce adresy (https://…) pomijamy: samo otwarcie notatki nie może odpytywać cudzych serwerów. */
fun images(content: String): List<String> =
    IMAGE.findAll(content).map { it.groupValues[1] }.filter { "://" !in it && !it.startsWith("data:") }.distinct().toList()

fun isLocal(path: String) = LOCAL.matches(path)

/** Dzieli treść na tekst i końcowy blok zdjęć; ich złączenie daje znak w znak oryginał. */
fun splitImages(content: String): Pair<String, String> {
    val tail = TAIL.find(content) ?: return content to ""
    return content.substring(0, tail.range.first) to tail.value
}

fun addImage(tail: String, path: String) = if (tail.isBlank()) "\n\n![]($path)" else "${tail.trimEnd()}\n![]($path)"

fun removeImage(content: String, path: String) = content.replace(Regex("""\n?!\[[^]\n]*]\(${Regex.escape(path)}\)"""), "")

/** Pliki zdjęć: "local:…" czekają w pamięci aplikacji na wysłanie, reszta to kopie z serwera w cache. */
class Images(private val context: Context) {
    private val dir = File(context.filesDir, "images").apply { mkdirs() }
    private val cache = File(context.cacheDir, "images").apply { mkdirs() }
    private val memory = object : LruCache<String, Bitmap>(32 shl 20) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun file(path: String): File =
        if (isLocal(path)) File(dir, path.removePrefix("local:"))
        else File(cache, MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).joinToString("") { "%02x".format(it) })

    fun newLocal() = "local:${UUID.randomUUID()}.jpg"

    /** Zmniejsza i zapisuje jako JPEG; przy okazji znika EXIF, czyli też położenie GPS. */
    fun import(uri: Uri) = save(context.imageSource(uri))

    fun import(file: File) = save(imageSource(file))

    private fun save(from: ImageSource): String = newLocal().also { saveJpeg(decodeImage(from, 2048), file(it)) }

    /** null = nie ma w telefonie i nie da się teraz pobrać. */
    fun load(path: String, max: Int, download: () -> ByteArray?): Bitmap? = memory["$max $path"] ?: try {
        val file = file(path)
        if (!file.exists() && !isLocal(path)) download()?.let { store(path, it) }
        if (file.exists()) decodeImage(imageSource(file), max).also { memory.put("$max $path", it) } else null
    } catch (_: IOException) {
        null
    }

    fun store(path: String, bytes: ByteArray) {
        val temp = File.createTempFile("img", null, context.cacheDir)
        temp.writeBytes(bytes)
        temp.renameTo(file(path))
    }

    /** Usuwa pliki, do których nie odwołuje się już żadna notatka; doba zapasu na „Cofnij” i otwarty edytor. */
    fun clean(used: Set<String>) {
        val old = System.currentTimeMillis() - 86_400_000
        dir.listFiles().orEmpty().filter { "local:${it.name}" !in used && it.lastModified() < old }.forEach(File::delete)
    }

    fun clearCache() {
        cache.listFiles().orEmpty().forEach(File::delete)
        memory.evictAll()
    }
}

/** Pomija pliki, których nie da się odczytać jako obraz. */
fun importAll(repo: Repo, uris: List<Uri>): List<String> = uris.take(20).mapNotNull {
    try {
        repo.images.import(it)
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}
