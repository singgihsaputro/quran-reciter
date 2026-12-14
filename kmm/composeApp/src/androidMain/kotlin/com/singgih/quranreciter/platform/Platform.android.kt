package com.singgih.quranreciter.platform

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.singgih.quranreciter.recite.Failure
import com.singgih.quranreciter.recite.ListenState
import java.time.LocalDate
import java.util.Locale

internal object AndroidAppContext {
    lateinit var appContext: Context
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
    }
}

private class AndroidKeyValueStore(context: Context, name: String) : KeyValueStore {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)

    override fun putInt(key: String, value: Int) {
        prefs.edit { putInt(key, value) }
    }

    override fun getBoolean(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit { putBoolean(key, value) }
    }

    override fun allInts(): Map<String, Int> = buildMap {
        prefs.all.forEach { (k, v) -> if (v is Int) put(k, v) }
    }
}

actual fun createKeyValueStore(name: String): KeyValueStore =
    AndroidKeyValueStore(AndroidAppContext.appContext, name)

actual fun currentEpochDay(): Long = LocalDate.now().toEpochDay()

actual fun isDefaultLocaleIndonesian(): Boolean =
    Locale.getDefault().language in setOf("in", "id")

private class AndroidQariPlayer : QariPlayer {
    private var player: MediaPlayer? = null

    override var playing by mutableStateOf<String?>(null)
        private set

    override var failed by mutableStateOf(false)
        private set

    override fun play(url: String) {
        stop()
        failed = false
        playing = url
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setOnPreparedListener { it.start() }
                setOnCompletionListener { stop() }
                setOnErrorListener { _, _, _ -> stop(); failed = true; true }
                setDataSource(url)
                prepareAsync()
            }
        }.getOrElse { playing = null; failed = true; null }
    }

    override fun stop() {
        player?.release()
        player = null
        playing = null
    }
}

actual fun createQariPlayer(): QariPlayer = AndroidQariPlayer()

private class AndroidNarrator(context: Context) : Narrator {
    private val main = ContextCompat.getMainExecutor(context)
    private lateinit var tts: TextToSpeech
    private var last = -1

    override var ready by mutableStateOf<Boolean?>(null)
        private set

    override var reading by mutableStateOf<Int?>(null)
        private set

    override var finished by mutableIntStateOf(0)
        private set

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready == true) tts.setSpeechRate(0.9f)
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = main.execute { reading = id.toInt() }
            override fun onDone(id: String) = main.execute {
                if (id.toInt() == last) {
                    reading = null
                    finished++
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String) = main.execute { reading = null }
        })
    }

    override fun speaks(languageTag: String): Boolean =
        ready == true && tts.isLanguageAvailable(Locale.forLanguageTag(languageTag)) >= TextToSpeech.LANG_AVAILABLE

    override fun read(parts: List<String>, languageTag: String, from: Int) {
        if (!speaks(languageTag)) return
        tts.stop()
        tts.setLanguage(Locale.forLanguageTag(languageTag))
        last = parts.lastIndex
        for (i in from..parts.lastIndex) {
            tts.speak(parts[i], TextToSpeech.QUEUE_ADD, null, "$i")
        }
    }

    override fun stop() {
        tts.stop()
        reading = null
    }

    override fun shutdown() = tts.shutdown()
}

actual fun createNarrator(): Narrator = AndroidNarrator(AndroidAppContext.appContext)

private class AndroidSpeechController(private val context: Context) : SpeechController {
    private companion object {
        const val TAG = "Recite"
        const val UNSTABLE_TEXT = "android.speech.extra.UNSTABLE_TEXT"
    }

    private var recognizer: SpeechRecognizer? = null
    private var activeSession = 0

    override val available: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(context)

    private fun preferredService(): ComponentName? {
        val intent = Intent(RecognitionService.SERVICE_INTERFACE)
        val services = context.packageManager.queryIntentServices(intent, 0)
        val best = services.firstOrNull {
            it.serviceInfo.packageName == "com.google.android.googlequicksearchbox"
        } ?: return null
        return ComponentName(best.serviceInfo.packageName, best.serviceInfo.name)
    }

    override fun start(
        expectedHints: List<String>,
        onPartial: (String) -> Unit,
        onState: (ListenState) -> Unit,
    ) {
        if (!available) {
            onState(ListenState.Failed(Failure.NO_RECOGNISER))
            return
        }
        stop()
        val mySession = activeSession
        var lastPartial = ""
        val service = preferredService()
        Log.i(TAG, "using recogniser: ${service?.flattenToShortString() ?: "system default"}")

        recognizer = (
            if (service != null) SpeechRecognizer.createSpeechRecognizer(context, service)
            else SpeechRecognizer.createSpeechRecognizer(context)
        ).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (mySession == activeSession) onState(ListenState.Listening)
                }

                override fun onRmsChanged(rmsdB: Float) {
                    if (mySession == activeSession) onState(ListenState.Hearing(rmsdB))
                }

                override fun onResults(results: Bundle) {
                    if (mySession != activeSession) return
                    val matches = results
                        .getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()
                    val best = matches.firstOrNull().orEmpty().ifBlank { lastPartial }
                    val alternatives = if (matches.size > 1) matches.drop(1) else emptyList()
                    Log.i(TAG, "heard: \"$best\" (+${alternatives.size} alt)")
                    onState(ListenState.Done(best, alternatives))
                }

                override fun onError(error: Int) {
                    if (mySession != activeSession) return
                    val reason = describe(error)
                    Log.w(TAG, "recognition error $error: $reason")
                    if ((reason == Failure.NO_MATCH || reason == Failure.NO_SPEECH) && lastPartial.isNotBlank()) {
                        onState(ListenState.Done(lastPartial))
                    } else {
                        onState(ListenState.Failed(reason))
                    }
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onEndOfSpeech() = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onPartialResults(partialResults: Bundle?) {
                    if (mySession != activeSession || partialResults == null) return
                    val stable = partialResults
                        .getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    val unstable = partialResults
                        .getStringArrayList(UNSTABLE_TEXT)
                        ?.firstOrNull()
                        .orEmpty()
                    val combined = "$stable $unstable".trim()
                    if (combined.isNotEmpty()) {
                        lastPartial = combined
                        onPartial(combined)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SA")
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 3000L)
                }
            )
        }
    }

    override fun stop() {
        activeSession++
        recognizer?.destroy()
        recognizer = null
    }

    private fun describe(error: Int) = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> Failure.MICROPHONE
        SpeechRecognizer.ERROR_NO_MATCH -> Failure.NO_MATCH
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Failure.NO_SPEECH
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Failure.PERMISSION
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> Failure.NETWORK
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> Failure.NO_ARABIC
        else -> Failure.OTHER
    }
}

actual fun createSpeechController(): SpeechController = AndroidSpeechController(AndroidAppContext.appContext)

@Composable
actual fun rememberMicPermissionState(): MicPermissionState {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
    }
    return remember(granted, launcher) {
        MicPermissionState(
            granted = granted,
            request = { launcher.launch(Manifest.permission.RECORD_AUDIO) },
        )
    }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}
