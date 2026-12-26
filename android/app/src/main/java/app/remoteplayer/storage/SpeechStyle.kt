package app.remoteplayer.storage

import kotlinx.serialization.Serializable

/** 听书的设置，所有书共用 */
@Serializable
data class SpeechStyle(
    val speed: Float = 1f,
    /** 声音的名字；空的用系统设的 */
    val voice: String = "",
)
