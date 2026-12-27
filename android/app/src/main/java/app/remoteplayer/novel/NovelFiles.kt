package app.remoteplayer.novel

import app.remoteplayer.i18n.*
import app.remoteplayer.util.SaidException
import android.content.Context
import app.remoteplayer.storage.External
import kotlinx.coroutines.Dispatchers
import java.io.File

/** 文本替换规则的导入、导出 */
object NovelRuleFiles {
    /** 读不了或认不出时抛异常，message 可以直接给用户看 */
    suspend fun read(context: Context, uri: android.net.Uri): List<TextRule> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val bytes = (context.contentResolver.openInputStream(uri) ?: throw SaidException(tr(MR.strings.cant_open_this_file))).use { it.readBytes() }
        TextRules.parse(TextEncoding.detect(bytes).decode(bytes, 0, bytes.size))
    }

    suspend fun write(context: Context, uri: android.net.Uri, rules: List<TextRule>) = kotlinx.coroutines.withContext(Dispatchers.IO) {
        (context.contentResolver.openOutputStream(uri, "wt") ?: throw SaidException(tr(MR.strings.cant_write_to_this_file))).use { it.write(TextRules.export(rules).toByteArray()) }
    }
}

/** 用户导入的字体，放在 App 自己的目录里 */
object NovelFonts {
    private fun dir(context: Context) = File(context.filesDir, "fonts").apply { mkdirs() }

    fun list(context: Context): List<String> = dir(context).listFiles().orEmpty().filter { it.isFile }.map { it.name }.sorted()

    fun file(context: Context, name: String): File? = File(dir(context), File(name).name).takeIf { it.isFile }

    /** 复制一份进来，返回字体名；不是能用的字体时抛异常 */
    suspend fun import(context: Context, uri: android.net.Uri): String = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val name = External.describe(context, uri).name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val tmp = File(context.cacheDir, "font.tmp")
        try {
            (context.contentResolver.openInputStream(uri) ?: throw SaidException(tr(MR.strings.cant_open_this_file))).use { i -> tmp.outputStream().use { i.copyTo(it) } }
            // 不认得的文件，系统要么抛异常，要么悄悄换成默认字体
            val face = runCatching { android.graphics.Typeface.createFromFile(tmp) }.getOrNull()
            if (face == null || face == android.graphics.Typeface.DEFAULT) throw SaidException(tr(MR.strings.this_isnt_a_usable_font_file))
            tmp.copyTo(File(dir(context), name), overwrite = true)
        } finally {
            tmp.delete()
        }
        name
    }

    fun delete(context: Context, name: String) { file(context, name)?.delete() }
}
