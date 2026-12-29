package klonisvm.evanalmunawar.my.id

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.view.Gravity
import klonisvm.evanalmunawar.my.id.Ui.appRow
import klonisvm.evanalmunawar.my.id.Ui.dp
import klonisvm.evanalmunawar.my.id.Ui.shape
import klonisvm.evanalmunawar.my.id.Ui.text
import klonisvm.evanalmunawar.my.id.Ui.tile
import android.os.Bundle
import android.widget.*
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.GmsCore
import kotlin.concurrent.thread

private data class Clone(val pkg: String, val user: Int, val name: String)

class MainActivity : Activity() {
    private val core get() = BlackBoxCore.get()
    private lateinit var list: GridView
    private lateinit var add: Button
    private lateinit var status: TextView
    private var clones = listOf<Clone>()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        add = Button(this).apply {
            text = "Gandakan aplikasi"
            isAllCaps = false
            textSize = 16f
            setTextColor(Ui.TEXT)
            background = shape(Ui.VIOLET, 28)
            stateListAnimator = null
            setOnClickListener { pickApp() }
        }
        // tekan lama tombol = salin log error
        add.setOnLongClickListener { work({ report("Log KlonisVM") }) { status.text = it }; true }
        list = GridView(this).apply {
            numColumns = 3
            clipToPadding = false
            setPadding(dp(12), 0, dp(12), dp(12))
        }
        status = text("", 13f, Ui.MUTED).apply { setPadding(dp(20), 0, dp(20), dp(8)); setTextIsSelectable(true) }
        val empty = text("Belum ada klon.\nTekan Gandakan aplikasi untuk mulai.", 15f, Ui.MUTED)
            .apply { gravity = Gravity.CENTER }
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Ui.BG)
            addView(text("KlonisVM", 28f).apply {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(20), dp(20), dp(20), dp(12))
            })
            addView(status)
            addView(FrameLayout(context).apply {
                addView(list)
                addView(empty)
                list.emptyView = empty
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(add, LinearLayout.LayoutParams(-1, dp(56)).apply { setMargins(dp(20), dp(8), dp(20), dp(16)) })
        })
        list.setOnItemClickListener { _, _, i, _ ->
            val c = clones[i]
            status.text = "Membuka ${c.name}..."
            work({ ensureGms(c.user); core.launchApk(c.pkg, c.user) }) { status.text = ""; if (!it) toast("Gagal membuka ${c.name}") }
        }
        list.setOnItemLongClickListener { _, _, i, _ -> confirmDelete(clones[i]); true }
        if (state == null) Updater.check(this)
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() = work({
        core.users.flatMap { u ->
            core.getInstalledApplications(0, u.id)
                .filterNot { GmsCore.isGoogleAppOrService(it.packageName) }.map {
                Clone(it.packageName, u.id, "${label(it.packageName)} ${u.id + 1}")
            }
        }.sortedBy { it.name }
    }) {
        clones = it
        list.adapter = Ui.adapter(it) { c -> tile(icon(c.pkg), label(c.pkg), c.user) }
    }

    private fun label(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    private fun icon(pkg: String) = runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull()

    private fun pickApp() {
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(main, 0)
            .map { it.activityInfo.packageName }
            .filter { it != packageName && !GmsCore.isGoogleAppOrService(it) }.distinct()
            .map { it to label(it) }.sortedBy { it.second.lowercase() }
        AlertDialog.Builder(this).setTitle("Pilih aplikasi")
            .setAdapter(Ui.adapter(apps) { appRow(icon(it.first), it.second) }) { _, i -> duplicate(apps[i].first) }
            .show()
    }

    private fun duplicate(pkg: String) {
        add.isEnabled = false
        step("1/4 Mencari slot kosong...")
        work({
            // slot kosong pertama untuk aplikasi ini
            if (!engineReady()) return@work report("Service engine tidak jalan")
            val user = (0 until 20).firstOrNull { !core.isInstalled(pkg, it) }
                ?: return@work report("Slot kosong tidak ditemukan")
            step("2/4 Menyiapkan slot ${user + 1}...")
            if (core.users.none { it.id == user }) core.createUser(user)
            step("3/4 Menyalin $pkg, tunggu...")
            val r = core.installPackageAsUser(pkg, user)
            if (r.success) { step("4/4 Menyiapkan layanan Google..."); ensureGms(user); "Berhasil digandakan" } else "Gagal: ${r.msg}"
        }) { add.isEnabled = true; status.text = "4/4 $it"; refresh() }
    }

    // pasang layanan Google Play ke slot, hanya kalau HP-nya sendiri punya
    private fun ensureGms(user: Int) {
        if (!core.isSupportGms || core.isInstallGms(user)) return
        val r = core.installGms(user)
        if (!r.success) runOnUiThread { toast("Layanan Google gagal dipasang: ${r.msg}") }
    }

    private fun engineReady(): Boolean {
        val pm = BlackBoxCore.getBPackageManager()
        repeat(5) {
            pm.forceReinitialize()
            if (pm.isServiceHealthy) return true
            Thread.sleep(1000)
        }
        return false
    }

    // log milik app ini saja, disalin ke clipboard, tidak dikirim ke mana pun
    private fun report(reason: String): String {
        val log = runCatching {
            Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "3000"))
                .inputStream.bufferedReader().readLines()
                .filter { Regex(" [EF] |Exception|Caused by|SystemCallProvider|BlackBox").containsMatchIn(it) }
                .takeLast(150).joinToString("\n")
        }.getOrDefault("log tidak terbaca")
        runOnUiThread {
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("log", "$reason\n$log"))
        }
        return "$reason. Log error sudah disalin, tempel ke chat."
    }

    private fun confirmDelete(c: Clone) {
        AlertDialog.Builder(this).setMessage("Hapus ${c.name}? Datanya ikut hilang.")
            .setPositiveButton("Hapus") { _, _ ->
                work({ core.uninstallPackageAsUser(c.pkg, c.user) }) { refresh() }
            }
            .setNegativeButton("Batal", null).show()
    }

    private fun <T> work(task: () -> T, done: (T) -> Unit) {
        thread {
            val result = runCatching(task)
            runOnUiThread {
                result.onSuccess(done).onFailure { add.isEnabled = true; status.text = "Error: $it" }
            }
        }
    }

    private fun step(s: String) = runOnUiThread { status.text = s }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
