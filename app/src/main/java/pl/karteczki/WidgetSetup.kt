package pl.karteczki

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** Wybór zawartości przy dodawaniu widżetu i po przytrzymaniu → Ustawienia. */
class WidgetSetupActivity : ThemedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider
        if (provider?.packageName != packageName) return finish()
        enableEdgeToEdge()
        setContent {
            AppTheme {
                val notes by repo.notes.collectAsStateWithLifecycle()
                WidgetSetup(notes.orEmpty(), provider.className == NoteWidgetReceiver::class.java.name) { choice ->
                    WidgetPrefs.set(this, id, choice)
                    lifecycleScope.launch {
                        updateWidgets(this@WidgetSetupActivity)
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                        finish()
                    }
                }
            }
        }
    }
}

@Composable
fun WidgetSetup(notes: List<Note>, single: Boolean, pick: (String) -> Unit) {
    val options = if (single) notes.sortedBy { it.archived }.map { Triple("note:${it.id}", it.title.ifEmpty { deriveTitle(it.content) }, R.drawable.ic_notebook_pen) }
    else listOf(Triple("", stringResource(R.string.all_notes), R.drawable.ic_notebook_pen), Triple("pinned", stringResource(R.string.pinned), R.drawable.ic_pin)) +
        notes.labels().map { Triple("label:$it", it, R.drawable.ic_hash) }
    Surface(color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding(), contentPadding = PaddingValues(20.dp)) {
            item {
                Text(stringResource(if (single) R.string.choose_note else R.string.what_to_show), Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.displaySmall)
                if (options.isEmpty()) Text(stringResource(R.string.no_notes_yet))
            }
            items(options, { it.first }) { (id, name, icon) ->
                Row(
                    Modifier.fillMaxWidth().clickable { pick(id) }.padding(vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    Glyph(icon, null, size = 20.dp)
                    Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
