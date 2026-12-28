package com.arena.space

import android.app.ActivityManager
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.BatteryManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

private val Bg = Color(0xFF0A0B12)
private val Card = Color(0xFF151826)
private val Lime = Color(0xFFB8FF3C)
private val Violet = Color(0xFF7C3AED)

data class Game(val pkg: String, val name: String, val isGame: Boolean)

class MainActivity : ComponentActivity() {
    private val sp by lazy { getSharedPreferences("arena", MODE_PRIVATE) }
    private var tick by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private val binder = Shizuku.OnBinderReceivedListener { tick++; thread { Booster.restore(sp) } }
    private val permission = Shizuku.OnRequestPermissionResultListener { _, _ -> tick++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addBinderReceivedListenerSticky(binder)
        Shizuku.addRequestPermissionResultListener(permission)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Violet, background = Bg)) { Home() } }
    }

    override fun onResume() {
        super.onResume()
        tick++
        if (!busy) thread { Booster.restore(sp) }
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binder)
        Shizuku.removeRequestPermissionResultListener(permission)
        super.onDestroy()
    }

    private fun games(): List<Game> {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(query, 0).map {
            val app = it.activityInfo.applicationInfo
            Game(app.packageName, it.loadLabel(packageManager).toString(), app.category == ApplicationInfo.CATEGORY_GAME)
        }.filter { it.pkg != packageName }.distinctBy { it.pkg }.sortedBy { it.name.lowercase() }
    }

    private fun play(pkg: String, p: Profile) {
        val launch = packageManager.getLaunchIntentForPackage(pkg) ?: return
        busy = true
        thread {
            val failed = if (Shell.granted()) Booster.apply(sp, pkg, p) else emptyList()
            runOnUiThread {
                if (failed.isNotEmpty()) Toast.makeText(this, "Tidak didukung: ${failed.joinToString()}", Toast.LENGTH_LONG).show()
                startActivity(launch)
                busy = false
            }
        }
    }

    @Composable
    private fun Home() {
        val all = remember { games() }
        var added by remember { mutableStateOf(sp.getStringSet("added", emptySet()).orEmpty().toSet()) }
        var picking by remember { mutableStateOf(false) }
        var selected by remember { mutableStateOf<Game?>(null) }
        val mine = all.filter { it.isGame || it.pkg in added }

        val stats = remember(tick) {
            val mem = ActivityManager.MemoryInfo().also { (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }
            val bat = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            listOf(
                "RAM kosong" to "%.1f GB".format(mem.availMem / 1e9),
                "Suhu baterai" to "${(bat?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10}°C",
                "Baterai" to "${bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0}%"
            )
        }
        val state = remember(tick) { if (Shell.granted()) 2 else if (Shell.running()) 1 else 0 }

        LazyColumn(Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("Arena", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp)) }
            item {
                val label = listOf("Shizuku belum jalan", "Ketuk untuk beri izin Shizuku", "Shizuku aktif")[state]
                Text(label, color = if (state == 2) Lime else Color(0xFFFFB84D), modifier = Modifier.clickable {
                    if (state == 1) Shizuku.requestPermission(1) else tick++
                })
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    stats.forEach { (k, v) ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Card).padding(12.dp)) {
                            Text(k, color = Color.Gray, fontSize = 12.sp)
                            Text(v, color = Lime, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            item { TextButton({ picking = !picking }) { Text(if (picking) "Selesai" else "Tambah game manual") } }
            if (mine.isEmpty() && !picking) item { Text("Belum ada game terdeteksi.", color = Color.Gray) }
            items(if (picking) all.filter { !it.isGame } else mine, key = { it.pkg }) { g ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(g.name, color = Color.White, modifier = Modifier.weight(1f))
                    Button({
                        if (picking) {
                            added = if (g.pkg in added) added - g.pkg else added + g.pkg
                            sp.edit().putStringSet("added", added).apply()
                        } else selected = g
                    }, enabled = !busy) { Text(if (!picking) "Main" else if (g.pkg in added) "Hapus" else "Tambah") }
                }
            }
        }
        selected?.let { g -> ProfileDialog(g, { selected = null }) { selected = null; play(g.pkg, it) } }
    }

    @Composable
    private fun ProfileDialog(g: Game, close: () -> Unit, go: (Profile) -> Unit) {
        val names = listOf("Paksa 120 Hz", "Resolusi ringan 80%", "Jangan ganggu", "Bersihkan RAM")
        val on = remember(g.pkg) { mutableStateListOf(*Array(4) { sp.getBoolean("${g.pkg}:$it", it >= 2) }) }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(g.name) },
            text = {
                Column {
                    names.forEachIndexed { i, n ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(n, Modifier.weight(1f))
                            Switch(on[i], { on[i] = it; sp.edit().putBoolean("${g.pkg}:$i", it).apply() })
                        }
                    }
                    if (!Shell.granted()) Text("Tanpa Shizuku, game dibuka tanpa pengaturan.", fontSize = 12.sp)
                }
            },
            confirmButton = { Button({ go(Profile(on[0], on[1], on[2], on[3])) }) { Text("Mulai") } },
            dismissButton = { TextButton(close) { Text("Batal") } }
        )
    }
}
