package app.remoteplayer.lyrics

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import app.remoteplayer.music.lyricbar.DeskStyle

/**
 * 描边文字：两个排版完全相同的 TextView 叠在一起，底下的只画轮廓（STROKE），上面的画填充。
 * 轮廓不影响测量，所以两层的换行与位置完全一致；不需要在 onDraw 里改颜色，避免反复重绘。
 */
class OutlinedTextView(context: Context) : FrameLayout(context) {
    private val strokeView = TextView(context)
    private val fillView = TextView(context)
    private val density = context.resources.displayMetrics.density

    init {
        for (v in listOf(strokeView, fillView)) {
            v.typeface = Typeface.DEFAULT_BOLD
            v.gravity = Gravity.CENTER
            v.includeFontPadding = true
            addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        strokeView.paint.style = Paint.Style.STROKE
        strokeView.paint.strokeJoin = Paint.Join.ROUND
        strokeView.paint.strokeMiter = 10f
    }

    var text: CharSequence
        get() = fillView.text
        set(v) { strokeView.text = v; fillView.text = v }

    fun setTextSizeSp(sp: Float) {
        strokeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); fillView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    }

    fun setMaxLines(n: Int) {
        for (v in listOf(strokeView, fillView)) { v.maxLines = n; v.ellipsize = TextUtils.TruncateAt.END }
    }

    fun setAlignStart(start: Boolean) {
        val g = if (start) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
        strokeView.gravity = g; fillView.gravity = g
    }

    fun setBold(bold: Boolean) {
        val t = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        strokeView.typeface = t; fillView.typeface = t
    }

    /** strokeDp = 0 时不画轮廓，改用一层柔和阴影 */
    fun setColors(fill: Int, stroke: Int, strokeDp: Int) {
        fillView.setTextColor(fill)
        if (strokeDp > 0) {
            strokeView.visibility = VISIBLE
            strokeView.paint.strokeWidth = strokeDp * density * 2 // 一半被填充盖住，所以乘 2
            strokeView.setTextColor(stroke)
            fillView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        } else {
            strokeView.visibility = INVISIBLE
            fillView.setShadowLayer(3 * density, 0f, density, Color.argb(160, 0, 0, 0))
        }
        // 轮廓向外扩，左右留出空间避免被裁掉
        val pad = (strokeDp * density * 2).toInt()
        for (v in listOf(strokeView, fillView)) v.setPadding(pad, 0, pad, 0)
        strokeView.invalidate()
    }

    fun applyStyle(s: DeskStyle, scale: Float = 1f) {
        setTextSizeSp(s.sizeSp * scale)
        setColors(s.fill, s.stroke, s.strokeDp)
        setAlignStart(s.alignStart)
    }
}
