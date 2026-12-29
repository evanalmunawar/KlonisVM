package klonisvm.evanalmunawar.my.id

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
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
        thread {
            runCatching {
                val base = "https://github.com/${BuildConfig.REPO}/releases/download/develop"
                val json = JSONObject(open("$base/update.json").inputStream.bufferedReader().use { it.readText() })
                val build = json.getInt("build")
                if (build <= BuildConfig.VERSION_CODE) {
                    activity.runOnUiThread { toast(app, "Sudah versi terbaru (build ${BuildConfig.VERSION_CODE})") }
                    return@thread
                }
                val list = json.getJSONArray("changes")
                val changes = (0 until minOf(list.length(), 8))
                    .joinToString("\n") { "- " + list.getJSONObject(it).getString("title") }
                activity.runOnUiThread {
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

    private fun download(activity: Activity, url: String) {
        val app = activity.applicationContext
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            toast(app, "Izinkan instal aplikasi, lalu buka ulang KlonisVM")
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${app.packageName}")))
            return
        }
        toast(app, "Mengunduh update...")
        thread {
            runCatching { install(app, url) }
                .onFailure { e -> activity.runOnUiThread { toast(app, "Update gagal: $e") } }
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000
        readTimeout = 30000
    }

    private fun install(context: Context, url: String) {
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
                open(url).inputStream.use { it.copyTo(out) }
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
