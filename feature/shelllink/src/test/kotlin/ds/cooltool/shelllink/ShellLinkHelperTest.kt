package ds.cooltool.shelllink

import java.io.File
import java.io.IOException
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellLinkHelperTest {
    private val java = File(System.getProperty("java.home"), "bin/java").path

    @Test fun runReturnsTheProgramsOutputOnceItEnds() {
        val output = String(ShellLinkHelper.run(java, "-version"))
        assertTrue(output, output.contains("version"))
    }

    @Test fun statusBarCommandsRejectNonzeroExitEvenWhenTheProgramPrintsOutput() {
        assertThrows(IOException::class.java) { ShellLinkHelper.runChecked(java, "-not-a-java-option") }
    }
}
