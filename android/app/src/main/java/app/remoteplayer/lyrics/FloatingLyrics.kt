package app.remoteplayer.lyrics

import android.annotation.SuppressLint
import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import app.remoteplayer.i18n.*
import app.remoteplayer.storage.Settings
import app.remoteplayer.MainActivity
import app.remoteplayer.Routes
import kotlin.math.abs
import app.remoteplayer.music.lyricbar.DeskStyle

/**
 * 桌面歌词：系统悬浮窗（需要“显示在其他应用上层”权限）。
 * 未锁定时可上下拖动；点一下出现「锁定 / 字号 / 样式 / 关闭」；锁定后完全不拦截触摸。
 */
class FloatingLyrics(private val app: Context, private val st: Settings) {
    private val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private lateinit var lineView: OutlinedTextView
    private lateinit var subView: OutlinedTextView
    private lateinit var toolbar: LinearLayout
    private var params: WindowManager.LayoutParams? = null
    private var locked = false
    private var style = DeskStyle()
    private var frame: LyricFrame? = null
    private val hideToolbar = Runnable { toolbar.visibility = View.GONE; applyBackground() }

    init {
        // 转屏后按保存的比例重新摆放，不会跑到屏幕外
        app.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                val r = root ?: return
                r.post {
                    val p = params ?: return@post
                    p.y = targetY()
                    runCatching { wm.updateViewLayout(r, p) }
                }
            }
            @Deprecated("Deprecated in Java") override fun onLowMemory() {}
        })
    }

    private fun screenH() = app.resources.displayMetrics.heightPixels

    /** 按保存的比例算出位置，并保证整个悬浮窗都在屏幕里 */
    private fun targetY(): Int {
        val h = screenH().coerceAtLeast(1)
        var pm = st.desktopLyricsYPermille.value
        if (pm < 0 && st.desktopLyricsY.value >= 0) { // 旧版存的是像素
            pm = (st.desktopLyricsY.value * 1000L / h).toInt().coerceIn(0, 1000)
            st.desktopLyricsYPermille.set(pm); st.desktopLyricsY.set(-1)
        }
        val y = if (pm >= 0) (h.toLong() * pm / 1000).toInt() else (h * 0.72f).toInt()
        val height = root?.height?.takeIf { it > 0 } ?: dp(80)
        return y.coerceIn(0, (h - height).coerceAtLeast(0))
    }

    fun show(f: LyricFrame?) {
        frame = f
        if (f == null) { remove(); return }
        if (root == null && !add()) return
        bind()
    }

    fun setStyle(s: DeskStyle) {
        style = s
        if (root != null) { applyStyle(); bind() }
    }

    fun setLocked(v: Boolean) {
        locked = v
        val p = params ?: return
        applyTouchFlags(p)
        runCatching { wm.updateViewLayout(root, p) }
    }

    private fun bind() {
        val f = frame ?: return
        lineView.text = f.line ?: f.title
        // 第二行：开了“两行”显示下一句，否则显示歌名
        val sub = if (style.twoLines) f.next else if (f.line != null) f.title else null
        subView.text = sub ?: ""
        subView.visibility = if (sub.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    private fun dp(v: Int) = (v * app.resources.displayMetrics.density).toInt()

    private fun applyStyle() {
        lineView.applyStyle(style)
        subView.applyStyle(style, scale = if (style.twoLines) 0.8f else 0.6f)
        subView.setBold(style.twoLines)
        lineView.alpha = style.textAlpha / 100f
        subView.alpha = style.textAlpha / 100f * (if (style.twoLines) 0.75f else 0.85f)
        applyBackground()
    }

    private fun applyBackground() {
        val r = root ?: return
        val a = if (toolbar.visibility == View.VISIBLE) maxOf(style.bgAlpha, 55) else style.bgAlpha
        r.background = if (a > 0) GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(Color.argb(a * 255 / 100, 0, 0, 0)) } else null
    }

    private fun applyTouchFlags(p: WindowManager.LayoutParams) {
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        p.flags = if (locked) base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else base
        // Android 12+ 只有不透明度 ≤ 0.8 的悬浮窗才能让触摸穿透到下面的应用
        p.alpha = if (locked) 0.8f else 1f
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun add(): Boolean {
        val ctx = app
        lineView = OutlinedTextView(ctx).apply { setMaxLines(2) }
        subView = OutlinedTextView(ctx).apply { setMaxLines(1) }
        toolbar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
            addView(button(tr(MR.strings.lock)) { st.desktopLyricsLocked.set(true); hideToolbar.run() })
            addView(button("A−") { st.desktopLyricsSp.set((style.sizeSp - 2).coerceAtLeast(12)); poke() })
            addView(button("A+") { st.desktopLyricsSp.set((style.sizeSp + 2).coerceAtMost(40)); poke() })
            addView(button(tr(MR.strings.style)) {
                hideToolbar.run()
                app.startActivity(
                    Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ROUTE, Routes.settings(Routes.SettingsPage.DESKTOP))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            })
            addView(button(tr(MR.strings.close)) { st.desktopLyrics.set(false) })
        }
        val r = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(lineView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(subView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(toolbar)
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, 0, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = targetY()
        }
        applyTouchFlags(p)

        // 拖动换位置；几乎没移动就当作点击，显示工具栏
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        var downY = 0f; var startY = 0; var moved = false
        r.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; startY = p.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (abs(dy) > slop) moved = true
                    if (moved) {
                        p.y = (startY + dy).toInt().coerceIn(0, (screenH() - r.height).coerceAtLeast(0))
                        runCatching { wm.updateViewLayout(r, p) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) st.desktopLyricsYPermille.set((p.y * 1000L / screenH().coerceAtLeast(1)).toInt()) else if (toolbar.visibility == View.VISIBLE) hideToolbar.run() else showToolbar()
                    true
                }
                else -> false
            }
        }
        return runCatching { wm.addView(r, p) }.onSuccess {
            root = r; params = p; applyStyle()
            // 量出真实高度后再摆一次（之前只能按估计的高度防止超出屏幕）
            r.post { if (root === r) { p.y = targetY(); runCatching { wm.updateViewLayout(r, p) } } }
        }.isSuccess
    }

    private fun showToolbar() {
        toolbar.visibility = View.VISIBLE
        applyBackground()
        poke()
    }

    private fun poke() { root?.removeCallbacks(hideToolbar); root?.postDelayed(hideToolbar, 4000) }

    private fun button(text: String, onClick: () -> Unit) = TextView(app).apply {
        this.text = text
        setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(14), dp(6), dp(14), dp(6))
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Color.argb(90, 255, 255, 255)) }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(4); marginEnd = dp(4) }
        setOnClickListener { onClick() }
    }

    private fun remove() {
        val r = root ?: return
        r.removeCallbacks(hideToolbar)
        runCatching { wm.removeView(r) }
        root = null; params = null
    }
}
