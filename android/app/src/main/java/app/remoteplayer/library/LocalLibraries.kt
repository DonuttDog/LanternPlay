package app.remoteplayer.library

import app.remoteplayer.i18n.*
import app.remoteplayer.storage.External
import app.remoteplayer.data.Counted
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.FolderEntry
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Records
import app.remoteplayer.data.Root
import app.remoteplayer.data.SearchResult
import app.remoteplayer.data.SortOrder
import app.remoteplayer.data.only
import app.remoteplayer.download.Offline
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import app.remoteplayer.net.ApiException
import app.remoteplayer.util.MediaExts
import app.remoteplayer.util.NaturalOrder
import app.remoteplayer.util.RandomPick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 手机上的一个媒体库：用系统文件选择器授权的文件夹（SAF 树 URI，授权会持久保存）。 */
@Serializable
data class LocalLibConf(val id: String, val name: String, val tree: String) {
    val root: Root get() = Root(id, name)
}

/** 一个本机库里各类内容的数量 */
data class LocalCounts(override val folders: Int, override val videos: Int, override val songs: Int, override val images: Int, override val books: Int = 0, override val notes: Int = 0) : Counted

@Serializable
data class LocalFolder(val name: String, val path: String, val mtime: Long, val folders: List<String>, val files: List<String>)

@Serializable
data class LocalFile(val entry: FileEntry, val doc: String)

/** 一次扫描的结果；缓存到 filesDir/local-libs/<id>.json，下次打开不用重新扫描。 */
@Serializable
data class LocalIndex(
    val scannedAt: Long = 0,
    val folders: Map<String, LocalFolder> = emptyMap(),
    /** 视频、歌曲、图片都在这里 */
    val files: Map<String, LocalFile> = emptyMap(),
    /** 歌词、字幕等附属文件：相对路径 → 文档 ID */
    val sidecars: Map<String, String> = emptyMap(),
    /** 歌曲的封面图（同名图片，或文件夹封面）：歌曲相对路径 → 文档 ID */
    val covers: Map<String, String> = emptyMap(),
    /** 缓存格式，变了就重新扫描一次 */
    val v: Int = 0,
) {
    /** 文件夹 [path] 和它里面的全部内容 */
    fun under(path: String): LocalIndex {
        fun inside(p: String) = path.isEmpty() || p.startsWith("$path/")
        return LocalIndex(
            scannedAt, folders.filterKeys { it == path || inside(it) }, files.filterKeys(::inside), sidecars.filterKeys(::inside), covers.filterKeys(::inside), v,
        )
    }

    fun counts(): LocalCounts {
        val n = files.values.filterNot { it.entry.isNote }.groupingBy { it.entry.type }.eachCount()
        return LocalCounts((folders.size - 1).coerceAtLeast(0), n[MediaType.VIDEO] ?: 0, n[MediaType.AUDIO] ?: 0, n[MediaType.IMAGE] ?: 0, n[MediaType.BOOK] ?: 0, files.values.count { it.entry.isNote })
    }
}

class LocalLibraries(private val context: Context) {
    companion object {
        private const val FORMAT = 4
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }
    private val confFile = File(context.filesDir, "local-libraries.json")
    private val cacheDir = File(context.filesDir, "local-libs").apply { mkdirs() }

    private val _libs = MutableStateFlow(loadConf())
    val libs: StateFlow<List<LocalLibConf>> = _libs.asStateFlow()

    /** 后台扫描用，不随页面销毁 */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    private val indexes = ConcurrentHashMap<String, LocalIndex>()
    /** 每扫描完一次 +1（首页刷新文件数用） */
    val scans = MutableStateFlow(0)
    private val scanLocks = ConcurrentHashMap<String, Mutex>()

    init {
        _libs.value.forEach { Root.register(it.root) }
        Root.register(External.root)
    }

    private fun loadConf(): List<LocalLibConf> =
        Records.load(confFile) { json.decodeFromString<List<LocalLibConf>>(it) } ?: emptyList()

    private fun saveConf(list: List<LocalLibConf>) {
        _libs.value = list
        Records.save(confFile, json.encodeToString(kotlinx.serialization.builtins.ListSerializer(LocalLibConf.serializer()), list))
    }

