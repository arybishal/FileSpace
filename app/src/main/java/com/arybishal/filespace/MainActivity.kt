package com.arybishal.filespace

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class FileSpaceApp : Application() {
    companion object {
        /** Set by the Compose root; sheds bounded caches under
         *  memory pressure (Batch D). Guarded: trim must never crash. */
        @Volatile var trimHandler: ((Int) -> Unit)? = null
    }
    override fun onCreate() {
        super.onCreate()
        // No startup services, notifications or background work in Step 2.
        // Guarded so nothing non-essential can ever crash launch.
        runCatching { /* reserved for future guarded init */ }
    }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { trimHandler?.invoke(level) }
        runCatching { ThumbCache.trim(level) }
    }
    override fun onLowMemory() {
        super.onLowMemory()
        runCatching {
            trimHandler?.invoke(
                android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { FileSpaceApp.trimHandler?.invoke(level) }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { enableEdgeToEdge() }
        setContent { FileSpaceRoot() }
    }
}
