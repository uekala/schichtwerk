package de.uekala.schichtwerk

import android.app.Application
import de.uekala.schichtwerk.bg.Notifier
import de.uekala.schichtwerk.bg.PrintCheckWorker
import de.uekala.schichtwerk.data.Heimnetz

class SchichtwerkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Heimnetz.init(this)
        Notifier.ensureChannels(this)
        PrintCheckWorker.schedule(this)
    }
}
