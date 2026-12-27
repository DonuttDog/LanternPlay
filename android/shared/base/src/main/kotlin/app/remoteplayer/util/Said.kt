package app.remoteplayer.util

import java.io.IOException

/**
 * [message] 是写给用户看的，可以直接显示。
 * 别的异常（系统、网络库抛的）只对查问题有用，界面上换成笼统的说法。不能靠文字里有没有汉字来分：界面不只有中文。
 */
interface Said {
    val message: String?
    /** 这一次的 [message] 能不能直接显示 */
    val said: Boolean get() = true
}

/** 读写、联网时出的错，原因已经写成用户看得懂的话 */
open class SaidException(message: String) : IOException(message), Said
