package app.remoteplayer

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import app.remoteplayer.storage.Settings
import java.lang.reflect.Proxy

/** 什么都没存过的设置 */
internal fun fakeSettings(): Settings {
    fun <T> proxy(c: Class<T>, f: (String, Array<Any?>) -> Any?): T =
        c.cast(Proxy.newProxyInstance(c.classLoader, arrayOf(c)) { _, m, a -> f(m.name, a ?: emptyArray()) })!!
    lateinit var editor: SharedPreferences.Editor
    editor = proxy(SharedPreferences.Editor::class.java) { name, _ -> if (name == "commit") true else if (name == "apply") null else editor }
    val sp = proxy(SharedPreferences::class.java) { name, a ->
        when (name) {
            "edit" -> editor
            "contains" -> false
            "getAll" -> emptyMap<String, Any?>()
            else -> a.getOrNull(1)
        }
    }
    return Settings(object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String?, mode: Int) = sp
        override fun getApplicationContext(): Context = this
    })
}
