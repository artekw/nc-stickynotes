package pl.karteczki

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.Base64
import java.util.UUID

class HttpError(val code: Int, val body: String) : IOException("HTTP $code")

class UploadError(cause: HttpError) : IOException(cause)

/** Ktoś trzyma plik tej notatki, zwykle edytor Nextcloud w przeglądarce; zmiana czeka w telefonie. */
class LockedError(val title: String, val remoteId: Long?) : IOException()

data class Account(val server: String, val user: String, val password: String)

class Response(val bytes: ByteArray, val lastModified: Long, val nextChunk: String?) {
    val body get() = bytes.decodeToString()
}

private fun http(
    method: String, url: String, account: Account? = null,
    body: ByteArray? = null, type: String = "application/json", ifMatch: String = "",
    readTimeout: Int = 60_000,
): Response {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = readTimeout
        c.instanceFollowRedirects = false // nie wysyłaj hasła pod inny adres
        c.setRequestProperty("User-Agent", local("Karteczki", "StickyNotes") + " ($PLATFORM)") // tak nazwie się hasło aplikacji w Nextcloud
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("OCS-APIRequest", "true")
        if (account != null) {
            val basic = Base64.getEncoder().encodeToString("${account.user}:${account.password}".toByteArray())
            c.setRequestProperty("Authorization", "Basic $basic")
        }
        if (ifMatch.isNotEmpty()) c.setRequestProperty("If-Match", "\"$ifMatch\"")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", type)
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val bytes = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        if (code !in 200..299) throw HttpError(code, bytes.decodeToString())
        return Response(bytes, c.lastModified / 1000, c.getHeaderField("X-Notes-Chunk-Cursor"))
    } finally {
        c.disconnect()
    }
}

/** API aplikacji Notes: https://github.com/nextcloud/notes/blob/main/docs/api/v1.md */
class Api(private val account: Account) {
    private val base = "${account.server}/index.php/apps/notes/api/v1/notes"

    /** Wszystkie notatki; niezmienione od [since] mają samo pole "id". */
    fun list(since: Long): Pair<JSONArray, Long> {
        val all = JSONArray()
        var cursor = ""
        while (true) { // w porcjach, bo wszystkie naraz wolny serwer zbiera dłużej, niż wolno czekać
            // Za pierwszym razem serwer czyta każdy plik, zanim odda choćby pierwszą porcję.
            val r = http("GET", "$base?pruneBefore=$since&chunkSize=50$cursor", account, readTimeout = if (since == 0L) 300_000 else 60_000)
            JSONArray(r.body).let { for (i in 0 until it.length()) all.put(it[i]) } // ostatnia zawiera też same "id" wszystkich notatek
            cursor = "&chunkCursor=" + (r.nextChunk ?: return all to r.lastModified)
        }
    }

    fun create(n: Note) = noteFromJson(JSONObject(http("POST", base, account, n.toJson().toString().toByteArray()).body))

    fun update(n: Note) =
        noteFromJson(JSONObject(http("PUT", "$base/${n.remoteId}", account, n.toJson().toString().toByteArray(), ifMatch = n.etag).body))

    fun delete(remoteId: Long) { http("DELETE", "$base/$remoteId", account) }

    /** Zdejmuje blokadę aplikacji files_lock; właściciel pliku może zdjąć także tę założoną przez edytor w przeglądarce. */
    fun unlock(remoteId: Long) { http("DELETE", "${account.server}/ocs/v2.php/apps/files_lock/lock/$remoteId", account) }

    // Załączniki: od Notes 4.12.3 (API 1.4)
    private val attachments = "${account.server}/index.php/apps/notes/api/v1.4/attachment"

