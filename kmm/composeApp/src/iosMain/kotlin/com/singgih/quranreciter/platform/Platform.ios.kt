@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.singgih.quranreciter.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.singgih.quranreciter.recite.Failure
import com.singgih.quranreciter.recite.ListenState
import kotlinx.cinterop.get
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeSpokenAudio
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.AVFAudio.setActive
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemNewErrorLogEntryNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSTimeZone
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.localTimeZone
import platform.Foundation.preferredLanguages
import platform.Foundation.secondsFromGMT
import platform.Foundation.timeIntervalSince1970
import platform.Speech.SFSpeechAudioBufferRecognitionRequest
import platform.Speech.SFSpeechRecognitionTask
import platform.Speech.SFSpeechRecognitionTaskHintDictation
import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatus
import platform.Speech.SFTranscription
import platform.darwin.NSObject
import platform.darwin.NSObjectProtocol
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.math.log10
import kotlin.math.sqrt

private fun onMain(block: () -> Unit) {
    dispatch_async(dispatch_get_main_queue(), block)
}

private class IosKeyValueStore(private val name: String) : KeyValueStore {
    private val defaults = NSUserDefaults.standardUserDefaults
    private val prefix = "$name."

    override fun getInt(key: String, default: Int): Int {
        val full = prefix + key
        return if (defaults.objectForKey(full) != null) defaults.integerForKey(full).toInt() else default
    }

    override fun putInt(key: String, value: Int) {
        defaults.setInteger(value.toLong(), forKey = prefix + key)
    }

    override fun getBoolean(key: String, default: Boolean): Boolean {
        val full = prefix + key
        return if (defaults.objectForKey(full) != null) defaults.boolForKey(full) else default
    }

    override fun putBoolean(key: String, value: Boolean) {
        defaults.setBool(value, forKey = prefix + key)
    }

    override fun allInts(): Map<String, Int> = buildMap {
        val dict = defaults.dictionaryRepresentation()
        for ((k, v) in dict) {
            val key = k as? String ?: continue
            if (key.startsWith(prefix) && v is NSNumber) {
                put(key.removePrefix(prefix), v.intValue)
            }
        }
    }
}

actual fun createKeyValueStore(name: String): KeyValueStore = IosKeyValueStore(name)

actual fun currentEpochDay(): Long {
    val localSeconds = NSDate().timeIntervalSince1970 + NSTimeZone.localTimeZone.secondsFromGMT
    return localSeconds.toLong() / 86_400L
}

actual fun isDefaultLocaleIndonesian(): Boolean {
    val preferred = NSLocale.preferredLanguages.firstOrNull()?.toString()?.lowercase().orEmpty()
    return preferred.startsWith("id") || preferred.startsWith("in")
}

private fun deactivateAudioSession() {
    AVAudioSession.sharedInstance().setActive(
        false,
        withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation,
        error = null,
    )
}

private class IosQariPlayer : QariPlayer {
    private var player: AVPlayer? = null
    private var endObserver: NSObjectProtocol? = null
    private var failObserver: NSObjectProtocol? = null
    private var errorLogObserver: NSObjectProtocol? = null

    override var playing by mutableStateOf<String?>(null)
        private set

    override var failed by mutableStateOf(false)
        private set

    override fun play(url: String) {
        release(deactivateSession = false)
        failed = false
        val nsUrl = NSURL.URLWithString(url)
        if (nsUrl == null) {
            failed = true
            return
        }
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, error = null)
        session.setActive(true, error = null)

        val item = AVPlayerItem.playerItemWithURL(nsUrl)
        val avPlayer = AVPlayer(playerItem = item)
        player = avPlayer
        playing = url

