package pl.karteczki

import android.content.Context
import android.media.MediaRecorder
import android.os.SystemClock
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withStarted
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizer
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.takeWhile
import java.io.File
import java.io.IOException
import java.util.Locale

/** Język aplikacji może nie mieć kraju, a ML Kit zna tylko pełne nazwy. */
fun speechLocale(l: Locale): Locale = when (l.language) {
    "pl" -> Locale.forLanguageTag("pl-PL")
    "en" -> Locale.US
    else -> l
}

/** Dyktowana lista przedłuża listę z końca notatki; poza tym nowy tekst to osobny akapit. */
fun appendText(content: String, text: String): String {
    if (content.isBlank()) return text
    val same = Line.parse(text.substringBefore("\n")).checked != null && Line.parse(content.trimEnd().substringAfterLast("\n")).checked != null
    return content.trimEnd() + (if (same) "\n" else "\n\n") + text
}

/** Wynik przychodzi po kawałku na każdy fragment wypowiedzi, każdy trafia do osobnej linii; [partial] dostaje to, co już wiadomo. */
suspend fun Flow<SpeechRecognizerResponse>.transcript(partial: (String) -> Unit = {}): String {
    val parts = mutableListOf<String>()
    takeWhile { it !is SpeechRecognizerResponse.CompletedResponse }.collect {
        when (it) {
            is SpeechRecognizerResponse.FinalTextResponse -> { parts += it.text.trim(); partial(parts.joinToString(" ")) }
            is SpeechRecognizerResponse.PartialTextResponse -> partial((parts + it.text.trim()).joinToString(" "))
            is SpeechRecognizerResponse.ErrorResponse -> throw it.e
            else -> {}
        }
    }
    return parts.filter { it.isNotEmpty() }.joinToString("\n")
}

/** Dokładniejszy model Gemini Nano, a gdzie go nie ma, zwykły. Oba działają w telefonie. */
private suspend fun openRecognizer(language: Locale): SpeechRecognizer {
    val problems = mutableListOf<String>()
    for (mode in listOf(SpeechRecognizerOptions.Mode.MODE_ADVANCED, SpeechRecognizerOptions.Mode.MODE_BASIC)) {
        var client: SpeechRecognizer? = null
        var usable = false
        try {
            client = SpeechRecognition.getClient(speechRecognizerOptions { locale = language; preferredMode = mode })
            usable = client.checkStatus() != FeatureStatus.UNAVAILABLE
            if (usable) return client
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Voice", "Tryb $mode", e)
            problems += e.message ?: e.javaClass.simpleName
        } finally {
            if (!usable) client?.close()
        }
    }
    throw IOException((listOf(language.toLanguageTag()) + problems).joinToString("\n"))
}

private suspend fun SpeechRecognizer.downloadModel(progress: (Long) -> Unit) {
    if (checkStatus() == FeatureStatus.AVAILABLE) return
    val end = download().onEach { if (it is DownloadStatus.DownloadProgress) progress(it.totalBytesDownloaded) }
        .first { it is DownloadStatus.DownloadCompleted || it is DownloadStatus.DownloadFailed }
    if (end is DownloadStatus.DownloadFailed) throw end.e
}

private suspend fun SpeechRecognizer.transcribe(file: File, partial: (String) -> Unit): String =
    AudioSource.fromFile(file).use { source -> startRecognition(speechRecognizerRequest { audioSource = source }).transcript(partial) }

@RequiresApi(31)
private fun startRecorder(context: Context, file: File): MediaRecorder {
    file.parentFile!!.mkdirs()
    val recorder = MediaRecorder(context)
    try {
        recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        recorder.setAudioChannels(1)
        recorder.setAudioSamplingRate(16_000)
        recorder.setAudioEncodingBitRate(64_000)
        recorder.setOutputFile(file)
        recorder.prepare()
        recorder.start()
    } catch (e: Exception) {
        recorder.release()
        throw e
    }
    return recorder
}

private enum class Phase { PREPARING, RECORDING, RECORDED, TRANSCRIBING, FAILED }

/**
 * Nagrywa i oddaje rozpoznany tekst do [insert]. Nagranie znika dopiero po wstawieniu tekstu albo odrzuceniu,
 * więc błąd rozpoznawania nie kosztuje ponownego dyktowania.
 */
