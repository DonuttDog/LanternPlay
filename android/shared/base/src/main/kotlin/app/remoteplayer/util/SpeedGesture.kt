package app.remoteplayer.util

import kotlin.math.roundToInt

/**
 * 视频“按住倍速”手势的状态机（与界面无关，便于单元测试）。
 *
 * - 按住（长按触发）：从 2× 开始。
 * - 按住时左右移动：每移动 stepPx 换一档，档位 1.5 / 2 / 2.5 / 3 / 5 / 10。
 * - 按住时向上移动超过 lockPx：进入“松手锁定”状态；移回去则取消。
 * - 松手：若处于“松手锁定”状态，保持当前倍速（锁定）；否则恢复 1×（并解除之前的锁定）。
 * - 已锁定时再次按住：重新从 2× 开始走一遍流程。
 */
class SpeedGesture(
    var stepPx: Float,
    var lockPx: Float,
    val speeds: List<Float> = listOf(1.5f, 2f, 2.5f, 3f, 5f, 10f),
    private val baseIndex: Int = 1,
) {
    data class State(
        val active: Boolean,
        val speed: Float,
        val index: Int,
        val lockArmed: Boolean,
        val locked: Boolean,
        /** 本次 move 是否换了档或切换了锁定提示（界面据此振动） */
        val changed: Boolean = false,
    )

    var active = false; private set
    var index = baseIndex; private set
    var lockArmed = false; private set
    var locked = false; private set
    var lockedSpeed = 1f; private set

    val speed: Float get() = speeds[index]

    /** 长按触发。返回应设置的倍速。 */
    fun begin(): State {
        active = true
        index = baseIndex
        lockArmed = false
        return state(changed = true)
    }

    /** dx/dy 为相对按下点的总位移（像素，向右为正，向下为正）。 */
    fun move(dx: Float, dy: Float): State {
        if (!active) return state()
        val steps = (dx / stepPx).toInt() // 向零取整：不够一整档不换
        val newIndex = (baseIndex + steps).coerceIn(0, speeds.lastIndex)
        val newArmed = -dy > lockPx
        val changed = newIndex != index || newArmed != lockArmed
        index = newIndex
        lockArmed = newArmed
        return state(changed)
    }

    /** 松手。返回松手后应设置的倍速（锁定则为当前档，否则 1×）。 */
    fun end(): Float {
        if (!active) return if (locked) lockedSpeed else 1f
        active = false
        return if (lockArmed) {
            locked = true
            lockedSpeed = speed
            lockArmed = false
            lockedSpeed
        } else {
            locked = false
            lockedSpeed = 1f
            1f
        }
    }

    /** 手势被系统打断（如来电），当作未锁定松手。 */
    fun cancel(): Float {
        lockArmed = false
        return end()
    }

    /** 从外部（如点击倍速标签）直接恢复 1×。 */
    fun reset() {
        active = false; lockArmed = false; locked = false; lockedSpeed = 1f; index = baseIndex
    }

    fun state(changed: Boolean = false) = State(active, if (active) speed else if (locked) lockedSpeed else 1f, index, lockArmed, locked, changed)

    companion object {
        fun label(speed: Float): String {
            val n = Math.round(speed * 100)
            return when {
                n % 100 == 0 -> "${n / 100}×"
                n % 10 == 0 -> "${n / 100}.${n / 10 % 10}×"
                else -> "${n / 100}.${(n % 100).toString().padStart(2, '0')}×"
            }
        }
    }
}
