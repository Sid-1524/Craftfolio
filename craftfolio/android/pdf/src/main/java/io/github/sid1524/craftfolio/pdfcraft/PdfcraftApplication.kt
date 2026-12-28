// Modified for Craftfolio integration from pdfcraft-android; see CRAFTFOLIO-INTEGRATION.md.
package io.github.sid1524.craftfolio.pdfcraft

import android.app.Application
import android.content.ComponentCallbacks2
import io.github.sid1524.craftfolio.pdfcraft.engine.Engine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

open class PdfcraftApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The engine, loaded once per process on a background thread and shared by the activities. */
    private val engineHolder = lazy { scope.async { runCatching { Engine.open() } } }
    val engine: Deferred<Result<Engine>> by engineHolder

    override fun onCreate() {
        super.onCreate()
        initText(this)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && engineHolder.isInitialized() && engine.isCompleted) {
            engine.getCompleted().getOrNull()?.trimMemory()
        }
    }
}
