package pl.karteczki

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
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
    fun import(uri: Uri): String {
        if (uri.scheme != "content") throw IOException("Niedozwolony adres") // file:// mógłby wskazać nasze prywatne pliki
        return import(ImageDecoder.createSource(context.contentResolver, uri))
    }

    fun import(file: File) = import(ImageDecoder.createSource(file))

    private fun import(from: ImageDecoder.Source): String {
        val source = decode(from, 2048)
        val flat = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply { drawColor(Color.WHITE) }.drawBitmap(source, 0f, 0f, null)
        return newLocal().also { path -> file(path).outputStream().use { flat.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
    }

    private fun decode(source: ImageDecoder.Source, max: Int): Bitmap = ImageDecoder.decodeBitmap(source) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val side = maxOf(info.size.width, info.size.height)
        if (side > max) d.setTargetSize((info.size.width * max / side).coerceAtLeast(1), (info.size.height * max / side).coerceAtLeast(1))
    }

    /** null = nie ma w telefonie i nie da się teraz pobrać. */
    fun load(path: String, max: Int, download: () -> ByteArray?): Bitmap? = memory["$max $path"] ?: try {
        val file = file(path)
        if (!file.exists() && !isLocal(path)) download()?.let { store(path, it) }
        if (file.exists()) decode(ImageDecoder.createSource(file), max).also { memory.put("$max $path", it) } else null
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
