package com.local.simpletimetable.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.local.simpletimetable.SimpleTimetableApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? SimpleTimetableApp
                if (app != null) {
                    app.container.refreshExternalSurfaces()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
