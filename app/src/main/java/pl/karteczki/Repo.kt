package pl.karteczki

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.content.edit
import androidx.core.database.sqlite.transaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream

class Import(val running: Boolean, val text: String)

/** Lokalna baza jest źródłem prawdy dla UI; sync() uzgadnia ją z Nextcloud. */
class Repo(
    val context: Context, private val onEdit: () -> Unit = {}, private val onChange: (List<Note>) -> Unit = {},
) : SQLiteOpenHelper(context, "notes.db", null, 3) {
    val images = Images(context)

    // "id notatki/local:…" -> ścieżka na serwerze; otwarty edytor może jeszcze używać nazwy lokalnej
    private val uploaded = context.getSharedPreferences("uploaded", Context.MODE_PRIVATE)
    private val prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE)

    // Jeden wątek bazy: zapisy z edytora wykonują się w kolejności zlecenia.
    private val db = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + db)
    private val syncLock = Mutex()
    private var openId: String? = null

    val notes = MutableStateFlow<List<Note>?>(null)
    val account = MutableStateFlow(prefs.getString("server", null)?.let {
        Account(it, prefs.getString("user", "")!!, prefs.getString("password", "")!!)
    })
    val syncing = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    /** Notatka, o której mówi [error], gdy blokuje ją serwer. */
    val locked = MutableStateFlow<LockedError?>(null)
    val loggingIn = MutableStateFlow(false)
    private var loginJob: Job? = null

    init {
        scope.launch { reload() }
    }

    override fun onCreate(db: SQLiteDatabase) = db.execSQL(
        """CREATE TABLE notes(id TEXT PRIMARY KEY, title TEXT NOT NULL, content TEXT NOT NULL, color TEXT NOT NULL,
        label TEXT NOT NULL, archived INTEGER NOT NULL, favorite INTEGER NOT NULL, modified INTEGER NOT NULL,
        readonly INTEGER NOT NULL, remote_id INTEGER UNIQUE, etag TEXT NOT NULL, dirty INTEGER NOT NULL, deleted INTEGER NOT NULL,
        reminder TEXT NOT NULL DEFAULT '', labels TEXT NOT NULL DEFAULT '')"""
    )

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) db.execSQL("ALTER TABLE notes ADD COLUMN reminder TEXT NOT NULL DEFAULT ''")
        if (old < 3) db.execSQL("ALTER TABLE notes ADD COLUMN labels TEXT NOT NULL DEFAULT ''") // etykiety poza folderem
    }

    // --- SQL (tylko na wątku bazy) ---

    private fun exec(sql: String, vararg args: Any?): Int = writableDatabase.compileStatement(sql).use { s ->
        args.forEachIndexed { i, a ->
            when (a) {
                null -> s.bindNull(i + 1)
                is String -> s.bindString(i + 1, a)
                is Boolean -> s.bindLong(i + 1, if (a) 1 else 0)
                else -> s.bindLong(i + 1, (a as Number).toLong())
            }
        }
        s.executeUpdateDelete()
    }

    private fun select(where: String, vararg args: String): List<Note> =
        writableDatabase.rawQuery("SELECT * FROM notes WHERE $where", args).use { c ->
            generateSequence { if (c.moveToNext()) c.note() else null }.toList()
        }

    private fun Cursor.note() = Note(
        getString(0), getString(1), getString(2), getString(3), getString(4), getInt(5) == 1, getInt(6) == 1, getLong(7),
        getInt(8) == 1, if (isNull(9)) null else getLong(9), getString(10), getInt(11), getInt(12) == 1, getString(13), splitLabels(getString(14)),
    )

    private fun insert(n: Note) = exec(
        "INSERT INTO notes VALUES(?,?,?,?,?,?,?,?,?,?,?,?,0,?,?)",
        n.id, n.title, n.content, n.color, n.label, n.archived, n.favorite, n.modified, n.readonly, n.remoteId, n.etag, n.dirty, n.reminder,
        joinLabels(n.extra),
    )

    /** Nadpisuje wiersz stanem z serwera, o ile użytkownik nie zmienił go od wersji [dirty]. */
    private fun overwrite(id: String, s: Note, dirty: Int) = exec(
        """UPDATE notes SET title=?,content=?,color=?,label=?,archived=?,favorite=?,modified=?,readonly=?,remote_id=?,etag=?,reminder=?,labels=?,dirty=0
        WHERE id=? AND dirty=? AND deleted=0""",
        s.title, s.content, s.color, s.label, s.archived, s.favorite, s.modified, s.readonly, s.remoteId, s.etag, s.reminder, joinLabels(s.extra), id, dirty,
    )

    // ponytail: po każdej zmianie czytamy całą tabelę; przy tysiącach notatek zamienić na zapytania per widok
    private fun reload() {
        val all = select("deleted=0 ORDER BY modified DESC")
        notes.value = all
        onChange(all)
    }

    fun refresh(done: () -> Unit) {
        scope.launch {
            try { reload() } finally { done() }
        }
    }

    /** Wołać poza wątkiem głównym. */
    fun loadImage(remoteId: Long?, path: String, max: Int) = images.load(path, max) {
        val a = account.value
        if (a == null || remoteId == null) null else Api(a).download(remoteId, path)
    }

    // --- operacje UI ---

    private fun edit(block: () -> Unit) = scope.launch {
        block()
        reload()
        if (account.value != null) onEdit()
    }

    /** Zapisuje pola użytkownika. Cofa też usunięcie, nawet jeśli zdążyło się zsynchronizować. */
    fun save(n: Note) = edit {
        val updated = exec(
            "UPDATE notes SET title=?,content=?,color=?,label=?,archived=?,favorite=?,modified=?,reminder=?,labels=?,dirty=dirty+1,deleted=0 WHERE id=?",
            n.title, n.content, n.color, n.label, n.archived, n.favorite, n.modified, n.reminder, joinLabels(n.extra), n.id,
        )
        if (updated == 0 && (n.title + n.content).isNotBlank()) {
            insert(n.copy(readonly = false, remoteId = null, etag = "", dirty = 1))
        }
    }

    /** Zmiana wielu notatek naraz i jej cofnięcie. Nie rusza treści, więc nie nadpisze tego, co właśnie przyszło z serwera. */
    fun organize(notes: List<Note>) = edit {
        writableDatabase.transaction {
            for (n in notes) {
                val updated = exec(
                    "UPDATE notes SET label=?,labels=?,archived=?,favorite=?,dirty=dirty+1,deleted=0 WHERE id=?", n.label, joinLabels(n.extra), n.archived, n.favorite, n.id,
                )
                if (updated == 0) insert(n.copy(remoteId = null, etag = "", dirty = 1)) // usunięcie zdążyło się zsynchronizować
            }
        }
    }

    fun delete(ids: Collection<String>) = edit {
        writableDatabase.transaction { for (id in ids) exec("UPDATE notes SET deleted=1 WHERE id=?", id) }
    }

    /** Odhaczenie z widżetu; [raw] pilnuje, by nieaktualny widżet nie trafił w inną linię. */
    suspend fun toggleItem(id: String, index: Int, raw: String) = edit {
        val n = select("id=? AND deleted=0 AND readonly=0", id).firstOrNull() ?: return@edit
        val lines = toLines(n.content)
        val line = lines.getOrNull(index)?.takeIf { it.raw == raw } ?: return@edit
        val content = lines.map { if (it === line) it.copy(checked = it.checked != true) else it }.toContent()
        exec("UPDATE notes SET content=?,modified=?,dirty=dirty+1 WHERE id=?", content, now(), id)
    }.join()

    suspend fun ids(): Set<String> = withContext(db) {
        writableDatabase.rawQuery("SELECT id FROM notes", null).use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet() }
    }

    /** Nowe notatki z importu: wszystkie albo żadna. */
    suspend fun addAll(new: List<Note>) = withContext(db) {
        writableDatabase.transaction { for (n in new) insert(n.copy(dirty = 1)) }
        reload()
        if (account.value != null) onEdit()
    }

    /** Trwa niezależnie od ekranu; tekst postępu albo wynik, null = nic do pokazania. */
    val importing = MutableStateFlow<Import?>(null)

    fun startImport(temp: File, open: () -> InputStream) {
        if (importing.value?.running == true) return
        importing.value = Import(true, context.getString(R.string.import_reading))
        CoroutineScope(Dispatchers.IO).launch {
            val text = try {
                importJoplin(temp, { importing.value = Import(true, it) }, open).text(context)
            } catch (_: EOFException) {
                context.getString(R.string.import_incomplete)
            } catch (e: IOException) {
                context.getString(R.string.import_failed, if (e is ImportError) context.getString(e.text) else e.message)
            } catch (_: SecurityException) {
                context.getString(R.string.import_no_access)
            }
            importing.value = Import(false, text)
        }
    }

    fun delete(id: String) = delete(listOf(id))

    /** Dopóki notatka jest otwarta, pobieranie jej nie podmienia; zmiana z serwera wyjdzie jako konflikt, nie nadpisanie. */
    suspend fun open(id: String): Note? = withContext(db) {
        openId = id
        select("id=? AND deleted=0", id).firstOrNull()
    }

    fun close(id: String) {
        scope.launch {
            if (openId == id) openId = null
            if (exec("DELETE FROM notes WHERE id=? AND remote_id IS NULL AND trim(title||content)=''", id) > 0) reload()
        }
    }

    // --- konto ---

    fun login(server: String, openBrowser: (String) -> Unit) {
        loginJob?.cancel()
        loggingIn.value = true
        error.value = null
        loginJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                val flow = LoginFlow(server)
                withContext(Dispatchers.Main) { openBrowser(flow.loginUrl) }
                repeat(600) { // token żyje 20 minut
                    delay(2000)
                    val a = try { flow.poll() } catch (e: HttpError) { throw e } catch (e: IOException) { null }
                    if (a != null) {
                        setAccount(a)
                        launch { sync() }
                        return@launch
                    }
                }
                error.value = context.getString(R.string.login_expired)
            } catch (e: IOException) {
                error.value = errorText(context, e)
            } catch (e: JSONException) {
                error.value = errorText(context, e)
            } finally {
                if (loginJob == coroutineContext[Job]) loggingIn.value = false
            }
        }
    }

    fun cancelLogin() {
        loginJob?.cancel()
        loggingIn.value = false
    }

    fun setAccount(a: Account) {
        prefs.edit(commit = true) {
            clear()
            putString("server", a.server).putString("user", a.user).putString("password", a.password)
        }
        account.value = a
    }

    /** Zsynchronizowane notatki znikają z telefonu; niewysłane zostają jako lokalne. */
    fun logout() {
        CoroutineScope(Dispatchers.IO).launch {
            syncLock.withLock {
                val a = account.value ?: return@launch
                withContext(db) {
                    writableDatabase.transaction {
                        exec("DELETE FROM notes WHERE dirty=0 OR deleted=1")
                        exec("UPDATE notes SET remote_id=NULL, etag='', readonly=0")
                    }
                    reload()
                }
                prefs.edit(commit = true) { clear() }
                uploaded.edit { clear() }
                images.clearCache()
                account.value = null
                error.value = null
                locked.value = null
                try { Api(a).revokePassword() } catch (_: IOException) { }
            }
        }
    }

    // --- synchronizacja ---

    /** Zwraca true, gdy wszystko się powiodło. Raz zaczęta nie daje się przerwać, żeby nie zgubić odpowiedzi serwera. */
    suspend fun sync(): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        syncLock.withLock {
            val api = Api(account.value ?: return@withLock true)
            syncing.value = true
            val problem = try {
                pull(api) // najpierw: jeśli API nie działa, dalej nie wolno ufać kodom 404
                push(api)
            } catch (e: IOException) {
                e
            } catch (e: JSONException) {
                e
            }
            withContext(db) {
                reload()
                images.clean(select("content LIKE '%local:%'").flatMapTo(HashSet()) { images(it.content) })
            }
            error.value = problem?.let { errorText(context, it) }
            locked.value = problem as? LockedError
            syncing.value = false
            problem == null
        }
    }

    /** Tylko na życzenie: ktoś może właśnie pisać w przeglądarce. Zmianę zapisaną tam wcześniej wykryje etag, jak zwykły konflikt. */
    suspend fun unlock() = withContext(NonCancellable + Dispatchers.IO) {
        val note = locked.value ?: return@withContext
        val refused = try {
            Api(account.value ?: return@withContext).unlock(note.remoteId ?: return@withContext)
            null
        } catch (e: IOException) {
            e
        }
        sync()
        if (refused is HttpError && locked.value?.remoteId == note.remoteId) {
            error.value = context.getString(R.string.unlock_failed, note.title, refused.code)
        }
    }

    private suspend fun pull(api: Api) {
        val (list, lastModified) = api.list(prefs.getLong("since", 0))
        val complete = withContext(db) { writableDatabase.transaction { merge(list) } }
        if (complete) prefs.edit { putLong("since", lastModified) }
    }

    /** Zwraca false, gdy jakąś zmianę pominięto i trzeba ją pobrać ponownie. */
    private fun merge(list: JSONArray): Boolean {
        var complete = true
        val ids = HashSet<Long>()
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            ids += o.getLong("id")
            if (!o.has("content")) continue // bez zmian
            if (o.optBoolean("error")) { // "content" to komunikat błędu, nie notatka
                complete = false
                continue
            }
            val s = noteFromJson(o)
            val local = select("remote_id=?", s.remoteId.toString()).firstOrNull()
            when {
                local == null -> {
                    // Wysłana wcześniej, ale odpowiedź serwera nie dotarła: połącz zamiast dublować.
                    val twin = select("remote_id IS NULL AND modified=? AND content=?", s.modified.toString(), s.content).firstOrNull()
                    if (twin == null) insert(s) else setRemote(twin.id, s)
                }
                local.etag == s.etag || local.dirty > 0 || local.deleted -> Unit // rozstrzygnie push()
                local.id == openId -> complete = false
                else -> overwrite(local.id, s, 0)
            }
        }
        for (n in select("remote_id IS NOT NULL")) when {
            n.remoteId in ids -> Unit
            n.deleted -> exec("DELETE FROM notes WHERE id=?", n.id)
            n.dirty > 0 -> setRemote(n.id, null) // usunięta na serwerze, ale edytowana tutaj: edycja wygrywa
            n.id != openId -> exec("DELETE FROM notes WHERE id=?", n.id)
        }
        return complete
    }

    private fun setRemote(id: String, s: Note?) =
        exec("UPDATE notes SET remote_id=?, etag=? WHERE id=?", s?.remoteId, s?.etag.orEmpty(), id)

    /** Kłopot z jedną notatką nie blokuje pozostałych; zwraca pierwszy taki błąd. */
    private suspend fun push(api: Api): Exception? {
        var first: Exception? = null
        for (n in withContext(db) { select("dirty>0 OR deleted=1") }) {
            try {
                if (n.deleted) pushDelete(api, n) else pushEdit(api, n)
            } catch (e: HttpError) {
                if (e.code == 401) throw e
                first = first ?: if (e.code == 423) LockedError(n.title.ifBlank { deriveTitle(n.content) }, n.remoteId) else e
            } catch (e: UploadError) {
                first = first ?: e
            }
        }
        return first
    }

    private suspend fun pushDelete(api: Api, n: Note) {
        try {
            if (n.remoteId != null) api.delete(n.remoteId)
        } catch (e: HttpError) {
            if (e.code == 403) withContext(db) { exec("UPDATE notes SET deleted=0 WHERE id=?", n.id) }
            if (e.code != 404) throw e
        }
        withContext(db) { exec("DELETE FROM notes WHERE id=? AND deleted=1", n.id) }
    }

    /** Wysyła czekające zdjęcia i podstawia ich adresy na serwerze. Tekst ma dotrzeć nawet, gdy zdjęcie się nie uda. */
    private fun uploadImages(api: Api, n: Note): Pair<Note, UploadError?> {
        var content = n.content
        var problem: UploadError? = null
        for (path in images(content).filter(::isLocal)) {
            val key = "${n.remoteId}/$path"
            val file = images.file(path)
            val remote = uploaded.getString(key, null) ?: try {
                if (!file.exists()) continue // zdjęcie czeka na innym telefonie
                val bytes = file.readBytes()
                api.upload(n.remoteId!!, file.name, bytes).also {
                    uploaded.edit(commit = true) { putString(key, it) }
                    images.store(it, bytes)
                }
            } catch (e: HttpError) {
                if (e.code == 401) throw e
                problem = UploadError(e)
                continue
            }
            content = content.replace("($path)", "(${remote.replace(" ", "%20")})")
        }
        return n.copy(content = content) to problem
    }

    /** Notatka tworzona na nowo (kopia z konfliktu, cofnięte usunięcie) dostaje własne zdjęcia: serwer kasuje je razem ze starą. */
    private suspend fun adoptImages(n: Note): Note {
        var content = n.content
        for (path in images(content).filter { !isLocal(it) && images.file(it).exists() }) {
            val local = images.newLocal()
            images.file(path).copyTo(images.file(local))
            content = content.replace("($path)", "($local)")
            withContext(db) { exec("UPDATE notes SET content=replace(content,?,?) WHERE id=?", "($path)", "($local)", n.id) }
        }
        return n.copy(content = content)
    }

    private suspend fun pushEdit(api: Api, row: Note) {
        if (row.remoteId == null) {
            val n = adoptImages(row)
            val s = api.create(n)
            if (images(n.content).any { isLocal(it) && images.file(it).exists() }) {
                // Zdjęcia można dołączyć dopiero do istniejącej notatki; wiersz zostaje "dirty" i idzie drugi raz.
                withContext(db) { setRemote(n.id, s) }
                pushAgain(api, n.id)
            } else {
                withContext(db) { if (overwrite(n.id, s, n.dirty) == 0) setRemote(n.id, s) }
            }
            return
        }
        val (n, problem) = uploadImages(api, row)
        try {
            val s = api.update(n)
            if (problem != null) {
                withContext(db) { setRemote(n.id, s) }
                throw problem
            }
            // Zmieniona w trakcie wysyłania: zapamiętaj tylko etag, reszta pójdzie następnym razem.
            withContext(db) { if (overwrite(n.id, s, n.dirty) == 0) setRemote(n.id, s) }
        } catch (e: HttpError) {
            when (e.code) {
                404 -> withContext(db) { setRemote(n.id, null) }
                412 -> {
                    val s = noteFromJson(JSONObject(e.body))
                    val same = withContext(db) {
                        if (s.sameAs(n)) {
                            overwrite(n.id, s, n.dirty)
                            true
                        } else {
                            writableDatabase.transaction {
                                detach(n)
                                insert(s)
                            }
                            false
                        }
                    }
                    if (same) return
                }
                403 -> { // ktoś odebrał prawo zapisu: nasza wersja zostaje kopią, oryginał pobierze następny pull
                    withContext(db) { detach(n) }
                    prefs.edit { remove("since") }
                }
                else -> throw e
            }
            pushAgain(api, n.id)
        }
    }

    private suspend fun pushAgain(api: Api, id: String) {
        withContext(db) { select("id=? AND deleted=0", id).firstOrNull() }?.let { pushEdit(api, it) }
    }

    // ponytail: konflikt = dwie notatki, bez scalania treści; dodać diff3, jeśli konflikty okażą się częste
    private fun detach(n: Note) = exec(
        "UPDATE notes SET remote_id=NULL, etag='', readonly=0, title=?, dirty=dirty+1 WHERE id=?",
        context.getString(R.string.conflict, n.title.ifBlank { deriveTitle(n.content) }), n.id,
    )
}