@RequiresApi(31)
@Composable
fun VoiceDialog(close: () -> Unit, insert: suspend (String) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val put by rememberUpdatedState(insert)
    val file = remember { File(context.cacheDir, "voice/recording.m4a") }
    val language = remember { speechLocale(context.resources.configuration.locales[0]) }
    var phase by rememberSaveable { mutableStateOf(Phase.PREPARING) }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    var detail by rememberSaveable { mutableStateOf("") } // techniczny opis błędu, potrzebny przy testach na różnych telefonach
    var downloaded by remember { mutableLongStateOf(0L) }
    var seconds by remember { mutableLongStateOf(0L) }
    var heard by remember { mutableStateOf("") }
    val client = remember { mutableStateOf<SpeechRecognizer?>(null) }
    val recorder = remember { mutableStateOf<MediaRecorder?>(null) }

    fun fail(next: Phase, message: Int, e: Exception? = null) {
        if (e != null) Log.w("Voice", e)
        error = message
        detail = e?.message.orEmpty()
        phase = next
    }
    fun finish(next: Phase) {
        val r = recorder.value ?: return
        recorder.value = null
        try {
            r.stop()
            phase = next
        } catch (e: RuntimeException) { // nic się nie nagrało
            file.delete()
            fail(Phase.FAILED, R.string.voice_record_failed, e)
        } finally {
            r.release()
        }
    }
    fun discard() {
        recorder.value?.release()
        recorder.value = null
        file.delete()
        close()
    }

    // W tle system odcina mikrofon, więc wyjście z aplikacji kończy nagranie.
    LifecycleStartEffect(Unit) { onStopOrDispose { finish(Phase.RECORDED) } }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            client.value?.close()
        }
    }
    LaunchedEffect(phase) {
        when (phase) {
            Phase.PREPARING -> {
                try {
                    client.value = openRecognizer(language)
                } catch (e: IOException) {
                    return@LaunchedEffect fail(Phase.FAILED, R.string.voice_unavailable, e)
                }
                try {
                    client.value!!.downloadModel { downloaded = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@LaunchedEffect fail(Phase.FAILED, R.string.voice_download_failed, e)
                }
                try {
                    lifecycle.withStarted { recorder.value = startRecorder(context, file) }
                    phase = Phase.RECORDING
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail(Phase.FAILED, R.string.voice_record_failed, e)
                }
            }
            Phase.RECORDING -> {
                val start = SystemClock.elapsedRealtime()
                while (true) {
                    seconds = (SystemClock.elapsedRealtime() - start) / 1000
                    delay(200)
                }
            }
            Phase.TRANSCRIBING -> {
                error = null
                heard = ""
                try {
                    val c = client.value ?: openRecognizer(language).also { client.value = it }
                    val text = c.transcribe(file) { heard = it }
                    if (text.isEmpty()) return@LaunchedEffect fail(Phase.RECORDED, R.string.voice_empty)
                    put(text)
                    file.delete()
                    close()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail(Phase.RECORDED, R.string.voice_failed, e)
                }
            }
            Phase.RECORDED, Phase.FAILED -> {}
        }
    }

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false), // przypadkowy gest nie może skasować nagrania
        icon = { Glyph(R.drawable.ic_mic, null, if (phase == Phase.RECORDING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) },
        text = {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                val message = when (phase) {
                    Phase.PREPARING -> if (downloaded == 0L) stringResource(R.string.voice_preparing) else stringResource(R.string.voice_downloading, Formatter.formatShortFileSize(context, downloaded))
                    Phase.RECORDING -> stringResource(R.string.voice_recording, DateUtils.formatElapsedTime(seconds))
                    Phase.TRANSCRIBING -> stringResource(R.string.voice_transcribing)
                    Phase.RECORDED, Phase.FAILED -> stringResource(error ?: R.string.voice_recorded)
                }
                Text(message, style = MaterialTheme.typography.bodyLarge)
                if (phase == Phase.RECORDING) Text(stringResource(R.string.voice_list_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                if (phase == Phase.PREPARING || phase == Phase.TRANSCRIBING) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (phase == Phase.TRANSCRIBING && heard.isNotEmpty()) Text(heard.takeLast(300))
                if (error != null && detail.isNotEmpty()) Text(detail.take(300), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            when (phase) {
                Phase.RECORDING -> TextButton({ finish(Phase.TRANSCRIBING) }) { Text(stringResource(R.string.voice_stop)) }
                Phase.RECORDED -> TextButton({ phase = Phase.TRANSCRIBING }) { Text(stringResource(R.string.voice_transcribe)) }
                Phase.FAILED -> TextButton(::discard) { Text(stringResource(R.string.close)) }
                Phase.PREPARING, Phase.TRANSCRIBING -> {}
            }
        },
        dismissButton = {
            when (phase) {
                Phase.PREPARING -> TextButton(::discard) { Text(stringResource(R.string.cancel)) }
                Phase.RECORDING, Phase.RECORDED -> TextButton(::discard) { Text(stringResource(R.string.voice_discard)) }
                Phase.TRANSCRIBING -> TextButton({ phase = Phase.RECORDED }) { Text(stringResource(R.string.voice_interrupt)) }
                Phase.FAILED -> {}
            }
        },
    )
}
