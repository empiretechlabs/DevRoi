package com.ng.empiretechlabs.devroi

import android.app.Application
import android.util.Log

class DevRoiApp : Application() {
    lateinit var store: ConnectionStore
        private set
    lateinit var mongo: MongoSession
        private set

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            Log.e("DevRoi", "Uncaught on ${thread.name}", error)
            // Swallow crashes from MongoDB driver helper threads so Connect cannot kill the UI process.
            val name = thread.name.orEmpty()
            if (name.contains("mongo", ignoreCase = true) ||
                name.contains("cluster", ignoreCase = true) ||
                name.contains("SCRAM", ignoreCase = true) ||
                name.startsWith("Keep-Alive")
            ) {
                return@setDefaultUncaughtExceptionHandler
            }
            previous?.uncaughtException(thread, error)
        }
        AndroidDns.ensureConfigured()
        store = ConnectionStore(this)
        mongo = MongoSession()
        SelfUpdate.schedule(this)
        SelfUpdate.load(this)
    }
}
