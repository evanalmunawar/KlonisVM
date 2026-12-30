package klonisvm.evanalmunawar.my.id

import android.app.Application
import android.content.Context
import android.util.Log
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.configuration.ClientConfiguration

class App : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        safe { BlackBoxCore.get().closeCodeInit() }
        safe { BlackBoxCore.get().onBeforeMainApplicationAttach(this, base) }
        safe {
            BlackBoxCore.get().doAttachBaseContext(base, object : ClientConfiguration() {
                override fun getHostPackageName(): String = base.packageName
                // kosong = engine tidak mengunggah logcat ke server luar
                override fun getLogSenderChatId(): String = ""
                // tanpa notifikasi "BlackBox Core"; klon bisa lebih cepat dimatikan sistem
                override fun isEnableDaemonService(): Boolean = false
            })
        }
        safe { BlackBoxCore.get().onAfterMainApplicationAttach(this, base) }
        safe { BlackBoxCore.get().addAppLifecycleCallback(Privacy) }
    }

    override fun onCreate() {
        super.onCreate()
        safe { BlackBoxCore.get().doCreate() }
    }

    private fun safe(block: () -> Unit) {
        try { block() } catch (e: Exception) { Log.e("KlonisVM", "init", e) }
    }
}
