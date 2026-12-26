package app.remoteplayer.net

import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import kotlinx.coroutines.delay

/** 图片取到一半断了（信号差、换网）：过一会儿自己再取，不要留一个空位等用户重新进来。电脑明确说没有的、已知连不上电脑的不重试 */
class RetryImages : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        repeat(TIMES) { n ->
            val r = chain.proceed()
            val e = (r as? ErrorResult)?.throwable ?: return r
            if (!Connection.worthRetry(e)) return r
            delay(1500L * (n + 1)) // 刚断的连接要过一秒多才会被认出来是坏的
        }
        return chain.proceed()
    }

    private companion object { const val TIMES = 2 }
}
