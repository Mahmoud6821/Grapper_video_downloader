package app.grabber

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.room.Room
import app.grabber.data.GrabberDb
import app.grabber.engine.Engine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class GrabberApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: GrabberDb by lazy {
        Room.databaseBuilder(this, GrabberDb::class.java, "grabber.db").build()
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        Engine.start(this, scope)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW)
        )
    }

    companion object {
        const val CHANNEL_ID = "downloads"
        lateinit var instance: GrabberApp
            private set
    }
}
