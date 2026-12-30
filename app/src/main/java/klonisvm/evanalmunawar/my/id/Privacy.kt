package klonisvm.evanalmunawar.my.id

import android.app.Application
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.security.SecureRandom
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback

/** Android ID acak untuk tiap app di tiap slot. Berjalan di dalam proses klon. */
object Privacy : AppLifecycleCallback() {
    override fun beforeApplicationOnCreate(
        packageName: String, processName: String, application: Application, userId: Int
    ) {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            runCatching { Compat.fixRoleService(packageName, BuildConfig.APPLICATION_ID) }
                .onFailure { Log.e("KlonisVM", "Tambalan role gagal: $packageName", it) }
        }
        runCatching { replaceAndroidId(application) }
            .onFailure { Log.e("KlonisVM", "Android ID gagal diganti: $packageName", it) }
    }

    private fun loadId(app: Application): String {
        // tersimpan di data klon, jadi ikut hilang saat klon dihapus
        val file = File(app.filesDir.apply { mkdirs() }, ".klonis_id")
        if (file.exists()) file.readText().takeIf { it.length == 16 }?.let { return it }
        val id = ByteArray(8).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        file.writeText(id)
        return id
    }

    private fun field(owner: Class<*>, name: String) =
        owner.getDeclaredField(name).apply { isAccessible = true }

    private fun replaceAndroidId(app: Application) {
        val id = loadId(app)
        // panggil sekali supaya provider Settings terisi
        Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID)

        val cache = field(Settings.Secure::class.java, "sNameValueCache").get(null)!!
        val holder = field(cache.javaClass, "mProviderHolder").get(cache)!!
        val providerField = field(holder.javaClass, "mContentProvider")
        val real = providerField.get(holder)!!
        val iface = Class.forName("android.content.IContentProvider")
        val fake = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args ->
            val a = args ?: emptyArray()
            if (method.name == "call" && "GET_secure" in a && Settings.Secure.ANDROID_ID in a) {
                Bundle().apply { putString("value", id) }
            } else {
                try {
                    method.invoke(real, *a)
                } catch (e: InvocationTargetException) {
                    throw e.targetException
                }
            }
        }
        providerField.set(holder, fake)
        // buang nilai asli yang sudah telanjur di-cache
        (field(cache.javaClass, "mValues").get(cache) as MutableMap<*, *>).clear()

        val now = Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID)
        Log.i("KlonisVM", if (now == id) "Android ID slot aktif" else "Android ID slot TIDAK aktif")
    }
}
