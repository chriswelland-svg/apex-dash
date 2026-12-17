package com.apexdash

import android.app.Application
import com.apexdash.data.PerfStore
import com.apexdash.data.RecordStore
import com.apexdash.data.RoadStore
import com.apexdash.data.SessionStore
import com.apexdash.data.SettingsStore
import com.apexdash.data.TrackStore
import com.apexdash.service.AutoStrip
import com.apexdash.service.EngineHost
import com.apexdash.service.NowPlayingSource
import com.apexdash.service.Voice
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
    lateinit var records: RecordStore
        private set
    lateinit var roads: RoadStore
        private set
    lateinit var nowPlaying: NowPlayingSource
        private set
    lateinit var strip: AutoStrip
        private set
    lateinit var voice: Voice
        private set
    lateinit var host: EngineHost
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        sessions = SessionStore(File(filesDir, "sessions"))
        tracks = TrackStore(File(filesDir, "tracks"))
        perf = PerfStore(File(filesDir, "perf.json"))
        records = RecordStore(File(filesDir, "records.json"), sessions)
        roads = RoadStore(File(filesDir, "roads.bin"), sessions)
        nowPlaying = NowPlayingSource(this)
        strip = AutoStrip(this)
        host = EngineHost(this)
        voice = Voice(this) { host.showMessage("No voice engine on this head unit. Install Google Speech Services to hear callouts.") }
        records.start()
    }
}
