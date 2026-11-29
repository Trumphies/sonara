package com.sonara.app

import android.app.Application
import com.sonara.app.data.CrashReportStore
import com.sonara.app.data.JamSessionManager
import com.sonara.app.data.LocalStore
import com.sonara.app.data.SyncManager
import com.sonara.app.player.PlayerManager
import com.sonara.app.player.WebEmbedPlayer

class SonaraApplication : Application() {
    lateinit var store: LocalStore
        private set
    lateinit var player: PlayerManager
        private set
    lateinit var embedPlayer: WebEmbedPlayer
        private set

    lateinit var sync: SyncManager
        private set

    lateinit var jam: JamSessionManager
        private set

    val pendingJamCode = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    val pendingYtmVideoId = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    override fun onCreate() {
        CrashReportStore.install(this)
        super.onCreate()
        store = LocalStore(this)
        embedPlayer = WebEmbedPlayer(this)
        player = PlayerManager(this, store, embedPlayer)
        sync = SyncManager(this, store)
        jam = JamSessionManager(this, player, sync)
        player.jamActiveProvider = { jam.uiState.value.active }
    }
}
