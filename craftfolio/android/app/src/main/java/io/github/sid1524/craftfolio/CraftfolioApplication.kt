package io.github.sid1524.craftfolio

import android.app.Activity
import android.app.Application
import android.os.Bundle
import io.github.sid1524.craftfolio.pdfcraft.PdfcraftApplication
import java.util.WeakHashMap

/** Tracks active editors so a second external open cannot replace an unsaved engine session. */
class CraftfolioApplication : PdfcraftApplication() {
    companion object {
        private val editors = WeakHashMap<Activity, Boolean>()
        fun hasOpenEditor(): Boolean = synchronized(editors) {
            editors.keys.any { !it.isFinishing && !it.isDestroyed }
        }
        private val editorNames = setOf(
            "io.github.sid1524.craftfolio.pdfcraft.MainActivity",
            "io.github.sid1524.craftfolio.gridcraft.MainActivity",
            "io.github.sid1524.craftfolio.wordcraft.MainActivity",
            "io.github.sid1524.craftfolio.PresentationActivity",
        )
    }
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                if (activity.javaClass.name in editorNames) synchronized(editors) { editors[activity] = true }
            }
            override fun onActivityDestroyed(activity: Activity) { synchronized(editors) { editors.remove(activity) } }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        })
    }
}