        val center = NSNotificationCenter.defaultCenter
        endObserver = center.addObserverForName(
            name = AVPlayerItemDidPlayToEndTimeNotification,
            `object` = item,
            queue = NSOperationQueue.mainQueue,
        ) {
            stop()
        }
        failObserver = center.addObserverForName(
            name = AVPlayerItemFailedToPlayToEndTimeNotification,
            `object` = item,
            queue = NSOperationQueue.mainQueue,
        ) {
            stop()
            failed = true
        }
        errorLogObserver = center.addObserverForName(
            name = AVPlayerItemNewErrorLogEntryNotification,
            `object` = item,
            queue = NSOperationQueue.mainQueue,
        ) {
            if (item.status == AVPlayerItemStatusFailed) {
                stop()
                failed = true
            }
        }
        avPlayer.play()
    }

    override fun stop() = release(deactivateSession = true)

    private fun release(deactivateSession: Boolean) {
        val wasActive = player != null
        val center = NSNotificationCenter.defaultCenter
        endObserver?.let { center.removeObserver(it) }
        failObserver?.let { center.removeObserver(it) }
        errorLogObserver?.let { center.removeObserver(it) }
        endObserver = null
        failObserver = null
        errorLogObserver = null
        player?.pause()
        player = null
        playing = null
        if (deactivateSession && wasActive) {
            deactivateAudioSession()
        }
    }
}

actual fun createQariPlayer(): QariPlayer = IosQariPlayer()

private class IosNarrator : Narrator {
    private val synthesizer = AVSpeechSynthesizer()
    private val utteranceIndices = mutableMapOf<AVSpeechUtterance, Int>()
    private var last = -1

    override var ready by mutableStateOf<Boolean?>(true)
        private set

    override var reading by mutableStateOf<Int?>(null)
        private set

    override var finished by mutableIntStateOf(0)
        private set

    private val delegate = object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        @kotlinx.cinterop.ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didStartSpeechUtterance: AVSpeechUtterance,
        ) {
            val idx = utteranceIndices[didStartSpeechUtterance] ?: return
            onMain { reading = idx }
        }

        @kotlinx.cinterop.ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didFinishSpeechUtterance: AVSpeechUtterance,
        ) {
            val idx = utteranceIndices.remove(didFinishSpeechUtterance) ?: return
            onMain {
                if (idx == last) {
                    reading = null
                    finished++
                }
            }
        }

        @kotlinx.cinterop.ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didCancelSpeechUtterance: AVSpeechUtterance,
        ) {
            utteranceIndices.remove(didCancelSpeechUtterance)
        }
    }

    init {
        synthesizer.delegate = delegate
    }

    override fun speaks(languageTag: String): Boolean =
        AVSpeechSynthesisVoice.voiceWithLanguage(languageTag) != null

    override fun read(parts: List<String>, languageTag: String, from: Int) {
        val voice = AVSpeechSynthesisVoice.voiceWithLanguage(languageTag) ?: return
        stop()
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, error = null)
        session.setActive(true, error = null)
        last = parts.lastIndex
        for (i in from..parts.lastIndex) {
            val utterance = AVSpeechUtterance(string = parts[i]).apply {
                this.voice = voice
                rate = AVSpeechUtteranceDefaultSpeechRate * 0.9f
            }
            utteranceIndices[utterance] = i
            synthesizer.speakUtterance(utterance)
        }
    }

    override fun stop() {
        synthesizer.stopSpeakingAtBoundary(platform.AVFAudio.AVSpeechBoundary.AVSpeechBoundaryImmediate)
        utteranceIndices.clear()
        reading = null
    }

    override fun shutdown() {
        stop()
        synthesizer.delegate = null
    }
}

actual fun createNarrator(): Narrator = IosNarrator()

private class IosSpeechController : SpeechController {
    private val recognizer = SFSpeechRecognizer(locale = NSLocale(localeIdentifier = "ar-SA"))
    private var audioEngine: AVAudioEngine? = null
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest? = null
    private var recognitionTask: SFSpeechRecognitionTask? = null
    private var activeSession = 0

    override val available: Boolean
        get() = true

