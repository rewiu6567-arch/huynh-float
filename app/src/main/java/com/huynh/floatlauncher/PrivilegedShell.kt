package com.huynh.floatlauncher

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

object PrivilegedShell {

    fun hasRoot(): Boolean {
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val out = BufferedReader(InputStreamReader(p.inputStream)).readText()
            p.waitFor()
            out.contains("uid=0")
        } catch (_: Throwable) {
            false
        }
    }

    fun isShizukuAlive(): Boolean {
        return try { Shizuku.pingBinder() } catch (_: Throwable) { false }
    }

    fun hasShizukuPermission(): Boolean {
        return isShizukuAlive() && try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) { false }
    }

    fun exec(cmd: String): Boolean {
        if (execRoot(cmd)) return true
        return execShizuku(cmd)
    }

    fun execOutput(cmd: String): String {
        val rootOut = execRootOutput(cmd)
        if (rootOut != null) return rootOut
        return execShizukuOutput(cmd) ?: ""
    }

    private fun execRoot(cmd: String): Boolean {
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            p.waitFor() == 0
        } catch (_: Throwable) {
            false
        }
    }

    private fun execRootOutput(cmd: String): String? {
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            val out = BufferedReader(InputStreamReader(p.inputStream)).readText()
            if (p.waitFor() == 0) out else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun execShizuku(cmd: String): Boolean {
        return try {
            if (!hasShizukuPermission()) return false
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            m.isAccessible = true
            val proc = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            proc.waitFor() == 0
        } catch (_: Throwable) {
            false
        }
    }

    private fun execShizukuOutput(cmd: String): String? {
        return try {
            if (!hasShizukuPermission()) return null
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            m.isAccessible = true
            val proc = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            val out = BufferedReader(InputStreamReader(proc.inputStream)).readText()
            if (proc.waitFor() == 0) out else null
        } catch (_: Throwable) {
            null
        }
    }
}
