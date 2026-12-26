package app.remoteplayer.storage

/** 缓存目录的名字。私密库的单独放，锁上时好整个删掉 */
object CacheDirs {
    const val PRIVATE_IMAGES = "private-images"
    /** 私密的本机库生成的缩略图、平移后的字幕副本 */
    const val PRIVATE_LOCAL = "private-local"
    /** 不在家时的播放缓存 */
    const val STREAM = "stream"
}