    fun conf(id: String): LocalLibConf? = _libs.value.firstOrNull { it.id == id }

    /** 添加文件夹：持久保存读写授权（写用于修改本机歌词） */
    fun add(tree: Uri, name: String): LocalLibConf {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(tree, flags) }
            .onFailure { context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        _libs.value.firstOrNull { it.tree == tree.toString() }?.let { return it }
        val c = LocalLibConf(Root.LOCAL_PREFIX + java.util.UUID.randomUUID().toString().take(8), name, tree.toString())
        Root.register(c.root)
        saveConf(_libs.value + c)
        return c
    }

    fun rename(id: String, name: String) {
        val list = _libs.value.map { if (it.id == id) it.copy(name = name) else it }
        list.firstOrNull { it.id == id }?.let { Root.register(it.root) }
        saveConf(list)
    }

    /** 只是不再管理这个文件夹，不删除任何文件 */
    fun remove(id: String) {
        val c = conf(id) ?: return
        if (_libs.value.none { it.id != id && it.tree == c.tree }) {
            runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(c.tree), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        }
        indexes.remove(id)
        File(cacheDir, "$id.json").delete()
        saveConf(_libs.value.filterNot { it.id == id })
    }

    /** 授权是否还在（用户可能在系统设置里撤销，或文件夹被删除） */
    fun accessible(c: LocalLibConf): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri.toString() == c.tree && it.isReadPermission }

    /** 取索引：内存 → 磁盘缓存 → 扫描。[maxAgeMs] 内的缓存直接用。 */
    suspend fun index(id: String, maxAgeMs: Long = Long.MAX_VALUE): LocalIndex {
        val c = conf(id) ?: throw ApiException(404, tr(MR.strings.this_folder_was_removed_from_the_app))
        indexes[id]?.let { if (System.currentTimeMillis() - it.scannedAt < maxAgeMs) return it }
        val lock = scanLocks.getOrPut(id) { Mutex() }
        return lock.withLock {
            indexes[id]?.let { if (System.currentTimeMillis() - it.scannedAt < maxAgeMs) return@withLock it }
            withContext(Dispatchers.IO) {
                val cached = if (indexes[id] == null) runCatching { json.decodeFromString<LocalIndex>(File(cacheDir, "$id.json").readText()) }.getOrNull()?.takeIf { it.v == FORMAT } else null
                val idx = if (cached != null && System.currentTimeMillis() - cached.scannedAt < maxAgeMs) cached else scan(c, indexes[id] ?: cached)
                indexes[id] = idx
                idx
            }
        }
    }

    /** 首页卡片上的文件数：用已有索引（内存或磁盘缓存），没有就扫描一次；失败返回 null */
    suspend fun stats(id: String): LocalCounts? = runCatching { index(id).counts() }.getOrNull()

    /** [old] 是上次的结果：这次读不出来的文件夹沿用它里面的内容 */
    private fun scan(c: LocalLibConf, old: LocalIndex?): LocalIndex {
        if (!accessible(c)) throw ApiException(403, tr(MR.strings.the_app_no_longer_has_access_to_this))
        val t0 = System.currentTimeMillis()
        val tree = Uri.parse(c.tree)
        val folders = HashMap<String, LocalFolder>()
        val files = HashMap<String, LocalFile>()
        val sidecars = HashMap<String, String>()
        val covers = HashMap<String, String>()
        var failed = 0

        data class Child(val doc: String, val name: String, val dir: Boolean, val mtime: Long, val size: Long)

        /** 读不出来时返回 null，和「里面是空的」分开 */
        fun children(doc: String): List<Child>? {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, doc)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            val out = ArrayList<Child>()
            try {
                (context.contentResolver.query(uri, cols, null, null, null) ?: return null).use { cur ->
                    while (cur.moveToNext()) {
                        out += Child(
                            cur.getString(0), cur.getString(1) ?: continue,
                            cur.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                            if (cur.isNull(3)) 0 else cur.getLong(3), if (cur.isNull(4)) 0 else cur.getLong(4),
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w("RemotePlayer", "读取本机文件夹失败：${e.javaClass.simpleName}")
                return null
            }
            return out
        }

        fun join(dir: String, name: String) = if (dir.isEmpty()) name else "$dir/$name"

        fun walk(doc: String, rel: String, name: String, mtime: Long, depth: Int) {
            val all = children(doc)
            if (all == null) {
                failed++
                val kept = old?.under(rel)
                if (rel.isEmpty() && kept?.folders?.get("") == null) throw ApiException(500, tr(MR.strings.this_folder_cant_be_read_right_now_try))
                folders[rel] = LocalFolder(name, rel, mtime, emptyList(), emptyList())
                if (kept != null) { folders += kept.folders; files += kept.files; sidecars += kept.sidecars; covers += kept.covers }
                return
            }
            val kids = all.filterNot { MediaExts.skip(it.name) }
            val lrc = HashMap<String, String>()
            val subs = ArrayList<String>()
            for (k in kids) if (!k.dir) {
                val ext = MediaExts.ext(k.name)
                if (ext == ".lrc") { lrc[k.name.substringBeforeLast('.').lowercase()] = k.name; sidecars[join(rel, k.name)] = k.doc }
                else if (ext in MediaExts.subs) { subs += k.name; sidecars[join(rel, k.name)] = k.doc }
            }
            val sub = ArrayList<String>()
            val fs = ArrayList<String>()
            // 歌曲旁边的封面图不当成图片列出来
            val songs = kids.filter { !it.dir && MediaExts.typeOf(it.name) == MediaType.AUDIO }.mapTo(HashSet()) { MediaExts.stem(it.name) }
            val art = kids.filter { !it.dir && MediaExts.typeOf(it.name) == MediaType.IMAGE && MediaExts.isCover(it.name, songs) }.associate { MediaExts.stem(it.name) to it.doc }
            val folderArt = MediaExts.FOLDER_COVER_NAMES.firstNotNullOfOrNull { art[it] }
            for (k in kids) {
                val p = join(rel, k.name)
                if (k.dir) {
                    if (depth < 32) { walk(k.doc, p, k.name, k.mtime, depth + 1); sub += p }
                    continue
                }
                val type = MediaExts.typeOf(k.name) ?: continue
                val base = MediaExts.stem(k.name)
                val entry = when (type) {
                    MediaType.AUDIO -> {
                        (art[base] ?: folderArt)?.let { covers[p] = it }
                        FileEntry(k.name, p, k.size, k.mtime, lyrics = lrc[base]?.let { join(rel, it) }, type = type)
                    }
                    MediaType.VIDEO -> FileEntry(k.name, p, k.size, k.mtime, type = type, subs = MediaExts.subsFor(k.name, subs).map { join(rel, it) })
                    MediaType.BOOK -> FileEntry(k.name, p, k.size, k.mtime, type = type)
                    MediaType.IMAGE -> if (base in art) continue else FileEntry(k.name, p, k.size, k.mtime, type = type)
                }
                files[p] = LocalFile(entry, k.doc)
                fs += p
            }
            folders[rel] = LocalFolder(name, rel, mtime, sub, fs)
        }

        walk(DocumentsContract.getTreeDocumentId(tree), "", c.name, 0, 0)
        val idx = LocalIndex(System.currentTimeMillis(), folders, files, sidecars, covers, v = FORMAT)
        runCatching {
            val f = File(cacheDir, "${c.id}.json")
            val tmp = File(f.path + ".tmp")
            tmp.writeText(json.encodeToString(LocalIndex.serializer(), idx))
            tmp.renameTo(f)
        }
        scans.value++
        Log.i("RemotePlayer", "本机库「${c.name}」扫描完成：${files.size} 个文件${if (failed > 0) "，$failed 个文件夹读不出来" else ""}，${System.currentTimeMillis() - t0} ms")
        return idx
    }

    /** 列出文件夹，按文件名排；打开库首页时若缓存超过 2 分钟则重新扫描一次 */
    suspend fun list(root: Root, path: String): Listing {
        val idx = index(root.key, if (path.isEmpty()) 2 * 60_000L else Long.MAX_VALUE)
        val f = idx.folders[path] ?: throw ApiException(404, tr(MR.strings.folder_not_found))
        val folders = f.folders.mapNotNull { idx.folders[it] }.map { folderEntry(idx, it) }
        val files = f.files.mapNotNull { idx.files[it]?.entry }
        val parent = path.substringBeforeLast('/', "")
        val below = withContext(Dispatchers.Default) { RandomPick.below(under(root, path), path) }
        return Listing(root.key, path, if (path.isEmpty()) root.title else f.name, parent, SortOrder().folders(folders), SortOrder().files(files), below = below)
    }

    /** [path] 里面的全部文件，不管多深 */
    suspend fun under(root: Root, path: String): List<FileEntry> {
        val idx = index(root.key)
        return withContext(Dispatchers.Default) { idx.files.values.mapNotNull { f -> f.entry.takeIf { path.isEmpty() || it.path.startsWith("$path/") } } }
    }

    suspend fun search(root: Root, q: String, under: String): SearchResult {
        val idx = index(root.key)
        val needle = q.trim().lowercase()
        if (needle.isEmpty()) return SearchResult(root.key)
        val prefix = if (under.isEmpty()) "" else "$under/"
        val folders = idx.folders.values.filter { it.path.isNotEmpty() && it.path.startsWith(prefix) && it.name.lowercase().contains(needle) }
            .take(300).map { folderEntry(idx, it) }
        val files = idx.files.values.map { it.entry }.filter { it.path.startsWith(prefix) && it.name.lowercase().contains(needle) }
            .sortedWith(compareBy(NaturalOrder) { it.path })
        return SearchResult(root.key, folders.sortedWith(compareBy(NaturalOrder) { it.path }), MediaType.entries.flatMap { files.only(it).take(300) })
    }

    private fun folderEntry(idx: LocalIndex, f: LocalFolder): FolderEntry {
        val (notes, media) = f.files.mapNotNull { idx.files[it]?.entry }.partition { it.isNote }
        val n = media.groupingBy { it.type }.eachCount()
        return FolderEntry(f.name, f.path, f.mtime, f.folders.size, n[MediaType.VIDEO] ?: 0, n[MediaType.AUDIO] ?: 0, n[MediaType.IMAGE] ?: 0, books = n[MediaType.BOOK] ?: 0, notes = notes.size, preview = Offline.previewOf(media))
    }

    /** 文件的 content:// 地址；不在索引里返回 null */
    suspend fun uriOf(root: Root, path: String): Uri? {
        if (External.isExternal(root.key)) return Uri.parse(path)
        val c = conf(root.key) ?: return null
        val idx = index(root.key)
        val doc = idx.files[path]?.doc ?: idx.sidecars[path] ?: return null
        return DocumentsContract.buildDocumentUriUsingTree(Uri.parse(c.tree), doc)
    }

    /** 同步版本：只查内存里的索引（播放器拼地址时用） */
    fun uriOfCached(root: Root, path: String): Uri? {
        if (External.isExternal(root.key)) return Uri.parse(path)
        val c = conf(root.key) ?: return null
        val idx = indexes[root.key] ?: return null
        val doc = idx.files[path]?.doc ?: idx.sidecars[path] ?: return null
        return DocumentsContract.buildDocumentUriUsingTree(Uri.parse(c.tree), doc)
    }

    /** 歌曲旁边的封面图；没有或索引还没读进来时返回 null */
    fun coverOfCached(root: Root, path: String): Uri? {
        val c = conf(root.key) ?: return null
        val doc = indexes[root.key]?.covers?.get(path) ?: return null
        return DocumentsContract.buildDocumentUriUsingTree(Uri.parse(c.tree), doc)
    }

    suspend fun readBytes(root: Root, path: String): ByteArray? = withContext(Dispatchers.IO) {
        val uri = uriOf(root, path) ?: return@withContext null
        runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
    }

    suspend fun writeBytes(root: Root, path: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val uri = uriOf(root, path) ?: throw ApiException(404, tr(MR.strings.file_not_found))
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw ApiException(500, tr(MR.strings.cant_write_here_the_folder_may_be_read))
        out.use { it.write(bytes) }
    }
}
