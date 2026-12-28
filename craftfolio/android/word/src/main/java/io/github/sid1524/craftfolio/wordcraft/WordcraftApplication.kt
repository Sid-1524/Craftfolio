// Modified for Craftfolio integration from wordcraft-android; see CRAFTFOLIO-INTEGRATION.md.
package io.github.sid1524.craftfolio.wordcraft

import android.app.Application
import android.system.Os
import io.github.sid1524.craftfolio.wordcraft.core.MobileSession
import io.github.sid1524.craftfolio.wordcraft.core.initLogging
import io.github.sid1524.craftfolio.wordcraft.engine.Engine
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

class WordcraftApplication private constructor(private val app: Application) {
    companion object {
        @Volatile private var instance: WordcraftApplication? = null
        fun get(app: Application): WordcraftApplication = instance ?: synchronized(this) {
            instance ?: WordcraftApplication(app).also { instance = it }
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The engine, loaded once per process on a background thread and shared by the screens. */
    val engine: Deferred<Result<Engine>> by lazy {
        scope.async {
            runCatching {
                // Rust's home and temporary folder on Android are not the app's own: point them at
                // it before the library first reads them (it can't set them itself). The engine
                // also looks for fonts in HOME/.fonts, where the app puts the ones it ships.
                installDocumentFonts(File(app.filesDir, ".fonts"))
                Os.setenv("HOME", app.filesDir.absolutePath, true)
                Os.setenv("TMPDIR", app.cacheDir.absolutePath, true)
                initLogging()
                val session = MobileSession()
                session.start(Locale.getDefault().toLanguageTag())
                Engine(session)
            }
        }
    }

    /**
     * The fonts the app ships for documents (app.assets/docfonts, open fonts with the widths of the
     * ones Word documents ask for), copied where the engine looks for them; again only when a file
     * changed.
     */
    private fun installDocumentFonts(dir: File) {
        dir.mkdirs()
        val names = runCatching { app.assets.list("docfonts") }.getOrNull().orEmpty()
        for (name in names) {
            val dest = File(dir, name)
            runCatching {
                val size = app.assets.openFd("docfonts/$name").use { it.length }
                if (dest.isFile && dest.length() == size) return@runCatching
                app.assets.open("docfonts/$name").use { input -> dest.outputStream().use { input.copyTo(it) } }
            }.recoverCatching {
                // compressed app.assets have no file descriptor: copy unconditionally
                if (!dest.isFile) app.assets.open("docfonts/$name").use { input -> dest.outputStream().use { input.copyTo(it) } }
            }
        }
    }
}
