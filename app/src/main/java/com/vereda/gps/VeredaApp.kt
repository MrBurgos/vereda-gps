package com.vereda.gps

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.osmdroid.config.Configuration
import java.io.File

class VeredaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Store.init(this)
        try { Declination.load(assets.open("decl.txt").bufferedReader().use { it.readText() }) } catch (_: Exception) { }
        val cfg = Configuration.getInstance()
        cfg.userAgentValue = packageName
        cfg.osmdroidBasePath = File(filesDir, "osmdroid")
        cfg.osmdroidTileCache = File(File(filesDir, "osmdroid"), "tiles")
        cfg.expirationOverrideDuration = 1000L * 60 * 60 * 24 * 365   // los mapas guardados no caducan
        AppState.init()
        Recorder.init()
    }

    companion object {
        lateinit var instance: VeredaApp
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}
