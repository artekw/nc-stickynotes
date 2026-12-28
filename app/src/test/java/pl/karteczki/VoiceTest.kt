package pl.karteczki

import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse.CompletedResponse
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse.ErrorResponse
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse.FinalTextResponse
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse.PartialTextResponse
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Locale

class VoiceTest {
    private fun final(text: String) = FinalTextResponse(text, emptyList())

    @Test fun `fragmenty lacza sie w jeden tekst`() = runBlocking {
        val seen = mutableListOf<String>()
        val text = flowOf(PartialTextResponse("kup"), final("Kup mleko. "), final(""), PartialTextResponse("i"), final("I chleb."), CompletedResponse).transcript { seen += it }
        assertEquals("Kup mleko.\nI chleb.", text)
        assertEquals("kup", seen.first())
    }

    @Test fun `blad nie udaje pustego wyniku`() {
        assertThrows(GenAiException::class.java) { runBlocking { flowOf(final("Kup"), ErrorResponse(GenAiException("x", null, 9))).transcript() } }
    }

    @Test fun `tekst trafia na koniec notatki`() {
        assertEquals("b", appendText(" ", "b"))
        assertEquals("a\n\nb", appendText("a\n", "b"))
        assertEquals("pl-PL", speechLocale(Locale.forLanguageTag("pl")).toLanguageTag())
    }
}
