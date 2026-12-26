package app.remoteplayer.ui.video

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import app.remoteplayer.storage.SubtitleStyle

/** 把设置里选的字幕样式用到播放器的字幕上 */
@OptIn(UnstableApi::class)
fun applySubtitleStyle(v: SubtitleView, size: Int, color: SubtitleStyle.Color, back: SubtitleStyle.Back, bottomPct: Int, embedded: Boolean) {
    v.setApplyEmbeddedStyles(embedded)
    v.setApplyEmbeddedFontSizes(embedded)
    v.setFractionalTextSize(SubtitleStyle.sizes[size.coerceIn(0, SubtitleStyle.sizes.lastIndex)])
    v.setBottomPaddingFraction(bottomPct / 100f)
    v.setStyle(
        CaptionStyleCompat(
            color.argb,
            if (back == SubtitleStyle.Back.BOX) 0x99000000.toInt() else android.graphics.Color.TRANSPARENT,
            android.graphics.Color.TRANSPARENT,
            when (back) {
                SubtitleStyle.Back.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
                SubtitleStyle.Back.SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
                SubtitleStyle.Back.BOX -> CaptionStyleCompat.EDGE_TYPE_NONE
            },
            android.graphics.Color.BLACK,
            null,
        ),
    )
}
