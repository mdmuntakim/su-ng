package com.android.su.core.base

import android.app.job.JobService
import android.content.Context
import com.android.su.core.patch

abstract class BaseJobService : JobService() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.patch())
    }
}
