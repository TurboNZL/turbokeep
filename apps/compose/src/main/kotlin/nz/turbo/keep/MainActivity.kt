package nz.turbo.keep

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import nz.turbo.keep.ui.App

class MainActivity : ComponentActivity() {
    private val store: Store by viewModels()
    private var seen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(store) }
    }

    // a change made elsewhere shows when you come back
    override fun onResume() { super.onResume(); if (seen && store.connected) store.refresh(); seen = true }
    override fun onStop() { store.flush(); super.onStop() }
}
