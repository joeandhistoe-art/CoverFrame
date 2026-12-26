package ie.min.coverframe

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object Shell {
    fun running() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun allowed() = running() &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    /** Runs a command with Shizuku's shell rights. Call off the main thread. */
    fun run(vararg command: String): String {
        // newProcess is private in Shizuku 13, so it is reached by reflection.
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        val process = method.invoke(null, arrayOf(*command), null, null) as Process
        val out = process.inputStream.bufferedReader().readText()
        val error = process.errorStream.bufferedReader().readText()
        check(process.waitFor() == 0) { error.ifBlank { out } }
        return out
    }
}
