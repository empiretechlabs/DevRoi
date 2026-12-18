package com.ng.empiretechlabs.devroi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reschedule the daily GitHub update check after reboot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            SelfUpdate.schedule(context.applicationContext)
        }
    }
}
