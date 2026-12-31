package klonisvm.evanalmunawar.my.id

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import android.os.Environment
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import java.io.File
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

private data class Clone(val pkg: String, val user: Int, val name: String, val label: String, val icon: Drawable?)

class MainActivity : Activity() {
    private val PICK_APK = 1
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
        list.setOnItemLongClickListener { _, _, i, _ -> cloneMenu(clones[i]); true }
        if (state == null) Updater.check(this)
        askStorage()
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() = work({
        core.users.flatMap { u ->
            core.getInstalledApplications(0, u.id)
                .filterNot { GmsCore.isGoogleAppOrService(it.packageName) }.map {
                    val info = it.sourceDir?.let { path -> archive(path)?.applicationInfo }
                    val title = info?.loadLabel(packageManager)?.toString() ?: label(it.packageName)
                    Clone(it.packageName, u.id, "$title ${u.id + 1}", title,
                        info?.loadIcon(packageManager) ?: icon(it.packageName))
                }
        }.sortedBy { it.name }
    }) {
        clones = it
        list.adapter = Ui.adapter(it) { c -> tile(c.icon, c.label, c.user) }
    }

    private fun archive(path: String) = packageManager.getPackageArchiveInfo(path, 0)?.apply {
        applicationInfo?.sourceDir = path
        applicationInfo?.publicSourceDir = path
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
            .setNeutralButton("Pasang dari file APK") { _, _ -> pickFile() }
            .show()
    }

    private fun pickFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/vnd.android.package-archive")
        startActivityForResult(intent, PICK_APK)
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data ?: return
        if (request != PICK_APK || result != RESULT_OK) return
        add.isEnabled = false
        status.text = "Membaca file APK..."
        work({ installFile(uri) }) { add.isEnabled = true; status.text = it; refresh() }
    }

    private fun installFile(uri: Uri): String {
        val apk = File(cacheDir, "pasang.apk")
        try {
            contentResolver.openInputStream(uri)!!.use { input -> apk.outputStream().use { input.copyTo(it) } }
            val pkg = archive(apk.path)?.packageName
                ?: return "File ini bukan APK yang bisa dibaca (.apks dan .xapk belum didukung)"
            if (pkg == packageName) return "KlonisVM tidak bisa memasang dirinya sendiri"
            if (!engineReady()) return report("Service engine tidak jalan")
            val user = (0 until 20).firstOrNull { !core.isInstalled(pkg, it) }
                ?: return report("Slot kosong tidak ditemukan")
            if (core.users.none { it.id == user }) core.createUser(user)
            step("Memasang ke slot ${user + 1}...")
            val r = core.installPackageAsUser(apk, user)
            if (!r.success) return "Gagal memasang: ${r.msg}"
            ensureGms(user)
            return "Terpasang di slot ${user + 1}"
        } finally {
            apk.delete()
        }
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
            if (packageManager.getApplicationInfo(pkg, 0).splitSourceDirs != null && r.success) toastUi("APK app ini terpecah, mungkin tidak bisa dibuka")
            if (r.success) { step("4/4 Menyelesaikan..."); ensureGms(user); "Berhasil digandakan" } else "Gagal: ${r.msg}"
        }) { add.isEnabled = true; status.text = "4/4 $it"; refresh() }
    }

    private val prefs get() = getSharedPreferences("klonis", MODE_PRIVATE)
    private fun gmsOn(user: Int) = prefs.getBoolean("gms$user", false)

    // samakan isi slot dengan pilihan pengguna, bawaannya tanpa layanan Google
    private fun ensureGms(user: Int) {
        if (!core.isSupportGms) return
        val installed = core.isInstallGms(user)
        if (gmsOn(user) && !installed) {
            val r = core.installGms(user)
            if (!r.success) toastUi("Layanan Google gagal dipasang: ${r.msg}")
        } else if (!gmsOn(user) && installed) {
            core.uninstallGms(user)
        }
    }

    // tanpa izin ini klon tidak bisa mengunduh atau mengunggah berkas
    private fun askStorage() {
        val storage = android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(storage) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(storage, android.Manifest.permission.READ_EXTERNAL_STORAGE), 2)
        }
        if (Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()) return
        AlertDialog.Builder(this)
            .setTitle("Izinkan akses semua file")
            .setMessage("Dibutuhkan agar aplikasi di dalam klon bisa mengunduh dan mengunggah berkas.")
            .setPositiveButton("Buka pengaturan") { _, _ ->
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")))
            }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private fun cloneMenu(c: Clone) {
        val google = if (gmsOn(c.user)) "Matikan layanan Google" else "Aktifkan layanan Google"
        AlertDialog.Builder(this)
            .setTitle(c.name)
            .setItems(arrayOf("$google (slot ${c.user + 1})", "Hapus klon")) { _, i ->
                if (i == 1) return@setItems confirmDelete(c)
                prefs.edit().putBoolean("gms${c.user}", !gmsOn(c.user)).apply()
                status.text = "Mengatur layanan Google..."
                work({ core.stopPackage(c.pkg, c.user); ensureGms(c.user) }) { status.text = "" }
            }
            .show()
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
        // buffer khusus crash, supaya penyebab utama tidak tertimbun log lain
        val crash = runCatching {
            Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-b", "crash", "-t", "200"))
                .inputStream.bufferedReader().readText()
        }.getOrDefault("")
        runOnUiThread {
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("log", "$reason\n== CRASH ==\n$crash\n== LAIN ==\n$log"))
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

    private fun toastUi(s: String) = runOnUiThread { toast(s) }

    private fun step(s: String) = runOnUiThread { status.text = s }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
