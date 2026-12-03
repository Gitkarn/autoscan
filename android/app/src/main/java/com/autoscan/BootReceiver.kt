package com.autoscan

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Content-trigger jobs are lost on reboot; re-arm if the user already set the app up. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (prefs(context).contains("last_id")) PhotoJob.schedule(context)
    }
}
