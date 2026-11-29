package com.apexdash

import android.app.Application
import com.apexdash.data.PerfStore
import com.apexdash.data.SessionStore
import com.apexdash.data.SettingsStore
import com.apexdash.data.TrackStore
import com.apexdash.service.EngineHost
import java.io.File

class ApexApp : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var sessions: SessionStore
        private set
    lateinit var tracks: TrackStore
        private set
    lateinit var perf: PerfStore
        private set
    lateinit var host: EngineHost
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        sessions = SessionStore(File(filesDir, "sessions"))
        tracks = TrackStore(File(filesDir, "tracks"))
        perf = PerfStore(File(filesDir, "perf.json"))
        host = EngineHost(this)
    }
}
