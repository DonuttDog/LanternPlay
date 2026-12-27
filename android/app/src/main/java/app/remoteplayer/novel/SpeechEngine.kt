package app.remoteplayer.novel

import app.remoteplayer.i18n.*
import app.remoteplayer.text.wordsLocale
import app.remoteplayer.util.Said
import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 念不下去了；[message] 直接给用户看 */
class SpeechProblem(message: String) : Exception(message), Said

/** 手机上能选的一个声音 */
data class SpeechVoice(val id: String, val label: String)

/**
 * 手机自带的语音引擎，只用来把一句话合成到文件里，播放交给 [NovelSpeech]。
 *
 * 不让引擎自己出声：它没有暂停，有的引擎声音还没放完就报念完了，切后台时还可能断开（Legado、Readium 都为此绕了很多弯）。
 * 合成到文件是系统提供的，对引擎来说和直接念没有区别，每个引擎都支持。
 */
internal class SpeechEngine(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var count = 0
    /** 正在合成的句子；完成时给出错误码，0 是成功 */
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Int>>()
    private var voice = ""
    private var chinese = false

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {}
        override fun onDone(id: String?) { finish(id, 0) }
        override fun onStop(id: String?, interrupted: Boolean) { finish(id, TextToSpeech.ERROR) }
        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) { finish(id, TextToSpeech.ERROR) }
        override fun onError(id: String?, code: Int) { finish(id, code) }
    }
    private fun finish(id: String?, code: Int) { waiting[id ?: return]?.complete(code) }

    /** 接上引擎并选好声音。[voice] 为空时用系统设的；[chinese] 是书里大半是汉字 */
    suspend fun open(voice: String, chinese: Boolean) {
        if (tts != null && this.voice == voice && this.chinese == chinese) return
        close()
        this.voice = voice
        this.chinese = chinese
        val ready = CompletableDeferred<Int>()
        val t = TextToSpeech(context) { ready.complete(it) }
        var done = false
        try {
            if (withTimeoutOrNull(CONNECT_MS) { ready.await() } != TextToSpeech.SUCCESS) throw SpeechProblem(tr(MR.strings.this_phone_has_no_usable_speech_engine))
            withContext(Dispatchers.IO) { pick(t) }
            t.setOnUtteranceProgressListener(listener)
            tts = t
            done = true
        } finally {
            if (!done) t.shutdown()
        }
    }

    private fun pick(t: TextToSpeech) {
        // 有的引擎列不出声音，或者直接抛异常
        val mine = voice.takeIf { it.isNotEmpty() }?.let { id -> runCatching { t.voices }.getOrNull()?.firstOrNull { it.name == id } }
        if (mine != null && t.setVoice(mine) == TextToSpeech.SUCCESS) return
        if (!chinese) return
        // 系统设的声音能念中文就不动它；问不出来是什么语言时也只试着换，换不了照样念
        val now = runCatching { t.voice }.getOrNull()?.locale
        if (now != null && now.language in CHINESE) return
        if (t.setLanguage(Locale.CHINA) < TextToSpeech.LANG_AVAILABLE && now != null)
            throw SpeechProblem(tr(MR.strings.the_speech_engine_has_no_chinese_voice))
    }

    /** 能选的中文、英文声音；没下载的不列 */
    suspend fun voices(): List<SpeechVoice> = withContext(Dispatchers.IO) {
        val t = tts ?: return@withContext emptyList()
        runCatching { t.voices }.getOrNull().orEmpty()
            .filter { it.locale.language in CHINESE || it.locale.language in ENGLISH }
            .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            .groupBy { it.locale }.entries
            .sortedWith(compareBy({ it.key.language !in CHINESE }, { it.key.toString() }))
            .flatMap { (where, list) ->
                val name = where.getDisplayName(wordsLocale())
                list.sortedWith(compareBy<Voice>({ it.isNetworkConnectionRequired }, { -it.quality }, { it.name })).mapIndexed { i, v ->
                    val title = if (list.size > 1) "$name ${i + 1}" else name
                    SpeechVoice(v.name, if (v.isNetworkConnectionRequired) tr(MR.strings.online, title) else title)
                }
            }
    }

    /** 把 [text] 念到 [to] 里。引擎断开了会重连再试一次；没有声音（引擎不认得这些字）时返回 false */
    suspend fun say(text: String, to: File): Boolean {
        for (last in listOf(false, true)) {
            open(voice, chinese)
            val code = trySay(text, to)
            if (code == 0) return to.length() > WAV_HEADER
            to.delete()
            close()
            if (last) throw SpeechProblem(
                when (code) {
                    TextToSpeech.ERROR_NETWORK, TextToSpeech.ERROR_NETWORK_TIMEOUT -> tr(MR.strings.this_voice_needs_the_internet_which)
                    TextToSpeech.ERROR_NOT_INSTALLED_YET -> tr(MR.strings.this_voice_hasnt_finished_downloading)
                    TIMEOUT -> tr(MR.strings.the_speech_engine_isnt_responding)
                    else -> tr(MR.strings.the_speech_engine_ran_into_an_error)
                },
            )
        }
        return false
    }

    private suspend fun trySay(text: String, to: File): Int {
        val t = tts ?: return TextToSpeech.ERROR
        val id = "novel-${++count}"
        val done = CompletableDeferred<Int>()
        waiting[id] = done
        var finished = false
        try {
            val sent = withContext(Dispatchers.IO) { t.synthesizeToFile(text, Bundle(), to, id) }
            val code = if (sent != TextToSpeech.SUCCESS) TextToSpeech.ERROR else withTimeoutOrNull(SAY_MS) { done.await() } ?: TIMEOUT
            finished = true
            return code
        } finally {
            waiting.remove(id)
            // 被取消了：别让引擎接着合成没人要的
            if (!finished) runCatching { t.stop() }
        }
    }

    fun close() {
        tts?.runCatching { stop(); shutdown() }
        tts = null
    }

    private companion object {
        /** 各家引擎的写法不一样：两个字母的、三个字母的都有 */
        val CHINESE = setOf("zh", "zho", "chi", "cmn", "yue")
        val ENGLISH = setOf("en", "eng")
        const val CONNECT_MS = 15_000L
        const val SAY_MS = 30_000L
        const val TIMEOUT = -1000
        /** 只有文件头、没有声音的 WAV */
        const val WAV_HEADER = 44L
    }
}
