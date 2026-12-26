package app.remoteplayer

import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.RecordRules
import app.remoteplayer.data.Root
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 能不能记，两端同一套：总开关、私密库、各端认不认得这个文件 */
class RecordRulesTest {
    private var state = PrivateState(mapOf("lib-p" to ""), hasPin = true)
    private var video = true
    private var music = true
    private val normal = Root.of("lib-a")
    private val private = Root.of("lib-p")
    private val other = Root.of("lib-x")
    private val rules = RecordRules({ state }, { if (it) music else video }, remembers = { it != other })

    /** 看过、看到哪、看图、听过、听到哪、两台设备同步、下次恢复的队列 */
    private fun answers(root: Root) = with(rules) {
        listOf(
            keepsRecent(root, "a", music = false), keepsProgress(root, "a"), keepsReading(root, "a"),
            keepsRecent(root, "a", music = true), keepsListening(root, "a"), syncsProgress(root, "a"), queueable(root, "a"),
        )
    }

    @Test fun normalFilesFollowTheSwitches() {
        assertTrue(answers(normal).all { it })
        video = false
        assertEquals(listOf(false, false, false, true, true, false, true), answers(normal))
        video = true; music = false
        assertEquals(listOf(true, true, true, false, false, true, false), answers(normal))
    }

    @Test fun privateStaysOnThisDevice() {
        assertTrue(answers(private).none { it })
        state = state.copy(allowed = PrivateAllow.entries.toSet(), unlocked = true)
        assertEquals("放开了也不和另一台设备同步，也不进下次恢复的队列", listOf(true, true, true, true, true, false, false), answers(private))
    }

    @Test fun unknownFilesLeaveNothing() = assertTrue(answers(other).none { it })
}
