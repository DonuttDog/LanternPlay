package app.remoteplayer.data

/** 私密设置存在哪，由各端的 Privacy 实现。只管存，后面该清什么由 [PrivateActions] 接着做，别处不要直接调用 */
interface PrivateSettings {
    val now: PrivateState
    /** [path] 是库的文件夹；手机上不知道，不用 */
    fun savePrivate(id: String, path: String, on: Boolean)
    fun saveAllowed(what: PrivateAllow, on: Boolean)
    /** 删掉密码，所有库都不再私密 */
    fun saveOff()
}

/** 私密设置变了以后，两端做法不同的部分 */
interface PrivateHost {
    /** 要清这个库的记录了：正在放的不停，但这一次不再记，免得清完又写回来 */
    fun stopRecording(id: String)
    /** 设为私密（[private]）或取消以后，图片还留在另一份缓存里，要清掉 */
    fun dropPictures(private: Boolean) {}
    /** 哪些库私密变了，重新存一遍播放队列：私密的不能存 */
    fun saveQueue(private: Boolean)
    /** 要移除这个库了：停下还在用它的，免得删完记录又写回来 */
    fun leave(id: String)
}

/**
 * 会改变「什么是私密的」的操作，都从这里走：先存设置，再把记录、图片、队列按固定的顺序处理完。
 * 界面只调一个函数，不用记住后面还有哪几步。判断见 [PrivateState]。
 */
class PrivateActions(private val settings: PrivateSettings, private val records: HistoryStore, private val host: PrivateHost) {
    /** 设为私密。[clear]：顺便清掉看过什么、看到哪；收藏、书签和手动加进书架的是用户自己加的，留着 */
    fun setPrivate(id: String, path: String, clear: Boolean) {
        settings.savePrivate(id, path, true)
        records.movePrivateOut()
        if (clear) { host.stopRecording(id); records.clearHistoryOf(id) }
        host.dropPictures(true)
        host.saveQueue(true)
    }

    /** 取消私密：私密页里它的「最近」清掉，不带到首页去 */
    fun setNormal(id: String) {
        settings.savePrivate(id, "", false)
        records.shelf.clearHistory { root, _ -> root == id }
        host.dropPictures(false)
        host.saveQueue(false)
    }

    /** 放开或收紧一项。关掉「最近」时清掉已有的列表；关掉「记住进度」时，[clearProgress] 说要不要清掉已有的 */
    fun setAllowed(what: PrivateAllow, on: Boolean, clearProgress: Boolean = false) {
        settings.saveAllowed(what, on)
        when (what) {
            PrivateAllow.HISTORY -> if (on) records.movePrivateOut() else settings.now.eachLibrary(records::clearRecentsOf)
            PrivateAllow.PROGRESS -> if (!on && clearProgress) settings.now.eachLibrary(records::clearProgressOf)
            else -> {}
        }
    }

    /** 清除所有私密库看过什么、看到哪；收藏、书签和手动加进书架的留着 */
    fun clearRecords() {
        settings.now.eachLibrary { host.stopRecording(it); records.clearHistoryOf(it) }
        records.shelf.clearHistory()
    }

    /** 不再使用私密功能：私密页自己的记录没有地方显示了，删掉 */
    fun turnOff() {
        settings.saveOff()
        records.shelf.clearAll()
        host.dropPictures(false)
        host.saveQueue(false)
    }

    /** 移除一个媒体库：它的所有记录都删掉，也不再是私密库。记录删完才取消私密，中途不会露出来 */
    fun removeLibrary(id: String) {
        host.leave(id)
        records.forget(id)
        if (settings.now.isPrivateLibrary(id)) setNormal(id)
    }
}
