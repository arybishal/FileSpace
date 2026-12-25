package com.arybishal.filespace

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class FileSpaceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // No startup services, notifications or background work in Step 2.
        // Guarded so nothing non-essential can ever crash launch.
        runCatching { /* reserved for future guarded init */ }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { enableEdgeToEdge() }
        setContent { FileSpaceRoot() }
    }
}
