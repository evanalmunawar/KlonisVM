package klonisvm.evanalmunawar.my.id

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

object Updater {
    fun check(activity: Activity) {
        if (BuildConfig.REPO.isEmpty()) return toast(activity, "Updater mati: nama repo kosong di APK ini")
        val app = activity.applicationContext
        Notif.setup(app)
        UpdateJob.schedule(app)
        thread {
            runCatching {
                val update = latest()
                activity.runOnUiThread {
                    if (update == null) return@runOnUiThread toast(app, "Sudah versi terbaru (build ${BuildConfig.VERSION_CODE})")
                    val (build, changes) = update
                    Notif.show(app, 1, "Update tersedia (build $build)", changes)
                    if (activity.isDestroyed) return@runOnUiThread
                    AlertDialog.Builder(activity)
                        .setTitle("Update tersedia (build $build)")
                        .setMessage(changes)
                        .setPositiveButton("Update") { _, _ ->
                            download(activity, "$base/app-${Build.SUPPORTED_ABIS[0]}-release.apk")
                        }
                        .setNegativeButton("Nanti", null)
                        .show()
                }
            }.onFailure { e -> activity.runOnUiThread { toast(app, "Cek update gagal: $e") } }
        }
    }

    private val base get() = "https://github.com/${BuildConfig.REPO}/releases/download/develop"

    /** null kalau sudah versi terbaru. Jangan dipanggil di main thread. */
    fun latest(): Pair<Int, String>? {
        val json = JSONObject(open("$base/update.json").inputStream.bufferedReader().use { it.readText() })
        val build = json.getInt("build")
        if (build <= BuildConfig.VERSION_CODE) return null
        val list = json.getJSONArray("changes")
        return build to (0 until minOf(list.length(), 8))
            .joinToString("\n") { "- " + list.getJSONObject(it).getString("title") }
    }

    private fun download(activity: Activity, url: String) {
        val app = activity.applicationContext
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            toast(app, "Izinkan instal aplikasi, lalu buka ulang KlonisVM")
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${app.packageName}")))
            return
        }
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
        val info = TextView(activity).apply { text = "Menghubungkan..." }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Mengunduh update")
            .setView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                val p = (24 * resources.displayMetrics.density).toInt()
                setPadding(p, p / 2, p, p)
                addView(bar, -1, -2)
                addView(info)
            })
            .setCancelable(false)
            .show()
        thread {
            val result = runCatching {
                install(app, url) { done, total ->
                    activity.runOnUiThread {
                        val mb = "%.1f MB".format(done / 1048576f)
                        if (total > 0) {
                            bar.isIndeterminate = false
                            bar.progress = (done * 100 / total).toInt()
                            info.text = "${bar.progress}%  $mb dari ${"%.1f MB".format(total / 1048576f)}"
                        } else info.text = mb
                    }
                }
            }
            activity.runOnUiThread {
                if (!activity.isDestroyed) dialog.dismiss()
                result.onFailure { toast(app, "Update gagal: $it") }
            }
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000
        readTimeout = 30000
    }

    private fun install(context: Context, url: String, progress: (Long, Long) -> Unit) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= 31) {
            // Android tetap bisa meminta konfirmasi kalau syaratnya tidak terpenuhi
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("update.apk", 0, -1).use { out ->
                val connection = open(url)
                val total = connection.contentLength.toLong()
                connection.inputStream.use { input ->
                    val buffer = ByteArray(65536)
                    var done = 0L
                    var shown = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (done - shown >= 262144 || done == total) {
                            shown = done
                            progress(done, total)
                        }
                    }
                }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val result = PendingIntent.getBroadcast(
                context, id, Intent(context, InstallReceiver::class.java), flags)
            session.commit(result.intentSender)
        }
    }

    fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}

class InstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let {
                    context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> Updater.toast(context,
                "Update gagal: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        }
    }
}
