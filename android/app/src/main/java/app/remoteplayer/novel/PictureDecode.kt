package app.remoteplayer.novel

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.InputStream

/** 只读图片开头，量出宽高 */
internal fun measureImage(input: InputStream): Pair<Int, Int>? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeStream(input, null, o)
    return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
}

/** 解码插图。比版心大得多的先缩小，画面看不出差别；内存不够时当成没有 */
internal fun decode(bytes: ByteArray, maxWidth: Int, maxHeight: Int): ImageBitmap? {
    val (width, height) = measureImage(bytes.inputStream()) ?: return null
    var sample = 1
    while (width / (sample * 2) >= maxWidth || height / (sample * 2) >= maxHeight) sample *= 2
    return try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    } catch (_: OutOfMemoryError) {
        null
    }
}
