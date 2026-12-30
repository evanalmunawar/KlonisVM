package klonisvm.evanalmunawar.my.id

import android.os.IBinder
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
    @Suppress("UNCHECKED_CAST")
    fun fixRoleService(clonePackage: String, hostPackage: String) {
        if (done) return
        val serviceManager = Class.forName("android.os.ServiceManager")
        val binder = serviceManager.getMethod("getService", String::class.java)
            .invoke(null, "role") as IBinder? ?: return
        val iface = Class.forName("android.app.role.IRoleManager")
        val real = Class.forName("android.app.role.IRoleManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!

        val fakeService = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args ->
            val a = args?.map { if (it == clonePackage) hostPackage else it }?.toTypedArray()
            call(method, real, a)
        }
        val fakeBinder = Proxy.newProxyInstance(
            IBinder::class.java.classLoader, arrayOf(IBinder::class.java)
        ) { _, method, args ->
            if (method.name == "queryLocalInterface") fakeService else call(method, binder, args)
        } as IBinder

        val cache = serviceManager.getDeclaredField("sCache").apply { isAccessible = true }
        (cache.get(null) as MutableMap<String, IBinder>)["role"] = fakeBinder
        done = true
    }

    private fun call(method: Method, target: Any, args: Array<out Any?>?): Any? = try {
        method.invoke(target, *(args ?: emptyArray()))
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
}
