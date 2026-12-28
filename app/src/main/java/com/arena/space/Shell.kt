package com.arena.space

import android.content.SharedPreferences
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object Shell {
    fun running() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun granted() = running() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    /** Jalankan perintah lewat Shizuku. newProcess bersifat privat di API 13, jadi diakses lewat refleksi. */
    fun run(cmd: String): Pair<Boolean, String> = runCatching {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        ).apply { isAccessible = true }
        val p = m.invoke(null, arrayOf("sh", "-c", "$cmd 2>&1"), null, null) as Process
        val out = p.inputStream.bufferedReader().readText().trim()
        (p.waitFor() == 0) to out
    }.getOrElse { false to (it.message ?: "gagal") }
}

data class Profile(val hz: Boolean, val scale: Boolean, val dnd: Boolean, val clean: Boolean)

object Booster {
    /** Terapkan profil, simpan perintah pemulihan, kembalikan daftar yang gagal. */
    fun apply(sp: SharedPreferences, pkg: String, p: Profile): List<String> {
        restore(sp)
        val undo = mutableListOf<String>()
        val failed = mutableListOf<String>()
        fun step(name: String, cmd: String) { if (!Shell.run(cmd).first) failed += name }
        if (p.hz) listOf("peak_refresh_rate", "min_refresh_rate").forEach { key ->
            val (ok, old) = Shell.run("settings get system $key")
            if (ok) {
                undo += if (old == "null") "settings delete system $key" else "settings put system $key $old"
                step("120 Hz", "settings put system $key 120.0")
            } else failed += "120 Hz"
        }
        if (p.scale) { undo += "cmd game downscale disable $pkg"; step("Resolusi ringan", "cmd game downscale 0.8 $pkg") }
        if (p.dnd) {
            val old = when (Shell.run("settings get global zen_mode").second) { "1" -> "priority"; "2" -> "none"; "3" -> "alarms"; else -> "off" }
            undo += "cmd notification set_dnd $old"
            step("Jangan ganggu", "cmd notification set_dnd priority")
        }
        // disimpan sebelum game dibuka, agar tetap bisa dipulihkan bila Arena dimatikan sistem
        sp.edit().putString("undo", undo.joinToString("\n")).commit()
        if (p.clean) step("Bersihkan RAM", "am kill-all")
        return failed.distinct()
    }

    fun restore(sp: SharedPreferences) {
        val cmds = sp.getString("undo", "").orEmpty()
        if (cmds.isBlank() || !Shell.granted()) return
        val allOk = cmds.lines().map { Shell.run(it).first }.all { it }
        if (allOk) sp.edit().remove("undo").apply()
    }
}
