package com.android.su.core.base

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.android.su.core.patch

open class BaseService : Service() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.patch())
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
