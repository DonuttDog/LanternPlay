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
    /** 马上把记录写进文件，写完才返回 */
    fun saveRecords() {}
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
        if (!settings.now.isPrivateLibrary(id)) return
        // 记录是隔一会儿才写盘的：先写完再取消私密，不然中间 App 被关掉，下次打开时没删成的记录会出现在首页
        host.saveRecords()
        setNormal(id)
    }

    /**
     * 清掉已经不在了的私密库：电脑明确说移除了的，标记和记录一起删。返回剩下那些找不到的，由用户自己决定。
     * 只在刚从电脑拿到 [info] 时调用。电脑没列出来不等于移除了：可能只是没共享给这台手机，清错了会露出来。
     * [here] 是手机上的库；[keeps]：手机上还有它下载的文件，取消私密会让它们出现在「已下载」里，不自动清
     */
    fun clearRemoved(info: ServerInfo, here: Set<String>, keeps: (id: String) -> Boolean): List<String> {
        if (!info.paired || info.outdated) return emptyList()
        val found = here + info.roots.map { it.id }
        val (gone, unsure) = settings.now.eachLibrary { it }.filter { it !in found }.partition { it in info.removed && !keeps(it) }
        gone.forEach(::removeLibrary)
        return unsure
    }
}
