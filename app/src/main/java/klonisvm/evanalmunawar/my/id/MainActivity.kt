package klonisvm.evanalmunawar.my.id

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.*
import top.niunaijun.blackbox.BlackBoxCore
import kotlin.concurrent.thread

private data class Clone(val pkg: String, val user: Int, val name: String)

class MainActivity : Activity() {
    private val core get() = BlackBoxCore.get()
    private lateinit var list: ListView
    private lateinit var add: Button
    private var clones = listOf<Clone>()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        add = Button(this).apply { text = "+ Gandakan aplikasi"; setOnClickListener { pickApp() } }
        list = ListView(this)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(add)
            addView(list)
        })
        list.setOnItemClickListener { _, _, i, _ ->
            val c = clones[i]
            work({ core.launchApk(c.pkg, c.user) }) { if (!it) toast("Gagal membuka ${c.name}") }
        }
        list.setOnItemLongClickListener { _, _, i, _ -> confirmDelete(clones[i]); true }
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() = work({
        core.users.flatMap { u ->
            core.getInstalledApplications(0, u.id).map {
                Clone(it.packageName, u.id, "${label(it.packageName)} ${u.id + 1}")
            }
        }.sortedBy { it.name }
    }) {
        clones = it
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, it.map { c -> c.name })
    }

    private fun label(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    private fun pickApp() {
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(main, 0)
            .map { it.activityInfo.packageName }
            .filter { it != packageName }.distinct()
            .map { it to label(it) }.sortedBy { it.second.lowercase() }
        AlertDialog.Builder(this).setTitle("Pilih aplikasi")
            .setItems(apps.map { it.second }.toTypedArray()) { _, i -> duplicate(apps[i].first) }
            .show()
    }

    private fun duplicate(pkg: String) {
        add.isEnabled = false
        work({
            // slot kosong pertama untuk aplikasi ini
            val user = generateSequence(0) { it + 1 }.first { !core.isInstalled(pkg, it) }
            if (core.users.none { it.id == user }) core.createUser(user)
            val r = core.installPackageAsUser(pkg, user)
            if (r.success) "Berhasil digandakan" else "Gagal: ${r.msg}"
        }) { add.isEnabled = true; toast(it); refresh() }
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
                result.onSuccess(done).onFailure { add.isEnabled = true; toast("Error: ${it.message}") }
            }
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
