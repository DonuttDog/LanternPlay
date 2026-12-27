package app.remoteplayer.playback

import app.remoteplayer.text.*
import app.remoteplayer.util.Shuffle
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
enum class Repeat(private val say: Say) {
    OFF(Say.PLAY_IN_ORDER), ALL(Say.REPEAT_ALL), ONE(Say.REPEAT_ONE);

    val title get() = say(say)
}

/** 不是某一个文件夹的队列。原样存进记录，所以是个记号，不能改、不能跟着语言变 */
const val MIXED_QUEUE = "播放队列"

/**
 * 播放队列（不可变）：视频和歌曲都在同一个队列里。手机和电脑用同一套规则。
 * [items] 是界面上看到的顺序；[order] 是播放顺序（items 下标的排列），顺序播放时就是 0..n-1，随机时是打乱的；
 * [pos] 是当前这个在 [order] 里的位置。
 * [edited]：用户自己排过（加过、移过、删过）。换成别的列表时，只有排过的才值得给「撤销」。
 */
@Serializable
data class PlayQueue<T>(
    val items: List<T> = emptyList(),
    val order: List<Int> = items.indices.toList(),
    val pos: Int = 0,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.OFF,
    val edited: Boolean = false,
) {
    /** 正在播放的是 items 里的第几个；空队列为 -1 */
    val index: Int get() = order.getOrElse(pos) { -1 }
    val current: T? get() = items.getOrNull(index)
    val isEmpty: Boolean get() = items.isEmpty()
    val size: Int get() = items.size

    /** 按播放顺序排好的列表 */
    val inOrder: List<T> get() = order.map { items[it] }

    /** 这一个放完之后：单个循环停在原地；放到头时列表循环就回到开头（随机则重新洗牌），否则返回 null（该停了） */
    fun afterEnd(random: Random = Random.Default): PlayQueue<T>? = when {
        isEmpty -> null
        repeat == Repeat.ONE -> this
        pos < order.lastIndex -> copy(pos = pos + 1)
        repeat == Repeat.ALL -> wrap(random)
        else -> null
    }

    /** 用户按了下一个：到头就回到开头 */
    fun next(random: Random = Random.Default): PlayQueue<T> = when {
        isEmpty -> this
        pos < order.lastIndex -> copy(pos = pos + 1)
        else -> wrap(random)
    }

    /** 用户按了上一个：往前找第一个 [ok] 的；前面没有了（正在放第一个）为 null，从头放当前这个，不绕到最后 */
    fun previous(ok: (T) -> Boolean = { true }): PlayQueue<T>? =
        (pos - 1 downTo 0).firstOrNull { ok(items[order[it]]) }?.let { copy(pos = it) }

    private fun wrap(random: Random) =
        if (shuffle) copy(order = Shuffle.order(size, avoidFirst = order.lastOrNull(), random = random), pos = 0) else copy(pos = 0)

    fun jumpTo(i: Int): PlayQueue<T> = order.indexOf(i).let { if (it < 0) this else copy(pos = it) }

    /** 从当前这个往后找第一个符合条件的（不绕回开头，除非循环）；没有则为 null */
    fun skipTo(match: (T) -> Boolean): PlayQueue<T>? {
        var q: PlayQueue<T> = this
        repeat(size) {
            if (q.current?.let(match) == true) return q
            q = q.copy(repeat = if (repeat == Repeat.ONE) Repeat.ALL else repeat).afterEnd()?.copy(repeat = repeat) ?: return null
        }
        return null
    }

    /** 插到当前这个的后面（[next]）或排到最后 */
    fun add(new: List<T>, next: Boolean): PlayQueue<T> {
        if (new.isEmpty()) return this
        if (isEmpty) return of(new, 0, shuffle, repeat).copy(edited = true)
        val at = if (next) index + 1 else size
        val shifted = order.map { if (it >= at) it + new.size else it }
        val i = if (next) pos + 1 else shifted.size
        return copy(items = items.take(at) + new + items.drop(at), order = shifted.take(i) + (at until at + new.size) + shifted.drop(i), edited = true)
    }

    /** 删掉第 [i] 个。删的是当前这个时，接着的就是原来的下一个 */
    fun remove(i: Int): PlayQueue<T> {
        val p = order.indexOf(i)
        if (p < 0) return this
        val o = order.filter { it != i }.map { if (it > i) it - 1 else it }
        val np = if (p < pos) pos - 1 else pos
        return copy(items = items.filterIndexed { k, _ -> k != i }, order = o, pos = if (np > o.lastIndex) 0 else np, edited = true)
    }

    /**
     * 撤销「从 [old] 里移出第 [i] 个」，现在这个队列是移出之后的，这期间可能换过歌。正在放的不变。
     * 列表又被改过时放不回原位，排到最后
     */
    fun putBack(old: PlayQueue<T>, i: Int): PlayQueue<T> {
        val gone = old.items.getOrNull(i) ?: return this
        if (items != old.items.filterIndexed { k, _ -> k != i } || shuffle != old.shuffle) return add(listOf(gone), next = false)
        return old.jumpTo(if (index >= i) index + 1 else index).copy(repeat = repeat)
    }

    /** 只留下符合条件的。正在放的被去掉时，接着的是它后面第一个留下的 */
    fun filter(keep: (T) -> Boolean): PlayQueue<T> {
        if (items.all(keep)) return this
        val map = IntArray(size) { -1 }
        var n = 0
        items.forEachIndexed { i, t -> if (keep(t)) map[i] = n++ }
        val np = order.take(pos).count { map[it] >= 0 }
        val o = order.map { map[it] }.filter { it >= 0 }
        return copy(items = items.filter(keep), order = o, pos = if (np > o.lastIndex) 0 else np)
    }

    /** 换成 [after] 的话，哪些会被拿掉。[id] 用来认出同一个 */
    fun without(after: PlayQueue<T>, id: (T) -> Any): List<T> = after.items.mapTo(HashSet(), id).let { left -> items.filter { id(it) !in left } }

    /** 拖动排序。随机播放时只改显示顺序，不改已经排好的播放顺序 */
    fun move(from: Int, to: Int): PlayQueue<T> {
        if (from !in items.indices || to !in items.indices || from == to) return this
        fun map(x: Int) = when {
            x == from -> to
            from < to && x in (from + 1)..to -> x - 1
            to < from && x in to until from -> x + 1
            else -> x
        }
        val list = items.toMutableList().apply { add(to, removeAt(from)) }
        return if (shuffle) copy(items = list, order = order.map(::map), edited = true) else copy(items = list, order = list.indices.toList(), pos = map(index), edited = true)
    }

    /** 开关随机：正在放的不变，只重排其余的 */
    fun withShuffle(on: Boolean, random: Random = Random.Default): PlayQueue<T> = when {
        on == shuffle -> this
        isEmpty -> copy(shuffle = on)
        on -> copy(shuffle = true, order = Shuffle.order(size, first = index, random = random), pos = 0)
        else -> copy(shuffle = false, order = items.indices.toList(), pos = index)
    }

    companion object {
        /** 从第 [start] 个开始播放一份列表；[start] 为 null 时顺序从头、随机则任意一个开始 */
        fun <T> of(items: List<T>, start: Int?, shuffle: Boolean, repeat: Repeat, random: Random = Random.Default): PlayQueue<T> {
            val s = start?.takeIf { it in items.indices }
            return if (shuffle) PlayQueue(items, Shuffle.order(items.size, first = s, random = random), 0, true, repeat)
            else PlayQueue(items, items.indices.toList(), s ?: 0, false, repeat)
        }
    }
}
