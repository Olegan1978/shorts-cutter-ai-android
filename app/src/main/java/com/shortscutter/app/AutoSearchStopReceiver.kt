package com.shortscutter.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager

class AutoSearchStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(AutoSearchWorker.UNIQUE_WORK)
    }
}
