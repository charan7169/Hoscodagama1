package com.hoscodagama.data.repository

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

private const val VOICE_TAG = "HoscodagamaVoice"

class VoiceAssistantController(context: Context) {
    private val appContext = context.applicationContext

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var activeSpeakCallback: (() -> Unit)? = null

    init {
        try {
            tts = TextToSpeech(appContext) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    tts?.language = Locale.US
                    tts?.setSpeechRate(1.02f)
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                        }

                        override fun onDone(utteranceId: String?) {
                            _isSpeaking.value = false
                            activeSpeakCallback?.invoke()
                            activeSpeakCallback = null
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                            activeSpeakCallback?.invoke()
                            activeSpeakCallback = null
                        }
                    })
                }
            }
        } catch (e: Exception) {
            Log.w(VOICE_TAG, "TextToSpeech init failed", e)
        }
    }

    fun isSpeechRecognitionAvailable(): Boolean {
        val apiAvailable = runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)
        if (apiAvailable) return true
        val services = runCatching {
            appContext.packageManager.queryIntentServices(
                Intent(RecognitionService.SERVICE_INTERFACE),
                PackageManager.MATCH_DEFAULT_ONLY
            )
        }.getOrNull()
        return !services.isNullOrEmpty()
    }

    fun startListening(
        onFinalResult: (String) -> Unit,
        onFailure: (String) -> Unit
    ) {
        _voiceError.value = null
        _partialTranscript.value = ""
        if (!isSpeechRecognitionAvailable()) {
            val msg = "On-device Speech Recognition service unavailable on this device. Type or tap Quick Prompts below."
            _voiceError.value = msg
            onFailure(msg)
            return
        }

        try {
            speechRecognizer?.destroy()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
            speechRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {
                    _isListening.value = true
                }

                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _isListening.value = false
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch speech clearly — please tap Speak again."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected — tap Speak and talk clearly."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Speech recognition network error — please retry."
                        else -> "Voice input error (code $error) — try again or type below."
                    }
                    _voiceError.value = msg
                    onFailure(msg)
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (spoken.isNotBlank()) {
                        _partialTranscript.value = spoken
                        onFinalResult(spoken)
                    } else {
                        val msg = "No spoken words recognized — please try again."
                        _voiceError.value = msg
                        onFailure(msg)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _partialTranscript.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            _isListening.value = true
            recognizer.startListening(intent)
        } catch (e: Exception) {
            _isListening.value = false
            val msg = e.localizedMessage ?: "Unable to start speech recognition."
            _voiceError.value = msg
            onFailure(msg)
        }
    }

    fun stopListening() {
        _isListening.value = false
        runCatching { speechRecognizer?.stopListening() }
    }

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (!ttsReady) {
            onDone?.invoke()
            return
        }
        val cleanText = text
            .replace(Regex("[*#`_]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(1200)
        if (cleanText.isBlank()) {
            onDone?.invoke()
            return
        }
        activeSpeakCallback = onDone
        _isSpeaking.value = true
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "hoscodagama_triage_${System.currentTimeMillis()}")
        }
        tts?.speak(
            cleanText,
            TextToSpeech.QUEUE_FLUSH,
            params,
            "hoscodagama_triage_${System.currentTimeMillis()}"
        )
    }

    fun stopSpeaking() {
        activeSpeakCallback = null
        _isSpeaking.value = false
        runCatching { tts?.stop() }
    }

    fun release() {
        stopListening()
        stopSpeaking()
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        runCatching { tts?.shutdown() }
        tts = null
    }
}
