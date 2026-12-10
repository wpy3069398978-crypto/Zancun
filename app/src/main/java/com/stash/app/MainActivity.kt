package com.stash.app

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.stash.app.ui.StashApp

open class MainActivity : ComponentActivity() {
    private val model: StashViewModel by viewModels()
    protected open val shared = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        if(shared) model.receiveShare(intent)
        else if(savedInstanceState == null) model.requestedItem.value = intent.getStringExtra("itemId")
        setContent { StashApp(model, this, shared) }
    }
    override fun onResume() { super.onResume(); model.refresh() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); if(!shared) model.requestedItem.value = intent.getStringExtra("itemId") }
}
class ShareActivity : MainActivity() { override val shared = true }