    override fun start(
        expectedHints: List<String>,
        onPartial: (String) -> Unit,
        onState: (ListenState) -> Unit,
    ) {
        val rec = recognizer
        if (SFSpeechRecognizer.authorizationStatus() != SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized ||
            AVAudioSession.sharedInstance().recordPermission != AVAudioSessionRecordPermissionGranted
        ) {
            onState(ListenState.Failed(Failure.PERMISSION))
            return
        }
        if (!rec.isAvailable()) {
            onState(ListenState.Failed(Failure.NO_RECOGNISER))
            return
        }

        stop()
        val mySession = activeSession

        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayAndRecord, error = null)
        session.setMode(AVAudioSessionModeSpokenAudio, error = null)
        session.setActive(true, error = null)

        val request = SFSpeechAudioBufferRecognitionRequest().apply {
            shouldReportPartialResults = true
            taskHint = SFSpeechRecognitionTaskHintDictation
            if (expectedHints.isNotEmpty()) {
                contextualStrings = expectedHints
            }
        }
        recognitionRequest = request

        val engine = AVAudioEngine()
        audioEngine = engine

        val inputNode = engine.inputNode
        val recordingFormat = inputNode.outputFormatForBus(0u)
        inputNode.installTapOnBus(0u, bufferSize = 1024u, format = recordingFormat) { buffer, _ ->
            if (buffer != null) {
                request.appendAudioPCMBuffer(buffer)
                val frameLength = buffer.frameLength.toInt()
                val channelData = buffer.floatChannelData?.get(0)
                if (channelData != null && frameLength > 0) {
                    var sum = 0.0
                    for (i in 0 until frameLength) {
                        val s = channelData[i].toDouble()
                        sum += s * s
                    }
                    val rms = sqrt(sum / frameLength)
                    val db = if (rms > 1e-6) (20.0 * log10(rms) + 50.0).coerceIn(0.0, 10.0).toFloat() else 0f
                    onMain { if (mySession == activeSession) onState(ListenState.Hearing(db)) }
                }
            }
        }

        engine.prepare()
        val started = engine.startAndReturnError(null)
        if (!started) {
            stop()
            onState(ListenState.Failed(Failure.MICROPHONE))
            return
        }

        onState(ListenState.Listening)

        var lastPartial = ""
        recognitionTask = rec.recognitionTaskWithRequest(request) { result, error ->
            onMain {
                if (mySession != activeSession) return@onMain
                if (result != null) {
                    val text = result.bestTranscription.formattedString
                    if (result.isFinal()) {
                        val alternatives = result.transcriptions
                            .mapNotNull { (it as? SFTranscription)?.formattedString }
                            .filter { it.isNotBlank() && it != text }
                        stop()
                        onState(ListenState.Done(text, alternatives))
                    } else {
                        lastPartial = text
                        onPartial(text)
                    }
                } else if (error != null) {
                    stop()
                    if (lastPartial.isNotBlank()) onState(ListenState.Done(lastPartial))
                    else onState(ListenState.Failed(Failure.NO_MATCH))
                }
            }
        }
    }

    override fun stop() {
        activeSession++
        audioEngine?.let { engine ->
            engine.stop()
            engine.inputNode.removeTapOnBus(0u)
        }
        audioEngine = null
        recognitionRequest?.endAudio()
        recognitionRequest = null
        recognitionTask?.cancel()
        recognitionTask = null
    }
}

actual fun createSpeechController(): SpeechController = IosSpeechController()

@Composable
actual fun rememberMicPermissionState(): MicPermissionState {
    var granted by remember {
        mutableStateOf(
            AVAudioSession.sharedInstance().recordPermission == AVAudioSessionRecordPermissionGranted &&
                SFSpeechRecognizer.authorizationStatus() == SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized
        )
    }
    return remember(granted) {
        MicPermissionState(
            granted = granted,
            request = {
                AVAudioSession.sharedInstance().requestRecordPermission { micOk ->
                    if (!micOk) {
                        onMain { granted = false }
                        return@requestRecordPermission
                    }
                    SFSpeechRecognizer.requestAuthorization { status ->
                        onMain {
                            granted = status == SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized
                        }
                    }
                }
            },
        )
    }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // iOS uses on-screen back buttons / swipe navigation.
}
