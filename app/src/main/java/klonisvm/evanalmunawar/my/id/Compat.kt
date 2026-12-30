package klonisvm.evanalmunawar.my.id

import android.os.Build
import android.os.IBinder
import android.util.Log
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/** Tambalan untuk layanan sistem yang belum ditangani engine. Berjalan di proses klon. */
object Compat {
    private var done = false

    /**
     * RoleManager menolak nama paket klon karena uid-nya milik KlonisVM.
     * Nama paket klon diganti nama KlonisVM sebelum diteruskan ke sistem.
     */
    fun fix(clonePackage: String, hostPackage: String) {
        if (done) return
        done = true
        runCatching { skipServiceGroup() }
            .onFailure { Log.e("KlonisVM", "Tambalan updateServiceGroup gagal", it) }
        if (Build.VERSION.SDK_INT >= 29) {
            wrap("role", "android.app.role.IRoleManager", clonePackage, hostPackage)
        }
        wrap("appwidget", "com.android.internal.appwidget.IAppWidgetService", clonePackage, hostPackage)
    }

    /**
     * Engine membungkus koneksi service, jadi sistem tidak mengenali koneksi yang dikirim
     * updateServiceGroup (dipakai Gecko). Isinya hanya petunjuk prioritas, aman dilewati.
     */
    private fun skipServiceGroup() {
        val manager = Class.forName("android.app.ActivityManager")
        // panggil dulu supaya singleton terisi
        manager.getDeclaredMethod("getService").apply { isAccessible = true }.invoke(null)
        val singleton = manager.getDeclaredField("IActivityManagerSingleton")
            .apply { isAccessible = true }.get(null)!!
        val field = Class.forName("android.util.Singleton")
            .getDeclaredField("mInstance").apply { isAccessible = true }
        val real = field.get(singleton)!!
        val iface = Class.forName("android.app.IActivityManager")
        field.set(singleton, Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args ->
            if (method.name == "updateServiceGroup") null else call(method, real, args)
        })
    }

    @Suppress("UNCHECKED_CAST")
    private fun wrap(name: String, ifaceName: String, clonePackage: String, hostPackage: String) {
        val serviceManager = Class.forName("android.os.ServiceManager")
        val binder = serviceManager.getMethod("getService", String::class.java)
            .invoke(null, name) as IBinder? ?: return
        val iface = Class.forName(ifaceName)
        val real = Class.forName("$ifaceName\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!

        val fakeService = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args ->
            val a = args?.map { if (it == clonePackage) hostPackage else it }?.toTypedArray()
            // pratinjau widget ditolak untuk paket klon, lewati saja
            if (method.name == "setWidgetPreview") false else call(method, real, a)
        }
        val fakeBinder = Proxy.newProxyInstance(
            IBinder::class.java.classLoader, arrayOf(IBinder::class.java)
        ) { _, method, args ->
            if (method.name == "queryLocalInterface") fakeService else call(method, binder, args)
        } as IBinder

        val cache = serviceManager.getDeclaredField("sCache").apply { isAccessible = true }
        (cache.get(null) as MutableMap<String, IBinder>)[name] = fakeBinder
    }

    private fun call(method: Method, target: Any, args: Array<out Any?>?): Any? = try {
        method.invoke(target, *(args ?: emptyArray()))
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
}