    /** Zwraca ścieżkę do wstawienia w notatce, np. ".attachments.12/zdjecie.jpg". */
    fun upload(remoteId: Long, name: String, jpeg: ByteArray): String {
        val boundary = "karteczki-${UUID.randomUUID()}"
        val head = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\nContent-Type: image/jpeg\r\n\r\n"
        val body = head.toByteArray() + jpeg + "\r\n--$boundary--\r\n".toByteArray()
        return JSONObject(http("POST", "$attachments/$remoteId", account, body, "multipart/form-data; boundary=$boundary").body).getString("filename")
    }

    fun download(remoteId: Long, path: String): ByteArray =
        http("GET", "$attachments/$remoteId?path=" + URLEncoder.encode(decodeUri(path), "UTF-8"), account).bytes

    fun revokePassword() { http("DELETE", "${account.server}/ocs/v2.php/core/apppassword", account) }
}

/** Login Flow v2: logowanie (z 2FA) odbywa się w przeglądarce, aplikacja dostaje osobne hasło. */
class LoginFlow(server: String) {
    private val https = server.startsWith("https://")
    private val token: String
    private val endpoint: String
    val loginUrl: String

    init {
        val o = JSONObject(http("POST", "$server/index.php/login/v2", body = ByteArray(0), type = "application/x-www-form-urlencoded").body)
        token = o.getJSONObject("poll").getString("token")
        endpoint = secure(o.getJSONObject("poll").getString("endpoint"))
        loginUrl = secure(o.getString("login"))
    }

    /** null = użytkownik jeszcze nie potwierdził. */
    fun poll(): Account? = try {
        val body = ("token=" + URLEncoder.encode(token, "UTF-8")).toByteArray()
        val o = JSONObject(http("POST", endpoint, body = body, type = "application/x-www-form-urlencoded").body)
        Account(secure(o.getString("server")).trimEnd('/'), o.getString("loginName"), o.getString("appPassword"))
    } catch (e: HttpError) {
        if (e.code == 404) null else throw e
    }

    // Nextcloud za reverse proxy bez "overwriteprotocol" zwraca adresy http://
    private fun secure(url: String) = if (https) url.replaceFirst("http://", "https://") else url
}

/** Zwraca adres z https:// albo null, gdy jest niepoprawny lub nieszyfrowany. */
fun normalizeServer(input: String): String? {
    val s = input.trim().substringBefore("/index.php").trimEnd('/')
    val url = if ("://" in s) s else "https://$s"
    return url.takeIf { Regex("""https://(\[[0-9a-fA-F:]+]|[^\s/?#@:]+)(:\d+)?(/[^\s?#]*)?""").matches(it) }
}

fun errorText(context: Context, e: Exception): String = when (e) {
    is LockedError -> context.getString(R.string.error_note_locked, e.title)
    is UploadError -> context.getString(when ((e.cause as HttpError).code) {
        400, 404, 405 -> R.string.upload_old_notes
        413 -> R.string.upload_too_big
        507 -> R.string.upload_storage
        else -> R.string.upload_failed
    })
    is HttpError -> when (e.code) {
        in 300..399 -> context.getString(R.string.error_redirect)
        401 -> context.getString(R.string.error_login)
        404 -> context.getString(R.string.error_no_api)
        423 -> context.getString(R.string.error_locked)
        503 -> context.getString(R.string.error_maintenance)
        507 -> context.getString(R.string.error_storage)
        else -> context.getString(R.string.error_server, e.code)
    }
    is JSONException -> context.getString(R.string.error_response)
    else -> context.getString(R.string.error_connection) + ": " + when {
        generateSequence<Throwable>(e) { it.cause }.any { it is CertificateException } -> context.getString(R.string.cause_certificate)
        e is UnknownHostException -> context.getString(R.string.cause_unknown_host)
        e is SocketTimeoutException && e.message.orEmpty().contains("connect", true) -> context.getString(R.string.cause_connect_timeout)
        e is SocketTimeoutException -> context.getString(R.string.cause_timeout)
        else -> e.message ?: e.javaClass.simpleName
    }
}
