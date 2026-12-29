package com.parkpilot.umbra.ui.harness

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.parkpilot.umbra.data.smb.SmbBrowser
import com.parkpilot.umbra.data.smb.SmbUri
import com.parkpilot.umbra.domain.model.MediaEntry
import com.parkpilot.umbra.domain.model.SmbServer
import com.parkpilot.umbra.domain.repository.SmbServerRepository
import com.parkpilot.umbra.player.PlayerFactory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class HarnessState(
    val screen: Screen = Screen.Form,
    val busy: Boolean = false,
    val error: String? = null,
) {
    sealed interface Screen {
        data object Form : Screen
        data class Folder(val path: String, val entries: List<MediaEntry>) : Screen
        data class Playing(val folder: Folder, val title: String) : Screen
    }
}

@HiltViewModel
class HarnessViewModel @Inject constructor(
    private val servers: SmbServerRepository,
    private val browser: SmbBrowser,
    playerFactory: PlayerFactory,
) : ViewModel() {

    private val _state = MutableStateFlow(HarnessState())
    val state = _state.asStateFlow()

    val player: ExoPlayer = playerFactory.create().apply {
        addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                closePlayer("${error.errorCodeName}: ${error.cause?.message ?: error.message}")
            }
        })
    }

    private var serverId = ""

    fun connect(host: String, share: String, username: String, password: String) {
        if (_state.value.busy) return
        if (host.isBlank() || share.isBlank()) {
            _state.update { it.copy(error = "Enter a server and a share name") }
            return
        }
        val server = SmbServer(
            // A new id each time, so that changed credentials never reuse an old login.
            id = UUID.randomUUID().toString(),
            host = host.trim(),
            share = share.trim().trim('/', '\\'),
            username = username.trim().ifEmpty { null },
            password = password,
        )
        serverId = server.id
        load { servers.save(server); "" }
    }

    fun open(entry: MediaEntry) {
        val folder = _state.value.screen as? HarnessState.Screen.Folder ?: return
        if (entry.isFolder) {
            load { entry.path }
            return
        }
        _state.update { it.copy(screen = HarnessState.Screen.Playing(folder, entry.name), error = null) }
        player.setMediaItem(MediaItem.fromUri(SmbUri.build(serverId, entry.path)))
        player.prepare()
        player.play()
    }

    fun back() {
        when (val screen = _state.value.screen) {
            HarnessState.Screen.Form -> Unit
            is HarnessState.Screen.Playing -> closePlayer(error = null)
            is HarnessState.Screen.Folder ->
                if (screen.path.isEmpty()) {
                    _state.update { it.copy(screen = HarnessState.Screen.Form, error = null) }
                } else {
                    load { screen.path.substringBeforeLast('/', "") }
                }
        }
    }

    private fun closePlayer(error: String?) {
        player.stop()
        player.clearMediaItems()
        _state.update {
            val playing = it.screen as? HarnessState.Screen.Playing ?: return@update it
            it.copy(screen = playing.folder, error = error)
        }
    }

    private fun load(path: suspend () -> String) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val target = path()
                val entries = browser.list(serverId, target)
                _state.update { it.copy(busy = false, screen = HarnessState.Screen.Folder(target, entries)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    override fun onCleared() = player.release()
}
