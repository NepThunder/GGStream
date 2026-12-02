package com.ggstream.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ggstream.BroadcastItem
import com.ggstream.SavedBroadcast
import com.ggstream.YouTubeLiveManager
import com.ggstream.data.repository.YouTubeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LivestreamSetupUiState(
    val selectedTab: Int = 0,
    val editingBroadcast: BroadcastItem? = null,
    val title: String = "",
    val description: String = "",
    val privacy: String = YouTubeLiveManager.PRIVACY_PUBLIC,
    val thumbnailUri: Uri? = null,
    val creating: Boolean = false,
    val error: String? = null,
    val broadcasts: List<BroadcastItem>? = null,
    val loadingBroadcasts: Boolean = true,
    val broadcastsError: String? = null,
    val selectingId: String? = null,
    val broadcastToDelete: BroadcastItem? = null,
    val deletingId: String? = null
)

class LivestreamSetupViewModel(
    application: Application,
    private val mainViewModel: MainViewModel
) : AndroidViewModel(application) {
    private val youTube = YouTubeRepository(application)

    private val _uiState = MutableStateFlow(LivestreamSetupUiState())
    val uiState: StateFlow<LivestreamSetupUiState> = _uiState.asStateFlow()

    fun loadBroadcasts() {
        viewModelScope.launch {
            val result = youTube.listScheduledBroadcasts()
            _uiState.update { current ->
                var next = current.copy(loadingBroadcasts = false)
                result.onSuccess { next = next.copy(broadcasts = it) }
                result.onFailure {
                    next = next.copy(broadcastsError = it.message ?: "Could not load your livestreams.")
                }
                next
            }
        }
    }

    fun setTitle(title: String) {
        _uiState.update { it.copy(title = title.take(100)) }
    }

    fun setDescription(description: String) {
        _uiState.update { it.copy(description = description.take(5000)) }
    }

    fun setPrivacy(privacy: String) {
        _uiState.update { it.copy(privacy = privacy) }
    }

    fun setThumbnailUri(uri: Uri?) {
        _uiState.update { it.copy(thumbnailUri = uri, error = null) }
    }

    // Tapping the form tab always opens a fresh create form — no stream
    // is loaded into it until Change is tapped on a stream.
    fun selectTab(tab: Int) {
        _uiState.update { current ->
            if (tab == 1 && current.selectedTab != 1) {
                current.copy(
                    editingBroadcast = null,
                    title = "",
                    description = "",
                    privacy = YouTubeLiveManager.PRIVACY_PUBLIC,
                    thumbnailUri = null,
                    selectedTab = tab
                )
            } else {
                current.copy(selectedTab = tab)
            }
        }
    }

    fun selectForChange(item: BroadcastItem) {
        _uiState.update {
            it.copy(
                editingBroadcast = item,
                selectedTab = 1,
                error = null,
                title = item.snippet?.title ?: "",
                description = item.snippet?.description ?: "",
                privacy = item.status?.privacyStatus ?: YouTubeLiveManager.PRIVACY_PUBLIC,
                thumbnailUri = null
            )
        }
    }

    fun useBroadcast(item: BroadcastItem) {
        _uiState.update { it.copy(selectingId = item.id, error = null) }
        viewModelScope.launch {
            val result = youTube.useExistingBroadcast(item)
            _uiState.update { it.copy(selectingId = null) }
            result.onSuccess { mainViewModel.onBroadcastSaved(it) }
            result.onFailure {
                _uiState.update { current ->
                    current.copy(error = it.message ?: "Could not use this livestream.")
                }
            }
        }
    }

    fun requestDelete(item: BroadcastItem) {
        _uiState.update { it.copy(broadcastToDelete = item) }
    }

    fun cancelDelete() {
        _uiState.update { it.copy(broadcastToDelete = null) }
    }

    fun confirmDelete() {
        val item = _uiState.value.broadcastToDelete ?: return
        val id = item.id ?: run {
            _uiState.update { it.copy(broadcastToDelete = null) }
            return
        }
        _uiState.update { it.copy(broadcastToDelete = null, deletingId = id, error = null) }
        viewModelScope.launch {
            val result = youTube.deleteLivestream(item)
            _uiState.update { it.copy(deletingId = null) }
            result.onSuccess {
                val wasEditing = _uiState.value.editingBroadcast?.id == id
                _uiState.update { current ->
                    var next = current.copy(
                        broadcasts = current.broadcasts?.filterNot { it.id == id }
                    )
                    if (wasEditing) {
                        next = next.copy(
                            editingBroadcast = null,
                            title = "",
                            description = "",
                            privacy = YouTubeLiveManager.PRIVACY_PUBLIC,
                            thumbnailUri = null
                        )
                    }
                    next
                }
                mainViewModel.onBroadcastDeleted(id)
            }
            result.onFailure {
                _uiState.update { current ->
                    current.copy(error = it.message ?: "Could not delete this livestream.")
                }
            }
        }
    }

    // Reads the picked thumbnail (if any) on IO. Returns null on failure
    // (error is already set); (null, null) means no thumbnail was picked.
    private suspend fun loadThumbnail(): Pair<ByteArray?, String?>? {
        val uri = _uiState.value.thumbnailUri ?: return null to null
        val (bytes, mime) = withContext(Dispatchers.IO) {
            readThumbnailBytes(getApplication(), uri)
        }
        if (bytes == null) {
            _uiState.update { it.copy(error = "Could not read the thumbnail image.") }
            return null
        }
        if (bytes.size > 50 * 1024 * 1024) {
            _uiState.update { it.copy(error = "Thumbnail must be under 50 MB.") }
            return null
        }
        return bytes to mime
    }

    // Bottom button of the form tab. Create mode (editingBroadcast == null)
    // creates a new livestream and makes it the current one. Change mode
    // updates the edited stream: if it is the current one the screen
    // closes with it saved; any other stream just updates in the list.
    fun submit() {
        if (_uiState.value.creating) return
        _uiState.update { it.copy(creating = true, error = null) }
        viewModelScope.launch {
            val thumb = loadThumbnail()
            if (thumb == null) {
                _uiState.update { it.copy(creating = false) }
                return@launch
            }
            val (thumbBytes, thumbMime) = thumb
            val editing = _uiState.value.editingBroadcast
            val saved = mainViewModel.uiState.value.savedBroadcast
            val form = _uiState.value
            val result = if (editing != null && editing.id != null) {
                val base = if (editing.id == saved?.id) {
                    saved!!
                } else {
                    SavedBroadcast(
                        id = editing.id,
                        title = editing.snippet?.title?.ifBlank { null }
                            ?: YouTubeLiveManager.DEFAULT_TITLE,
                        description = editing.snippet?.description ?: "",
                        privacyStatus = editing.status?.privacyStatus
                            ?: YouTubeLiveManager.PRIVACY_PUBLIC,
                        rtmpUrl = "",
                        streamKey = "",
                        liveChatId = editing.snippet?.liveChatId
                    )
                }
                youTube.updateLivestream(
                    broadcast = base,
                    title = form.title,
                    description = form.description,
                    privacyStatus = form.privacy,
                    thumbnailBytes = thumbBytes,
                    thumbnailMime = thumbMime
                )
            } else {
                youTube.createLivestream(
                    title = form.title,
                    description = form.description,
                    privacyStatus = form.privacy,
                    thumbnailBytes = thumbBytes,
                    thumbnailMime = thumbMime
                )
            }
            _uiState.update { it.copy(creating = false) }
            result.onSuccess { updated ->
                if (editing != null) {
                    if (editing.id == mainViewModel.uiState.value.savedBroadcast?.id) {
                        mainViewModel.onBroadcastSaved(updated)
                    } else {
                        _uiState.update { current ->
                            current.copy(
                                broadcasts = current.broadcasts?.map { item ->
                                    if (item.id == updated.id) {
                                        item.copy(
                                            snippet = item.snippet?.copy(
                                                title = updated.title,
                                                description = updated.description
                                            ),
                                            status = item.status?.copy(
                                                privacyStatus = updated.privacyStatus
                                            )
                                        )
                                    } else {
                                        item
                                    }
                                },
                                editingBroadcast = null,
                                selectedTab = 0,
                                title = "",
                                description = "",
                                privacy = YouTubeLiveManager.PRIVACY_PUBLIC,
                                thumbnailUri = null
                            )
                        }
                    }
                } else {
                    mainViewModel.onBroadcastSaved(updated)
                }
            }
            result.onFailure {
                _uiState.update { current ->
                    current.copy(
                        error = it.message ?: if (editing != null) {
                            "Could not update the livestream."
                        } else {
                            "Could not create the livestream."
                        }
                    )
                }
            }
        }
    }
}

private fun readThumbnailBytes(context: Context, uri: Uri): Pair<ByteArray?, String?> {
    return try {
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        bytes to mime
    } catch (_: Exception) {
        null to null
    }
}

class LivestreamSetupViewModelFactory(
    private val application: Application,
    private val mainViewModel: MainViewModel
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LivestreamSetupViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return LivestreamSetupViewModel(application, mainViewModel) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
