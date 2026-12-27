package pl.karteczki

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class MainActivity : ComponentActivity() {
    private var shared by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receive(intent)
        setContent { AppTheme { Root(repo, shared) { shared = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    /** Otwiera notatkę z powiadomienia albo robi nową z tekstu lub zdjęć z "Udostępnij". */
    private fun receive(intent: Intent) {
        if (intent.action == OPEN) shared = intent.getStringExtra(OPEN)
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
        val pictures = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?: listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        val note = Note(
            title = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().take(100),
            content = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(MAX_CONTENT),
        )
        lifecycleScope.launch {
            val tail = withContext(Dispatchers.IO) { importAll(repo, pictures) }.fold("", ::addImage)
            val full = note.copy(content = note.content + tail)
            if ((full.title + full.content).isBlank()) return@launch
            repo.save(full)
            shared = full.id
        }
    }

    companion object {
        const val OPEN = "pl.karteczki.OPEN"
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
