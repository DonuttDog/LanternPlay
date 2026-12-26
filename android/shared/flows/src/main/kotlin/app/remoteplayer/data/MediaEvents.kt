package app.remoteplayer.data

import app.remoteplayer.util.Format

/** 打开了、放完了以后，各端自己另外要做的 */
interface MediaEventsHost {
    /** 记进「最近看过」「最近听过」。歌曲记文件夹还是记这一首、怎么存，各端不同 */
    fun addRecent(root: Root, path: String, name: String, type: MediaType)
    /** 视频放起来了，或看完了（[done]）。手机上追剧据此备好后面几集 */
    fun videoPlayed(root: Root, path: String, done: Boolean) {}
}

/**
 * 「打开了」「放完了」都告诉这里，由它决定记到哪些地方：最近、私密页的最近、「新加的」、下一集、追剧。
 * 播放器和看图、看小说的页面只管通知。要多记一样时改这里。能不能记仍由 [RecordRules] 说了算。
 */
class MediaEvents(
    private val records: HistoryStore, private val rules: RecordRules, private val next: NextEpisode, private val host: MediaEventsHost,
    /** 不再是「新加的」了，见 [FreshFeed.opened] */
    private val notFresh: (Root, String) -> Unit,
) {
    /** 视频或歌曲真的放起来了；只是备好、停在开头的不算 */
    fun started(root: Root, path: String) = notFresh(root, path)

    /** 视频打开成功。放得了才算看过；[record] 为 false：刚清过记录，这一次哪里都不记 */
    fun videoReady(root: Root, path: String, name: String, record: Boolean) {
        if (!record) return
        watched(root, path, name)
        host.videoPlayed(root, path, done = false)
    }

    /** 又点了正在放的视频：也算刚看过 */
    fun watched(root: Root, path: String, name: String) = host.addRecent(root, path, name, MediaType.VIDEO)

    /** 听歌。[path] 是文件夹还是这一首，看各端的「最近听过」记什么 */
    fun heard(root: Root, path: String, name: String) = host.addRecent(root, path, name, MediaType.AUDIO)

    /** 视频看完了：进度过了结尾，或放到了头。放完和接着换下一个会各通知一次 */
    fun videoFinished(root: Root, path: String) {
        host.videoPlayed(root, path, done = true)
        next.finished(root, path)
    }

    /** 翻开了一本小说 */
    fun bookOpened(root: Root, path: String) {
        // 说明之类的小文本不算一本书
        if (!records.novels.isNote(root, path)) toPrivatePage(root, path, Format.nameOf(path), MediaType.BOOK)
        notFresh(root, path)
    }

    /** 看起图来了，先看到的是 [path]。[folder]：看的是这个文件夹里的一组图，记住看到哪张；只有一张的为 null */
    fun pictureOpened(root: Root, path: String?, folder: String?) {
        if (path != null) notFresh(root, path)
        if (folder != null) toPrivatePage(root, folder, Format.nameOf(folder).ifEmpty { root.title }, MediaType.IMAGE)
    }

    /** 小说和图片：私密库的记进私密页的「最近」。普通库的不记，首页的「继续」按看到哪列 */
    private fun toPrivatePage(root: Root, path: String, name: String, type: MediaType) {
        if (rules.isPrivate(root.key, "") && rules.keepsRecent(root, path, music = false)) records.shelf.addRecent(root, path, name, type)
    }
}
