package app.remoteplayer.ui


/** 一组颜色的种子（ARGB）：底色、主文字、强调色、强调色上的文字、卡片、卡片上再高一层、次要文字 */
data class Seeds(val bg: Long, val fg: Long, val accent: Long, val onAccent: Long, val card: Long, val high: Long, val dim: Long)

/** 界面的样子，手机和电脑共用：一套颜色（深、浅）、圆角和字重 */
object Style {
    /** 灯的颜色：图片上的进度条深浅色都用它 */
    const val LAMP = 0xFFFFC04D
    val dark = Seeds(0xFF111214, 0xFFEDEEF0, LAMP, 0xFF2B1C00, 0xFF1B1C1F, 0xFF27292D, 0xFFA3A6AB)
    val light = Seeds(0xFFFAFAFA, 0xFF18191B, 0xFF835400, 0xFFFFFFFF, 0xFFF0F0F1, 0xFFE5E6E8, 0xFF5E6166)
    fun seeds(dark: Boolean) = if (dark) this.dark else light

    /** 圆角（dp）：小件 / 封面 / 卡片 / 底部面板和对话框 */
    const val SMALL = 6
    const val COVER = 8
    const val CARD = 12
    const val SHEET = 20
}

/**
 * 动画时长（毫秒）。
 * quick：按钮、浮层显示隐藏、筛选切换（求快）；nav：进出文件夹（求快）；
 * hero：打开播放页、换歌（求好看）；stagger：首页区块依次出现的间隔。
 */
data class Timing(val quick: Int, val nav: Int, val hero: Int, val stagger: Int) {
    companion object {
        /** 关闭动画时用：全部直接切换 */
        val NONE = Timing(0, 0, 0, 0)
        val NORMAL = Timing(120, 200, 360, 35)
    }
}

/** 由种子混出整套层级颜色 */
class Palette(val seeds: Seeds, val dark: Boolean) {
    private val bg = seeds.bg
    private val fg = seeds.fg
    val background = bg
    val onBackground = fg
    val containerLowest = if (dark) mix(bg, 0xFF000000, 0.35) else mix(bg, 0xFFFFFFFF, 0.7)
    val containerLow = mix(bg, seeds.card, 0.6)
    val container = seeds.card
    val containerHigh = seeds.high
    val containerHighest = mix(seeds.high, fg, if (dark) 0.05 else 0.04)
    val bright = mix(bg, fg, if (dark) 0.16 else 0.0)
    val onSurfaceVariant = seeds.dim
    val outline = mix(fg, bg, 0.5)
    val outlineVariant = mix(bg, fg, if (dark) 0.16 else 0.14)
    val primary = seeds.accent
    val onPrimary = seeds.onAccent
    val primaryContainer = mix(bg, seeds.accent, if (dark) 0.28 else 0.18)
    val onPrimaryContainer = if (dark) mix(seeds.accent, 0xFFFFFFFF, 0.55) else mix(seeds.accent, 0xFF000000, 0.45)
    val secondaryContainer = mix(bg, seeds.accent, if (dark) 0.14 else 0.1)
    val onSecondaryContainer = mix(fg, seeds.accent, 0.2)
    val secondary = mix(fg, seeds.accent, 0.35)
    /** 收藏星标 */
    val tertiary = if (dark) 0xFFFFB870 else 0xFF8A5100
    val error = if (dark) 0xFFFFB4AB else 0xFFBA1A1A
    val errorContainer = if (dark) 0xFF93000A else 0xFFFFDAD6
    val onErrorContainer = if (dark) 0xFFFFDAD6 else 0xFF410002
    /** 在线小圆点 */
    val online = if (dark) 0xFF5BD39A else 0xFF1E8A55

