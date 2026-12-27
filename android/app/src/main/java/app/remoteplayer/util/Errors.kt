package app.remoteplayer.util

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** 把网络异常换成用户看得懂的原因；本来就写给用户看的（见 [Said]）原样返回，其余的用 fallback。 */
object Errors {
    fun friendly(e: Throwable, fallback: String = "出错了"): String {
        var c: Throwable? = e
        while (c != null) {
            when (c) {
                is UnknownHostException -> return "找不到这个地址，请检查是否输错"
                is SocketTimeoutException -> return "连接超时：电脑可能没开机、留灯没运行，或不在同一个 Wi-Fi"
                is NoRouteToHostException, is ConnectException -> return "连不上：请确认电脑上的留灯正在运行、地址和端口正确，且手机和电脑在同一个 Wi-Fi"
                is SSLException -> return "安全连接失败，请回到家里的 Wi-Fi 重新配对"
            }
            c = c.cause
        }
        // 底层的报错对用户没意义
        return (e as? Said)?.takeIf { it.said }?.message?.trim()?.ifEmpty { null } ?: fallback
    }
}
