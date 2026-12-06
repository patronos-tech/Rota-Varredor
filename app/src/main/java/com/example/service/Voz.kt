package com.example.service

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Fala as instruções em português, para o varredor não precisar olhar o celular. */
class Voz(context: Context) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var pronto = false
    private val pendentes = mutableListOf<String>()
    var ligada = true

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val t = tts ?: return
        val r = t.setLanguage(Locale.forLanguageTag("pt-BR"))
        pronto = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        t.setSpeechRate(0.95f)
        if (pronto) {
            pendentes.lastOrNull()?.let { falar(it) }
            pendentes.clear()
        }
    }

    fun falar(texto: String) {
        if (!ligada) return
        val t = tts ?: return
        if (!pronto) {
            pendentes.add(texto)
            return
        }
        t.speak(texto, TextToSpeech.QUEUE_FLUSH, null, "rv-" + System.nanoTime())
    }

    fun encerrar() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
