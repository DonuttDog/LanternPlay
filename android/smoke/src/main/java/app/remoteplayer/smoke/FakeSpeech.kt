package app.remoteplayer.smoke

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import kotlin.math.PI
import kotlin.math.sin

/** 假的语音引擎：什么字都念成一段音，每个字 0.1 秒 */
class FakeSpeech : TextToSpeechService() {
    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?) =
        if (lang in setOf("zho", "eng")) TextToSpeech.LANG_COUNTRY_AVAILABLE else TextToSpeech.LANG_NOT_SUPPORTED

    override fun onGetLanguage() = arrayOf("zho", "CHN", "")
    override fun onLoadLanguage(lang: String?, country: String?, variant: String?) = onIsLanguageAvailable(lang, country, variant)
    override fun onStop() {}

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        callback.start(RATE, AudioFormat.ENCODING_PCM_16BIT, 1)
        val samples = RATE / 10 * request.charSequenceText.length.coerceAtLeast(3)
        val pcm = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val v = (sin(2 * PI * 440 * i / RATE) * 6000).toInt()
            pcm[i * 2] = v.toByte()
            pcm[i * 2 + 1] = (v shr 8).toByte()
        }
        for (at in pcm.indices step callback.maxBufferSize) callback.audioAvailable(pcm, at, minOf(callback.maxBufferSize, pcm.size - at))
        callback.done()
    }

    private companion object { const val RATE = 16000 }
}
