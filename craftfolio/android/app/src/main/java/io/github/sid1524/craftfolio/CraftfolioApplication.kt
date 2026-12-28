package io.github.sid1524.craftfolio

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.net.Uri
import io.github.sid1524.craftfolio.pdfcraft.PdfcraftApplication
import java.util.WeakHashMap

/** Tracks editor activities so open documents can be resumed without replacing their sessions. */
class CraftfolioApplication : PdfcraftApplication() {
    companion object {
        private val editors = WeakHashMap<Activity, Long>()
        private var resumeOrder = 0L

        private fun Activity.isAvailable() = !isFinishing && !isDestroyed

        fun mostRecentEditor(): Activity? = synchronized(editors) {
            editors.entries.filter { it.key.isAvailable() }.maxByOrNull { it.value }?.key
        }

        fun editorForFile(uri: Uri): Activity? = synchronized(editors) {
            editors.entries.filter { it.key.isAvailable() && it.key.intent?.data == uri }
                .maxByOrNull { it.value }?.key
        }
        /** Android reorders by activity class, so only the most recent instance of that class
         * in the task can be targeted without risking the wrong document. */
        fun canReorderTo(activity: Activity): Boolean = synchronized(editors) {
            editors.entries.filter {
                it.key.isAvailable() && it.key.taskId == activity.taskId && it.key.javaClass == activity.javaClass
            }.maxByOrNull { it.value }?.key === activity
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
                if (activity.javaClass.name in editorNames) synchronized(editors) { editors[activity] = ++resumeOrder }
            }
            override fun onActivityDestroyed(activity: Activity) { synchronized(editors) { editors.remove(activity) } }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) {
                if (activity.javaClass.name in editorNames) synchronized(editors) { editors[activity] = ++resumeOrder }
            }
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        })
    }
}
