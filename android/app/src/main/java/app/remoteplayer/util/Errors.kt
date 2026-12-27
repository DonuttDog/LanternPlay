package app.remoteplayer.util

import app.remoteplayer.i18n.*
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** 把网络异常换成用户看得懂的原因；本来就写给用户看的（见 [Said]）原样返回，其余的用 fallback。 */
object Errors {
    fun friendly(e: Throwable, fallback: String = tr(MR.strings.something_went_wrong_2)): String {
        var c: Throwable? = e
        while (c != null) {
            when (c) {
                is UnknownHostException -> return tr(MR.strings.cant_find_this_address_check_it_for)
                is SocketTimeoutException -> return tr(MR.strings.connection_timed_out_the_pc_may_be_off)
                is NoRouteToHostException, is ConnectException -> return tr(MR.strings.cant_connect_make_sure_app_is_running)
                is SSLException -> return tr(MR.strings.secure_connection_failed_go_back_to)
            }
            c = c.cause
        }
        // 底层的报错对用户没意义
        return (e as? Said)?.takeIf { it.said }?.message?.trim()?.ifEmpty { null } ?: fallback
    }
}
