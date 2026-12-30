package pl.karteczki

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.util.Base64

/**
 * Te same scenariusze dla Androida (SyncTest) i Linuksa (LinuxTest), na atrapie API i — gdy ustawisz NC_URL, NC_USER, NC_PASSWORD — na prawdziwym Nextcloud
 * (UWAGA: usuwa z niego wszystkie notatki).
 */
abstract class SyncScenarios(private val real: Boolean) {
    protected abstract fun context(): Context
    protected open fun idle() {}

    private val fake = FakeNotes()
    private lateinit var account: Account
    private lateinit var repo: Repo

    @Before fun setUp() {
        if (real) assumeTrue(System.getenv("NC_URL") != null)
        account = if (real) Account(System.getenv("NC_URL")!!, System.getenv("NC_USER")!!, System.getenv("NC_PASSWORD")!!)
        else Account(fake.url, "u", "p")
        for (o in remote()) call("DELETE", "/${o.getLong("id")}")
        repo = Repo(context())
        repo.setAccount(account)
    }

    @After fun tearDown() {
        if (::repo.isInitialized) repo.close() // pominięty test nie doszedł do bazy
        fake.http.stop(0)
    }

    // "Inny klient" rozmawiający z serwerem z pominięciem Repo
    private fun call(method: String, path: String, body: JSONObject? = null): String {
        val c = URL("${account.server}/index.php/apps/notes/api/v1/notes$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        c.setRequestProperty("Authorization", "Basic " + Base64.getEncoder().encodeToString("${account.user}:${account.password}".toByteArray()))
        c.setRequestProperty("Content-Type", "application/json")
        if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        return c.inputStream.use { it.readBytes().decodeToString() }
    }

    private fun remote() = JSONArray(call("GET", "")).let { a -> List(a.length()) { a.getJSONObject(it) } }
    private fun remoteCreate(content: String) =
        JSONObject(call("POST", "", JSONObject().put("title", content).put("content", content))).getLong("id")
    private fun remoteEdit(id: Long, content: String) = call("PUT", "/$id", JSONObject().put("content", content))

    private fun sync() = runBlocking { assertTrue(repo.error.value, repo.sync()) }
    private fun local() = runBlocking { repo.open("-"); repo.notes.first { it != null }!! }
    private fun save(n: Note) = n.also { repo.save(it) }

    @Test fun `nowa, edytowana i usunieta notatka trafia na serwer`() {
        val n = save(Note(title = "Zakupy: ąę/x?", content = "- [ ] mleko", color = "red", label = "Dom", favorite = true))
        sync()
        val r = remote().single()
        assertEquals("- [ ] mleko\n\n<!-- title:Zakupy: ąę/x? -->\n<!-- color:red -->", r.getString("content"))
        assertEquals("Zakupy: ąę/x?", local().single().title)
        assertEquals("Dom", r.getString("category"))
        assertEquals(true, r.getBoolean("favorite"))
        assertEquals(0, local().single().dirty)

        save(local().single().copy(content = "- [x] mleko", archived = true))
        sync()
        assertEquals("Archiwum/Dom", remote().single().getString("category"))
        assertEquals(true, local().single().archived)

        repo.delete(n.id)
        sync()
        assertEquals(0, remote().size)
        save(n) // "Cofnij" po synchronizacji
        sync()
        assertEquals(1, remote().size)
    }

    @Test fun `zmiany z serwera sa pobierane, takze usuniecia`() {
        val id = remoteCreate("jeden")
        sync()
        assertEquals("jeden", local().single().content)
        remoteEdit(id, "dwa")
        sync()
        assertEquals("dwa", local().single().content)
        sync() // pruneBefore: brak zmian nie może nic usunąć
        assertEquals("dwa", local().single().content)
        call("DELETE", "/$id")
        sync()
        assertEquals(0, local().size)
    }

    @Test fun `konflikt zachowuje obie wersje`() {
        val id = remoteCreate("baza")
        sync()
        save(local().single().copy(content = "telefon"))
        remoteEdit(id, "komputer")
        sync()
        assertEquals(setOf("telefon", "komputer"), local().map { it.content }.toSet())
        assertEquals(setOf("telefon", "komputer"), remote().map { it.getString("content") }.toSet())
        assertTrue(local().all { it.dirty == 0 })
    }

    @Test fun `edycja wygrywa z usunieciem na serwerze`() {
        val id = remoteCreate("baza")
        sync()
        save(local().single().copy(content = "ważne"))
        call("DELETE", "/$id")
        sync()
        assertEquals("ważne", remote().single().getString("content"))
        assertEquals(1, local().size)
    }

    @Test fun `otwarta notatka nie jest podmieniana, a po zamknieciu dostaje zmiane`() {
        val id = remoteCreate("baza")
        sync()
        val local = local().single()
        runBlocking { repo.open(local.id) }
        remoteEdit(id, "z serwera")
        sync()
        assertEquals("baza", repo.notes.value!!.single().content)
        repo.close(local.id)
        sync()
        assertEquals("z serwera", local().single().content)
    }

    @Test fun `utracona odpowiedz serwera nie dubluje notatki`() {
        val n = save(Note(content = "raz"))
        local()
        Api(account).create(n) // dotarło, ale Repo nic o tym nie wie
        sync()
        assertEquals(1, remote().size)
        assertEquals(1, local().size)
    }

    @Test fun `duzo notatek i dwie o tym samym tytule`() {
        repeat(30) { save(Note(content = "n$it")) }
        save(Note(content = "ta sama\n1"))
        save(Note(content = "ta sama\n2"))
        sync()
        assertEquals(32, remote().size)
        assertTrue(local().all { it.title.isEmpty() && it.dirty == 0 })
    }

    @Test fun `wpisany tytul zostaje, takze taki sam jak pierwsza linia`() {
        val text = "# Buck Converter 3.65V\n\nSchemat"
        val id = JSONObject(call("POST", "", JSONObject().put("title", "Buck Converter 3.65V").put("content", text))).getLong("id")
        sync()
        assertEquals("", local().single().title)
        for (t in listOf("Buck Converter 3.65V", "# Buck Converter 3.65V", "**Buck Converter 3.65V**", "Buck Converter 3.65V (2)", "Co: a/b?", "Zażółć ".repeat(20).trim(), "Schemat")) {
            save(local().single().copy(title = t))
            sync()
            repeat(2) { // drugi raz: zmiana na serwerze pobrana z powrotem
                assertEquals(t, local().single().title)
                assertEquals(text, local().single().content)
                call("PUT", "/$id", JSONObject().put("favorite", it == 0))
                sync()
            }
        }
        repo.logout() // drugi telefon albo ponowna instalacja
        runBlocking { repo.account.first { it == null } }
        repo.setAccount(account)
        sync()
        assertEquals("Schemat" to text, local().single().let { it.title to it.content })
        save(local().single().copy(title = "")) // skasowany tytuł wraca do pierwszej linii
        sync()
        assertEquals("" to text, local().single().let { it.title to it.content })
        assertEquals(text, remote().single().getString("content"))
    }

    private fun addPicture(n: Note, bytes: ByteArray): Note {
        val path = repo.images.newLocal()
        repo.images.file(path).writeBytes(bytes)
        return save(n.copy(content = n.content + addImage("", path)))
    }

    @Test fun `zdjecie trafia na serwer i na drugi telefon`() {
        val bytes = ByteArray(300_000) { (it * 31).toByte() }
        val n = addPicture(Note(title = "Foto", content = "opis", label = "Dom"), bytes)
        sync()
        val path = images(remote().single().getString("content")).single()
        assertTrue(path, !isLocal(path))
        assertEquals(path, images(local().single().content).single())
        assertEquals(0, local().single().dirty)

        save(n) // otwarty edytor zapisuje jeszcze starą, lokalną nazwę: bez drugiego wysłania
        save(n.copy(label = "Praca"))
        sync()
        assertEquals(path, images(remote().single().getString("content")).single())
        val downloaded = Api(account).download(remote().single().getLong("id"), path)
        assertTrue(bytes.contentEquals(downloaded))
    }

    @Test fun `eksport z prawdziwego Joplina trafia na serwer`() {
        fun load() = runBlocking {
            repo.importJoplin(File.createTempFile("res", ""), {}) { SyncScenarios::class.java.getResourceAsStream("/joplin.jex")!! }
        }
        assertEquals("Zaimportowane notatki: 3\nZdjęcia: 1\nZałączniki inne niż zdjęcia, których Karteczki nie obsługują: 1. W tekście zostały ich nazwy.", load().text(repo.context))
        sync()
        val cake = remote().single { it.getString("title") == "Szarlotka" }
        val path = images(cake.getString("content")).single()
        assertTrue(path, !isLocal(path) && Api(account).download(cake.getLong("id"), path).isNotEmpty())
        assertEquals("dok.txt (załącznik został w Joplinie)![foto.png]($path)Mąka: 1 kg\n\n- [x] jabłka\n- [ ] cynamon\n\n#ciasta", cake.getString("content"))
        assertEquals("Dom/Kuchnia", cake.getString("category"))
        assertEquals(setOf("Szarlotka", "Kup mleko", "Oddaj książkę"), remote().map { it.getString("title") }.toSet())
        assertTrue(local().all { it.dirty == 0 } && local().any { it.content == "- [ ] Kup mleko" && it.reminder.startsWith("2031-01-0") })
        assertTrue(load().text(repo.context).startsWith("Zaimportowane notatki: 0\nPominięte, bo już były zaimportowane: 3"))
        sync()
        assertEquals(3, remote().size)
    }

    @Test fun `zmiany wielu notatek naraz i ich cofniecie`() {
        for (t in listOf("a", "b", "c")) save(Note(title = t, content = "tekst $t", label = "Dom"))
        sync()
        val before = local()
        repo.organize(before.map { it.copy(label = "Praca", archived = true, content = "stara treść z ekranu") })
        sync()
        assertEquals(setOf("Archiwum/Praca"), remote().map { it.getString("category") }.toSet())
        assertEquals(setOf("tekst a", "tekst b", "tekst c"), remote().map { it.getString("content") }.toSet())
        repo.delete(before.map { it.id })
        sync()
        assertEquals(0, remote().size)
        repo.organize(before) // "Cofnij" po synchronizacji
        sync()
        assertEquals(setOf("Dom" to "tekst a", "Dom" to "tekst b", "Dom" to "tekst c"), remote().map { it.getString("category") to it.getString("content") }.toSet())
    }

    @Test fun `druga etykieta nie przenosi pliku i wraca z serwera`() {
        val id = remoteCreate("tekst")
        call("PUT", "/$id", JSONObject().put("category", "Dom"))
        sync()
        val before = local()
        repo.organize(before.map { it.withLabels(it.labels + "Ważne") })
        sync()
        assertEquals("Dom" to "tekst\n\n<!-- labels:Ważne -->", remote().single().let { it.getString("category") to it.getString("content") })
        remoteEdit(id, "nowy\n\n<!-- labels:Ważne|Praca -->")
        sync()
        assertEquals(listOf("Dom", "Ważne", "Praca"), local().single().labels)
        save(local().single().let { it.withLabels(it.labels - "Dom") })
        sync()
        assertEquals("Ważne" to "nowy\n\n<!-- labels:Praca -->", remote().single().let { it.getString("category") to it.getString("content") })
        assertEquals(id, remote().single().getLong("id"))
        repo.organize(before) // "Cofnij"
        sync()
        assertEquals("Dom" to "nowy", remote().single().let { it.getString("category") to it.getString("content") })
        assertEquals(0, local().single().dirty)
    }

    @Test fun `cofniete usuniecie i konflikt zachowuja zdjecia`() {
        val bytes = ByteArray(1000) { it.toByte() }
        addPicture(Note(title = "Foto"), bytes)
        sync()
        val synced = local().single()
        repo.delete(synced.id)
        sync()
        save(synced)
        sync()
        val r = remote().single()
        assertTrue(bytes.contentEquals(Api(account).download(r.getLong("id"), images(r.getString("content")).single())))
        assertEquals(0, local().single().dirty)

        save(local().single().copy(title = "moja"))
        remoteEdit(r.getLong("id"), "cudza")
        sync()
        val copy = remote().single { it.getString("content") != "cudza" }
        assertTrue(bytes.contentEquals(Api(account).download(copy.getLong("id"), images(copy.getString("content")).single())))
    }

    @Test fun `blad wysylania zdjecia nie zatrzymuje tekstu`() {
        assumeTrue(!real)
        fake.noUploads = true
        addPicture(Note(title = "Foto", content = "tekst"), ByteArray(10))
        runBlocking { assertEquals(false, repo.sync()) }
        assertTrue(repo.error.value!!, "zdjęcia" in repo.error.value!!)
        assertTrue(remote().single().getString("content").startsWith("tekst"))
        fake.noUploads = false
        sync()
        assertTrue(!isLocal(images(remote().single().getString("content")).single()))
    }

    @Test fun `zablokowana notatka czeka i nie zatrzymuje pozostalych`() {
        assumeTrue(!real)
        val id = remoteCreate("a")
        remoteCreate("b")
        sync()
        fake.locked = id
        for (n in local()) save(n.copy(content = n.content + " nowe"))
        runBlocking { assertEquals(false, repo.sync()) }
        assertTrue(repo.error.value!!, "„a nowe”" in repo.error.value!! || "“a nowe”" in repo.error.value!!)
        assertEquals(setOf("a", "b nowe"), remote().map { it.getString("content") }.toSet())
        assertEquals(setOf("a nowe", "b nowe"), local().map { it.content }.toSet())
        fake.unlockable = false
        runBlocking { repo.unlock() }
        assertTrue(repo.error.value!!, "412" in repo.error.value!!)
        assertEquals("a nowe", local().single { it.dirty > 0 }.content)
        fake.unlockable = true
        runBlocking { repo.unlock() }
        assertNull(repo.locked.value)
        assertEquals(setOf("a nowe", "b nowe"), remote().map { it.getString("content") }.toSet())
        assertNull(repo.error.value)
    }

    @Test fun `polskie litery zapisane jako dwa znaki nie blokuja pliku`() {
        fun nfd(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        val n = save(Note(title = nfd("Zażółć"), content = "raz", label = nfd("Krótkofalarstwo")))
        sync()
        // Zmiana zrobiona w trakcie pierwszego wysyłania nadal ma stare nazwy.
        save(n.copy(content = "dwa"))
        sync()
        save(n.copy(content = "dwa", favorite = true))
        sync()
        assertEquals(listOf("Zażółć", "Krótkofalarstwo", "dwa"), remote().single().let { r -> listOf("title", "category", "content").map(r::getString) })
        save(Note(content = nfd("Święta") + "\nlista"))
        sync()
        assertEquals("", local().single { "lista" in it.content }.title) // nadal wzięty z pierwszej linii
        save(local().single { "lista" in it.content }.copy(favorite = true))
        sync()
        assertEquals(2, remote().size)
    }

    @Test fun `awaria API niczego nie kasuje`() {
        assumeTrue(!real)
        remoteCreate("a")
        sync()
        save(local().single().copy(content = "b"))
        for (code in listOf(404, 500, 401, 302, 200)) {
            fake.broken = code
            runBlocking { assertEquals(false, repo.sync()) }
            assertEquals("b", local().single().content)
        }
        fake.broken = null
        sync()
        assertEquals("b", remote().single().getString("content"))
        assertNull(repo.error.value)
    }

    @Test fun `wylogowanie zostawia tylko niewyslane`() {
        remoteCreate("wysłana")
        sync()
        save(Note(content = "lokalna"))
        if (real) return // nie unieważniaj hasła testowego
        repo.logout()
        runBlocking { repo.account.first { it == null } }
        assertEquals("lokalna", local().single().content)
    }

    @Test fun `ponad jedna porcja notatek`() {
        repeat(120) { remoteCreate("n$it") }
        sync()
        assertEquals(120, local().size)
        sync()
        assertEquals(120, local().size)
    }

    @Test fun `login flow v2`() {
        assumeTrue(!real)
        var opened = ""
        repo.setAccount(Account("http://zly", "", ""))
        repo.login(fake.url) { opened = it }
        runBlocking { while (repo.account.value?.user != "ala") { idle(); kotlinx.coroutines.delay(50) } }
        assertEquals("${fake.url}/flow", opened)
        assertEquals("tajne", repo.account.value!!.password)
    }
}

/** Minimalna atrapa API Notes 1.2. */
class FakeNotes {
    val http: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url get() = "http://127.0.0.1:${http.address.port}"
    @Volatile var broken: Int? = null
    @Volatile var noUploads = false
    @Volatile var locked: Long? = null
    @Volatile var unlockable = true
    private val files = HashMap<String, ByteArray>()
    private val notes = sortedMapOf<Long, JSONObject>()
    private val touched = HashMap<Long, Long>()
    private var next = 0L
    private var polls = 0

    init {
        http.createContext("/") { x ->
            val raw = x.requestBody.readBytes()
            val body = raw.decodeToString()
            var file: ByteArray? = null
            val id = x.requestURI.path.substringAfterLast("/").toLongOrNull()
            val (code, text) = broken?.let { it to "<html>" } ?: when {
                x.requestURI.path == "/index.php/login/v2" ->
                    200 to """{"poll":{"token":"t","endpoint":"$url/poll"},"login":"$url/flow"}"""
                x.requestURI.path == "/poll" ->
                    if (polls++ == 0) 404 to "[]" else 200 to """{"server":"$url","loginName":"ala","appPassword":"tajne"}"""
                "/files_lock/" in x.requestURI.path -> if (unlockable && id == locked) { locked = null; 200 to "{}" } else 412 to "{}"
                "/attachment/" in x.requestURI.path && x.requestMethod == "POST" -> if (noUploads || id !in notes) 404 to "{}" else {
                    val latin = String(raw, Charsets.ISO_8859_1)
                    val name = ".attachments.$id/" + latin.substringAfter("filename=\"").substringBefore("\"")
                    files[name] = latin.substringAfter("\r\n\r\n").substringBeforeLast("\r\n--").substringBeforeLast("\r\n--").toByteArray(Charsets.ISO_8859_1)
                    200 to JSONObject().put("filename", name).toString()
                }
                "/attachment/" in x.requestURI.path -> { file = files[x.requestURI.query.substringAfter("path=")]; (if (file == null) 404 else 200) to "" }
                x.requestMethod == "GET" -> {
                    val q = x.requestURI.query.orEmpty().split("&").associate { it.substringBefore("=") to it.substringAfter("=") }
                    val since = q["pruneBefore"]?.toLong() ?: 0
                    x.responseHeaders.add("Last-Modified", java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
                        .format(java.time.Instant.ofEpochSecond(touched.values.maxOrNull() ?: 0).atZone(java.time.ZoneOffset.UTC)))
                    val rest = notes.filterKeys { touched[it]!! >= since && it > (q["chunkCursor"]?.toLong() ?: 0) }
                    val chunk = rest.entries.take(q["chunkSize"]?.toInt() ?: rest.size)
                    if (chunk.size < rest.size) x.responseHeaders.add("X-Notes-Chunk-Cursor", chunk.last().key.toString())
                    val ids = if (chunk.size < rest.size) emptySet() else notes.keys - chunk.map { it.key }.toSet()
                    200 to JSONArray(chunk.map { it.value } + ids.map { JSONObject().put("id", it) }).toString()
                }
                x.requestMethod == "POST" -> 200 to put(++next, JSONObject(body))
                id !in notes -> 404 to "{}"
                id == locked -> 423 to "{}"
                x.requestMethod == "DELETE" -> { notes.remove(id); files.keys.removeAll { it.startsWith(".attachments.$id/") }; 200 to "[]" }
                x.requestHeaders.getFirst("If-Match").let { it != null && it != "\"${notes[id]!!["etag"]}\"" } -> 412 to notes[id].toString()
                else -> 200 to put(id!!, JSONObject(body))
            }
            val bytes = file ?: text.toByteArray()
            x.sendResponseHeaders(code, bytes.size.toLong())
            x.responseBody.use { it.write(bytes) }
        }
        http.start()
    }

    private fun put(id: Long, change: JSONObject): String {
        val n = notes.getOrPut(id) { JSONObject().put("id", id).put("title", "").put("content", "").put("category", "").put("favorite", false).put("modified", now()) }
        change.keys().forEach { n.put(it, change[it]) }
        touched[id] = now()
        return n.put("etag", java.util.UUID.randomUUID().toString()).toString()
    }
}
