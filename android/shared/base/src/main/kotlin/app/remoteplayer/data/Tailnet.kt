package app.remoteplayer.data

import app.remoteplayer.text.*
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date

/** 内置组网（Tailscale）里的一台设备。字段与服务端 tailnet.Peer 一致。 */
@Serializable
data class TailnetPeer(
    val name: String = "",
    val os: String = "",
    val online: Boolean = false,
    val ips: List<String> = emptyList(),
    val direct: Boolean = false,
    val relay: String = "",
    val app: Boolean = false,
    val pc: Boolean = false,
) {
    /** 「Windows · 直连」「Android · 经新加坡中转」 */
    val detail: String
        get() = buildList {
            Tailnet.osName(os)?.let(::add)
            when {
                direct -> add(say(Say.DIRECT))
                relay.isNotEmpty() -> add(say(Say.RELAYED_VIA, Tailnet.relayName(relay)))
            }
            ips.firstOrNull()?.let(::add)
        }.joinToString(" · ")
}

/** 内置组网状态。字段与服务端 tailnet.Status 一致。 */
@Serializable
data class TailnetStatus(
    val state: String = "off",
    val authUrl: String = "",
    val name: String = "",
    val ips: List<String> = emptyList(),
    val tailnet: String = "",
    val user: String = "",
    val expiry: Long = 0,
    val peers: List<TailnetPeer> = emptyList(),
    val error: String = "",
    val health: List<String> = emptyList(),
) {
    val running get() = state == "running"
}

/** 内置组网的文字：电脑和手机共用，说法保持一致。 */
object Tailnet {
    fun stateText(s: TailnetStatus): String = when (s.state) {
        "off" -> say(Say.OFF)
        "starting" -> say(Say.CONNECTING)
        "resting" -> say(Say.ON_YOUR_HOME_NETWORK_SO_THE_BUILT_IN)
        "login" -> if (s.authUrl.isNotEmpty()) say(Say.SIGN_IN_NEEDED) else say(Say.PREPARING_SIGN_IN)
        "approve" -> say(Say.WAITING_FOR_THE_NETWORK_ADMIN_TO)
        "running" -> listOf(say(Say.CONNECTED), s.user.ifEmpty { s.tailnet }).filter { it.isNotEmpty() }.joinToString(" · ")
        "error" -> say(Say.ERROR, s.error)
        else -> s.state
    }

    /** 登录已过期或快过期了：提示要标红 */
    fun expiring(expiry: Long, nowMs: Long = System.currentTimeMillis()) = expiry > 0 && (expiry * 1000 - nowMs) / 86_400_000 <= 14

    /** 登录到期提示；不过期或已登出时为 null */
    fun expiryText(expiry: Long, nowMs: Long = System.currentTimeMillis()): String? {
        if (expiry <= 0) return null
        val days = (expiry * 1000 - nowMs) / 86_400_000
        val date = SimpleDateFormat("yyyy-MM-dd").format(Date(expiry * 1000))
        return when {
            days < 0 -> say(Say.SIGN_IN_EXPIRED_PLEASE_SIGN_IN_AGAIN)
            days <= 14 -> sayN(SayN.SIGN_IN_EXPIRES_ON_DAYS_LEFT_JUST_SIGN, days.toInt(), date, days)
            else -> say(Say.SIGNED_IN_UNTIL, date)
        }
    }

    fun osName(os: String): String? = when (os.lowercase()) {
        "" -> null
        "windows" -> "Windows"
        "android" -> "Android"
        "ios" -> "iPhone/iPad"
        "macos" -> "Mac"
        "linux" -> "Linux"
        else -> os
    }

    /** Tailscale 中转节点代码 → 地名（不认识的原样显示） */
    fun relayName(code: String): String = when (code.lowercase()) {
        "sin" -> say(Say.SINGAPORE)
        "tor" -> say(Say.TORONTO)
        "tok" -> say(Say.TOKYO)
        "hkg" -> say(Say.HONG_KONG)
        "sfo" -> say(Say.SAN_FRANCISCO)
        "sea" -> say(Say.SEATTLE)
        "lax" -> say(Say.LOS_ANGELES)
        "nyc" -> say(Say.NEW_YORK)
        "chi" -> say(Say.CHICAGO)
        "dfw" -> say(Say.DALLAS)
        "mia" -> say(Say.MIAMI)
        "den" -> say(Say.DENVER)
        "fra" -> say(Say.FRANKFURT)
        "lhr" -> say(Say.LONDON)
        "par" -> say(Say.PARIS)
        "ams" -> say(Say.AMSTERDAM)
        "syd" -> say(Say.SYDNEY)
        "blr" -> say(Say.BENGALURU)
        "sao" -> say(Say.S_O_PAULO)
        "jnb" -> say(Say.JOHANNESBURG)
        "nai" -> say(Say.NAIROBI)
        "mad" -> say(Say.MADRID)
        "waw" -> say(Say.WARSAW)
        "dbi" -> say(Say.DUBAI)
        "hnl" -> say(Say.HONOLULU)
        else -> code.uppercase()
    }

    /** 一句话说明 */
    val SUMMARY get() = say(Say.SIGN_IN_TO_THE_SAME_FREE_TAILSCALE)

    /** 分步教程（标题 to 说明） */
    val STEPS get() = listOf(
        say(Say.TURN_IT_ON_AND_SIGN_IN_ON_THE_PC) to say(Say.IN_THE_DESKTOP_PLAYER_GO_TO_SETTINGS),
        say(Say.SIGN_IN_WITH_THE_SAME_ACCOUNT_ON_THE) to say(Say.IN_THE_PHONE_APP_GO_TO_SETTINGS_REMOTE),
        say(Say.PAIR_ONCE_AT_HOME) to say(Say.YOUR_PHONE_NEEDS_TO_HAVE_CONNECTED_TO),
    )

    /** 常见问题（问 to 答） */
    val FAQ get() = listOf(
        say(Say.DO_I_NEED_THE_TAILSCALE_APP) to say(Say.NO_THE_NETWORK_IS_BUILT_INTO_APP_AND),
        say(Say.IS_IT_SAFE) to say(Say.ONLY_DEVICES_YOU_SIGNED_IN_ON_CAN_JOIN),
        say(Say.HOW_FAST_IS_IT) to say(Say.ON_MOST_NETWORKS_THE_PHONE_AND_PC),
        say(Say.DOES_THE_SIGN_IN_EXPIRE) to say(Say.BY_DEFAULT_TAILSCALE_ASKS_YOU_TO_SIGN),
        say(Say.DOES_THE_PC_HAVE_TO_STAY_ON) to say(Say.YES_YOUR_PHONE_CANT_CONNECT_WHILE_THE),
        say(Say.HOW_DO_I_STOP_USING_IT) to say(Say.JUST_TURN_IT_OFF_YOU_STAY_SIGNED_IN_SO),
    )
}
