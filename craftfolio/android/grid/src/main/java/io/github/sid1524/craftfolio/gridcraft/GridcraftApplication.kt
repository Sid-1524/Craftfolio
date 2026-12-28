// Modified for Craftfolio integration from gridcraft-android; see CRAFTFOLIO-INTEGRATION.md.
package io.github.sid1524.craftfolio.gridcraft

import android.app.Application
import android.system.Os
import io.github.sid1524.craftfolio.gridcraft.core.MobileSession
import io.github.sid1524.craftfolio.gridcraft.engine.Engine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

class GridcraftApplication private constructor(private val app: Application) {
    companion object {
        @Volatile private var instance: GridcraftApplication? = null
        fun get(app: Application): GridcraftApplication = instance ?: synchronized(this) {
            instance ?: GridcraftApplication(app).also { instance = it }
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The engine, loaded once per process on a background thread and shared by the screens. */
    val engine: Deferred<Result<Engine>> by lazy {
        scope.async {
            runCatching {
                // Rust's home and temporary folder on Android are not the app's own: point them at
                // it before the library first reads them (it can't set them itself)
                Os.setenv("HOME", app.filesDir.absolutePath, true)
                Os.setenv("TMPDIR", app.cacheDir.absolutePath, true)
                Engine(MobileSession())
            }
        }
    }
}
