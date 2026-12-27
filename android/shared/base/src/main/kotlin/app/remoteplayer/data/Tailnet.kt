package app.remoteplayer.data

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
                direct -> add("直连")
                relay.isNotEmpty() -> add("经${Tailnet.relayName(relay)}中转")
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
        "off" -> "未打开"
        "starting" -> "正在连接…"
        "resting" -> "在家走局域网，组网先歇着；离开家会自动连上"
        "login" -> if (s.authUrl.isNotEmpty()) "需要登录" else "正在准备登录…"
        "approve" -> "等待组网管理员批准这台设备"
        "running" -> "已连接" + (s.user.ifEmpty { s.tailnet }.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")
        "error" -> "出错：${s.error}"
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
            days < 0 -> "登录已过期，请重新登录"
            days <= 14 -> "登录将在 $date 过期（还剩 $days 天），到时重新登录即可"
            else -> "登录有效期到 $date"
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
        "sin" -> "新加坡"
        "tor" -> "多伦多"
        "tok" -> "东京"
        "hkg" -> "香港"
        "sfo" -> "旧金山"
        "sea" -> "西雅图"
        "lax" -> "洛杉矶"
        "nyc" -> "纽约"
        "chi" -> "芝加哥"
        "dfw" -> "达拉斯"
        "mia" -> "迈阿密"
        "den" -> "丹佛"
        "fra" -> "法兰克福"
        "lhr" -> "伦敦"
        "par" -> "巴黎"
        "ams" -> "阿姆斯特丹"
        "syd" -> "悉尼"
        "blr" -> "班加罗尔"
        "sao" -> "圣保罗"
        "jnb" -> "约翰内斯堡"
        "nai" -> "内罗毕"
        "mad" -> "马德里"
        "waw" -> "华沙"
        "dbi" -> "迪拜"
        "hnl" -> "檀香山"
        else -> code.uppercase()
    }

    /** 一句话说明 */
    const val SUMMARY = "电脑和手机登录同一个免费的 Tailscale 账号后，在任何网络下都能连回家里的电脑：不用设置路由器，不用开「外网访问」，也不用另外安装 Tailscale。"

    /** 分步教程（标题 to 说明） */
    val STEPS = listOf(
        "电脑上打开并登录" to "电脑播放器 → 设置 → 在外面访问，打开内置组网，点「登录」。浏览器里用 Google、微软、GitHub 或 Apple 账号登录 Tailscale（免费，个人使用最多 100 台设备）。第一次登录时按网页提示继续即可。",
        "手机上用同一个账号登录" to "手机 App → 设置 → 远程访问 → 「内置组网」，打开后点「登录」，用和电脑相同的账号登录。登录完成后，这里能看到你的电脑。",
        "在家配对过就行" to "手机在家用 Wi-Fi 连过这台电脑（配对过）即可。出门后 App 会自动经组网连回电脑，首页显示「组网」。",
    )

    /** 常见问题（问 to 答） */
    val FAQ = listOf(
        "要不要装 Tailscale App？" to "不用。组网就在留灯里面，只给留灯自己用，不占用手机的 VPN，和你用的其他 VPN 也不冲突。已经装了 Tailscale App 也没关系，两种方式都能用。",
        "安全吗？" to "组网里只有你自己登录过的设备，数据全程加密。手机还要配对过，并核对电脑的证书，别人即使进了你的组网也看不到媒体库。",
        "速度怎么样？" to "多数网络下手机和电脑能直连，和在家差不多；少数网络（公司、学校、部分移动网络）只能经 Tailscale 的中转服务器，会慢一些。设备列表里能看到是「直连」还是「经某地中转」。卡的话可以配合「不在家时的视频画质：自动」。",
        "登录会过期吗？" to "Tailscale 默认 180 天要重新登录一次，到期前这里会提醒。也可以在 Tailscale 网页后台（login.tailscale.com）的设备列表里，对这台设备选择「Disable key expiry」让它不过期。",
        "电脑要一直开着吗？" to "要。电脑关机或睡眠时手机连不上；可以在 Windows 电源设置里把「睡眠」改成「从不」。",
        "想停用怎么办？" to "关掉开关即可，登录状态会保留，下次打开不用重新登录；点「退出登录」会把这台设备从组网里移除。",
    )
}
