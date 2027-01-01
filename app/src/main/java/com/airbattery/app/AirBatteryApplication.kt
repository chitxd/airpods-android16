package com.airbattery.app

import android.app.Application
import com.airbattery.app.data.AirPodsRepository

class AirBatteryApplication : Application() {
    lateinit var repository: AirPodsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = AirPodsRepository(this)
    }
}