    companion object {
        /** a 和 b 按 t（0..1，取 b 的比例）混合，不透明 */
        fun mix(a: Long, b: Long, t: Double): Long {
            fun ch(c: Long, s: Int) = ((c shr s) and 0xFF).toDouble()
            fun m(s: Int) = (ch(a, s) * (1 - t) + ch(b, s) * t).toLong().coerceIn(0, 255) shl s
            return 0xFF000000 or m(16) or m(8) or m(0)
        }

        /**
         * 把封面主色调成能当强调色用的颜色：深色底上要亮、浅色底上要深，饱和度适中。
         * 太灰（几乎黑白的封面）返回 null，用默认的强调色。
         */
        fun accentFrom(argb: Long, dark: Boolean): Long? {
            val (h, s, _) = hsl(argb)
            if (s < 0.12) return null
            val sat = s.coerceIn(0.35, 0.75)
            return fromHsl(h, sat, if (dark) 0.70 else 0.38)
        }

        /** 强调色上的文字颜色 */
        fun onAccent(accent: Long, dark: Boolean): Long {
            val (h, s, _) = hsl(accent)
            return if (dark) fromHsl(h, (s * 0.8).coerceAtMost(0.6), 0.12) else 0xFFFFFFFF
        }

        fun hsl(argb: Long): Triple<Double, Double, Double> {
            val r = ((argb shr 16) and 0xFF) / 255.0
            val g = ((argb shr 8) and 0xFF) / 255.0
            val b = (argb and 0xFF) / 255.0
            val max = maxOf(r, g, b); val min = minOf(r, g, b)
            val l = (max + min) / 2
            if (max == min) return Triple(0.0, 0.0, l)
            val d = max - min
            val s = if (l > 0.5) d / (2 - max - min) else d / (max + min)
            val h = when (max) {
                r -> (g - b) / d + (if (g < b) 6 else 0)
                g -> (b - r) / d + 2
                else -> (r - g) / d + 4
            } / 6
            return Triple(h, s, l)
        }

        fun fromHsl(h: Double, s: Double, l: Double): Long {
            fun hue(p: Double, q: Double, t0: Double): Double {
                var t = t0
                if (t < 0) t += 1.0
                if (t > 1) t -= 1.0
                return when {
                    t < 1.0 / 6 -> p + (q - p) * 6 * t
                    t < 1.0 / 2 -> q
                    t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6
                    else -> p
                }
            }
            val (r, g, b) = if (s == 0.0) Triple(l, l, l) else {
                val q = if (l < 0.5) l * (1 + s) else l + s - l * s
                val p = 2 * l - q
                Triple(hue(p, q, h + 1.0 / 3), hue(p, q, h), hue(p, q, h - 1.0 / 3))
            }
            fun c(x: Double) = (x * 255 + 0.5).toLong().coerceIn(0, 255)
            return 0xFF000000 or (c(r) shl 16) or (c(g) shl 8) or c(b)
        }

        /**
         * 从一张小图的像素里挑主色：按色相分桶，取「数量 × 饱和度」最高的桶的平均色。
         * [pixels] 是 ARGB 整数，透明像素忽略。
         */
        fun dominant(pixels: IntArray): Long? {
            val buckets = 24
            val weight = DoubleArray(buckets)
            val sumR = DoubleArray(buckets); val sumG = DoubleArray(buckets); val sumB = DoubleArray(buckets)
            for (p in pixels) {
                if ((p ushr 24) < 128) continue
                val c = p.toLong() and 0xFFFFFFFF
                val (h, s, l) = hsl(c)
                if (l < 0.08 || l > 0.94 || s < 0.15) continue
                val i = (h * buckets).toInt().coerceIn(0, buckets - 1)
                val w = s * (1 - kotlin.math.abs(l - 0.5))
                weight[i] += w
                sumR[i] += ((c shr 16) and 0xFF) * w; sumG[i] += ((c shr 8) and 0xFF) * w; sumB[i] += (c and 0xFF) * w
            }
            val best = weight.indices.maxByOrNull { weight[it] } ?: return null
            val w = weight[best]
            if (w <= 0.0 || w < pixels.size * 0.01) return null
            return 0xFF000000 or ((sumR[best] / w).toLong() shl 16) or ((sumG[best] / w).toLong() shl 8) or (sumB[best] / w).toLong()
        }
    }
}
