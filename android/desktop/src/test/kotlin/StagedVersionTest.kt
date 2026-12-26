import app.remoteplayer.desktop.win.Shell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class StagedVersionTest {
    @Test fun readsVersionFromLauncherConfig() {
        val f = File.createTempFile("rp-cfg", ".cfg").apply { deleteOnExit() }
        f.writeText("[Application]\napp.mainclass=x\n[JavaOptions]\njava-options=-Dfile.encoding=UTF-8\njava-options=-Drp.version=0.14.0\n")
        assertEquals("0.14.0", Shell.versionIn(f))
        f.writeText("[JavaOptions]\njava-options=-Dfile.encoding=UTF-8\n")
        assertNull(Shell.versionIn(f))
        assertNull(Shell.versionIn(File(f.path + ".missing")))
        // 开发时不是从 exe 启动的：没有「放在旁边的新版本」
        assertNull(Shell.stagedVersion())
    }
}
