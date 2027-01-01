package com.airbattery.app

import android.app.Application
import android.os.Build
import com.airbattery.app.data.AirPodsRepository
import org.lsposed.hiddenapibypass.HiddenApiBypass

class AirBatteryApplication : Application() {
    lateinit var repository: AirPodsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/")
            }
        }
        repository = AirPodsRepository(this)
    }
}
