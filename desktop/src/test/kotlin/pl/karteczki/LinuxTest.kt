package pl.karteczki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.LocalDateTime
import java.util.Locale

private fun temp() = Files.createTempDirectory("karteczki").toFile().let { Context(File(it, "data"), File(it, "cache")) }

@RunWith(Parameterized::class)
class LinuxSyncTest(real: Boolean) : SyncScenarios(real) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "nextcloud={0}")
        fun servers() = listOf(arrayOf(false), arrayOf(true))

        init { Locale.setDefault(Locale.forLanguageTag("pl")) }
    }

    override fun context() = temp()
}

class LinuxTest {
    @Test fun `ustawienia przetrwaja ponowne uruchomienie i sa tylko dla wlasciciela`() {
        val c = temp()
        c.prefs("account").edit { putString("password", "tajne").putLong("since", 5) }
        val again = Context(c.filesDir, c.cacheDir).prefs("account")
        assertEquals("tajne" to 5L, again.getString("password", null) to again.getLong("since", 0))
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(File(c.filesDir, "account.json").toPath())))
    }

    @Test fun `kazdy tekst istnieje w obu jezykach`() {
        for (l in listOf("pl", "en")) {
            Locale.setDefault(Locale.forLanguageTag(l))
            val c = temp()
            for ((i, n) in R.names.withIndex()) if (n.startsWith("string/")) assertTrue(n, c.getString(i).isNotEmpty())
        }
    }

    /** Serwer zapowiada keep-alive, a zamyka połączenie, gdy idzie już następne zapytanie; POST nie może wtedy ani zginąć, ani pójść dwa razy. */
    @Test fun `nowa notatka po zerwanym polaczeniu`() {
        setUpNetwork()
        val posts = java.util.concurrent.atomic.AtomicInteger()
        java.net.ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress()).use { server ->
            kotlin.concurrent.thread(isDaemon = true) {
                while (!server.isClosed) try {
                    server.accept().use {
                        val post = it.getInputStream().run { ByteArray(9999).let { b -> String(b, 0, read(b).coerceAtLeast(0)) } }.startsWith("POST")
                        if (post) posts.incrementAndGet()
                        val body = if (post) """{"id":1,"etag":"a","title":"t","content":"c","category":"","modified":1,"favorite":false}""" else "[]"
                        it.getOutputStream().write("HTTP/1.1 200 OK\r\nConnection: keep-alive\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                        Thread.sleep(200)
                    }
                } catch (_: java.io.IOException) { }
            }
            val api = Api(Account("http://127.0.0.1:${server.localPort}", "u", "p"))
            api.list(0)
            assertEquals(1L, api.create(noteFromJson(org.json.JSONObject("""{"id":1,"etag":"","title":"t","content":"c","category":"","modified":1,"favorite":false}"""))).remoteId)
        }
        assertEquals(1, posts.get())
    }

    @Test fun `blad polaczenia podaje przyczyne`() {
        Locale.setDefault(Locale.forLanguageTag("pl"))
        fun text(e: Exception) = errorText(temp(), e).substringAfter("Brak połączenia z Nextcloud: ")
        val tls = javax.net.ssl.SSLHandshakeException("PKIX").apply { initCause(java.security.cert.CertificateException()) }
        assertEquals("system nie ufa certyfikatowi serwera", text(tls))
        assertEquals("nie znaleziono adresu serwera", text(java.net.UnknownHostException("x")))
        assertEquals("serwer nie przysłał odpowiedzi na czas", text(java.net.SocketTimeoutException("Read timed out")))
        assertEquals("nie można połączyć się z adresem serwera", text(java.net.SocketTimeoutException("Connect timed out")))
        assertEquals("Connection refused", text(java.net.ConnectException("Connection refused")))
    }

    @Test fun `daty w obu jezykach`() {
        val at = LocalDateTime.parse("2031-01-12T09:05")
        fun both(l: String) = Locale.setDefault(Locale.forLanguageTag(l)).let { formatTime(temp(), at) + " | " + formatDay(temp(), at.toLocalDate()) + formatDay(temp(), java.time.LocalDate.now()).take(0) }
        assertEquals("niedz., 12 sty 2031, 09:05 | 12 stycznia 2031", both("pl-PL"))
        assertEquals("Sun, Jan 12, 2031, 9:05\u202fAM | Jan 12, 2031", both("en-US"))
    }

    @Test fun `html z Joplina`() = assertEquals("Ala ma\n\nkota & psa", htmlToText("<p>Ala <b>ma</b></p><p>kota &amp; psa</p>").trim())

    @Test fun `zdjecie jest zmniejszane i obracane wedlug EXIF`() {
        val c = temp()
        val jpg = File(c.cacheDir, "a.jpg")
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(3000, 1000).apply { canvas.clear(-1) }
        val bytes = s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 90)!!.bytes
        // APP1 z orientacją 6 (obrót o 90°) zaraz za znacznikiem początku pliku
        val exif = "457869660000" + "4d4d002a00000008" + "0001" + "0112000300000001" + "00060000" + "00000000"
        val body = exif.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        jpg.writeBytes(bytes.take(2).toByteArray() + byteArrayOf(-1, 0xE1.toByte(), 0, (body.size + 2).toByte()) + body + bytes.drop(2))
        val images = Images(c)
        val b = decodeImage(images.file(images.import(jpg)), 4000)
        assertEquals(682 to 2048, b.width to b.height)
    }

    @Test fun `przypomnienie jest wymagalne raz`() {
        val c = temp()
        val notes = listOf(Note(title = "Leki", reminder = "2026-11-10T18:00 daily"))
        fun due(t: String) = dueReminders(c, notes, LocalDateTime.parse("2026-11-10T$t")).size
        assertEquals(listOf(0, 1, 0), listOf("17:00", "18:00", "18:01").map(::due))
    }
}
