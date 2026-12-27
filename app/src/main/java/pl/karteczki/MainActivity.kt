package pl.karteczki

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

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

    /** Tekst z "Udostępnij" staje się nową notatką. */
    private fun receive(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val note = Note(
            title = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().take(100),
            content = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(MAX_CONTENT),
        )
        if ((note.title + note.content).isBlank()) return
        repo.save(note)
        shared = note.id
    }
}
