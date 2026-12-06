package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AppUiLanguage
import com.example.core.OutputMode
import com.example.core.TargetLanguage
import com.example.core.stringsFor
import com.example.data.local.DubifyDatabase
import com.example.data.local.LanguagePreferences
import com.example.data.model.DubbedMediaItem
import com.example.data.model.PipelineStage
import com.example.data.model.TranslationUiState
import com.example.data.remote.ExtractedVideoData
import com.example.data.repository.DubifyRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "DubifyViewModel"

sealed interface SelectedInput {
    data object None : SelectedInput
    data class LocalVideo(
        val uri: Uri,
        val displayName: String,
        val durationMs: Long,
        val extracted: ExtractedVideoData
    ) : SelectedInput

    data object SampleVideo : SelectedInput
    data class WebUrl(val url: String) : SelectedInput
}

sealed interface UiEvent {
    data class OpenPlayer(val itemId: String) : UiEvent
    data class ShowMessage(val message: String) : UiEvent
    data class ShareFile(val fileUri: Uri, val mimeType: String, val title: String) : UiEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class DubifyViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: DubifyRepository

    init {
        val db = DubifyDatabase.getInstance(application)
        val prefs = LanguagePreferences(application)
        repository = DubifyRepository(
            context = application,
            dao = db.dubbedItemDao(),
            preferences = prefs
        )
    }

    val uiLanguage: StateFlow<AppUiLanguage> = repository.uiLanguageFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppUiLanguage.ENGLISH)

    val targetLanguage: StateFlow<TargetLanguage> = repository.targetLanguageFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TargetLanguage.HINDI)

    val outputMode: StateFlow<OutputMode> = repository.outputModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OutputMode.DUBBED_AND_SUBTITLES)

    val libraryItems: StateFlow<List<DubbedMediaItem>> = repository.libraryItemsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedInput = MutableStateFlow<SelectedInput>(SelectedInput.None)
    val selectedInput: StateFlow<SelectedInput> = _selectedInput.asStateFlow()

    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _translationState = MutableStateFlow<TranslationUiState>(TranslationUiState.Idle)
    val translationState: StateFlow<TranslationUiState> = _translationState.asStateFlow()

    private val _activePlayerId = MutableStateFlow<String?>(null)
    val activePlayerItem: StateFlow<DubbedMediaItem?> = _activePlayerId
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else repository.observeItem(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _events = MutableSharedFlow<UiEvent>()
    val events = _events.asSharedFlow()

    fun setUiLanguage(language: AppUiLanguage) {
        viewModelScope.launch { repository.setUiLanguage(language) }
    }

    fun setTargetLanguage(language: TargetLanguage) {
        viewModelScope.launch { repository.setTargetLanguage(language) }
    }

    fun setOutputMode(mode: OutputMode) {
        viewModelScope.launch { repository.setOutputMode(mode) }
    }

    fun updateUrlInput(url: String) {
        _urlInput.value = url
        if (url.isNotBlank()) {
            _selectedInput.value = SelectedInput.WebUrl(url.trim())
        } else if (_selectedInput.value is SelectedInput.WebUrl) {
            _selectedInput.value = SelectedInput.None
        }
    }

    fun selectSampleVideo() {
        _urlInput.value = ""
        _selectedInput.value = SelectedInput.SampleVideo
        _translationState.value = TranslationUiState.Idle
    }

    fun selectLocalVideo(uri: Uri) {
        val ctx = getApplication<Application>()
        try {
            ctx.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
            // Photo Picker URIs may not grant persistable permission; still readable in-session
        }

        viewModelScope.launch {
            try {
                val extracted = repository.inspectLocalVideo(uri)
                _urlInput.value = ""
                _selectedInput.value = SelectedInput.LocalVideo(
                    uri = uri,
                    displayName = extracted.displayName,
                    durationMs = extracted.durationMs,
                    extracted = extracted
                )
                _translationState.value = TranslationUiState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to inspect selected video", e)
                _translationState.value = TranslationUiState.Error(
                    e.localizedMessage ?: "Unable to read the selected video file."
                )
            }
        }
    }

    fun applyWebUrl() {
        val trimmed = _urlInput.value.trim()
        if (trimmed.isBlank()) return
        _selectedInput.value = SelectedInput.WebUrl(trimmed)
        _translationState.value = TranslationUiState.Idle
    }

    fun clearSelection() {
        _urlInput.value = ""
        _selectedInput.value = SelectedInput.None
        _translationState.value = TranslationUiState.Idle
    }

    fun dismissError() {
        _translationState.value = TranslationUiState.Idle
    }

    fun openPlayer(itemId: String) {
        _activePlayerId.value = itemId
    }

    fun startTranslation() {
        val input = _selectedInput.value
        val currentUrl = _urlInput.value.trim()
        val effectiveInput = when {
            input !is SelectedInput.None -> input
            currentUrl.isNotBlank() -> SelectedInput.WebUrl(currentUrl)
            else -> return
        }

        val strings = stringsFor(uiLanguage.value)
        val chosenTarget = targetLanguage.value
        val chosenMode = outputMode.value

        viewModelScope.launch {
            try {
                _translationState.value = TranslationUiState.Processing(
                    stage = PipelineStage.EXTRACTING_AUDIO,
                    progress = 0.22f,
                    statusDetail = strings.stepExtracting
                )

                val item: DubbedMediaItem = when (effectiveInput) {
                    is SelectedInput.SampleVideo -> {
                        delay(450)
                        _translationState.value = TranslationUiState.Processing(
                            stage = PipelineStage.TRANSLATING_GEMINI,
                            progress = 0.58f,
                            statusDetail = strings.stepTranslating
                        )
                        repository.translateSampleVideo(
                            targetLanguage = chosenTarget,
                            outputMode = chosenMode
                        )
                    }

                    is SelectedInput.LocalVideo -> {
                        delay(350)
                        _translationState.value = TranslationUiState.Processing(
                            stage = PipelineStage.TRANSLATING_GEMINI,
                            progress = 0.55f,
                            statusDetail = strings.stepTranslating
                        )
                        repository.translateUploadedVideo(
                            uri = effectiveInput.uri,
                            extracted = effectiveInput.extracted,
                            targetLanguage = chosenTarget,
                            outputMode = chosenMode
                        )
                    }

                    is SelectedInput.WebUrl -> {
                        val extractedWeb = repository.extractWebContent(effectiveInput.url)
                        _translationState.value = TranslationUiState.Processing(
                            stage = PipelineStage.TRANSLATING_GEMINI,
                            progress = 0.58f,
                            statusDetail = strings.stepTranslating
                        )
                        repository.translateWebContent(
                            extracted = extractedWeb,
                            targetLanguage = chosenTarget,
                            outputMode = chosenMode
                        )
                    }

                    SelectedInput.None -> return@launch
                }

                _translationState.value = TranslationUiState.Processing(
                    stage = PipelineStage.GENERATING_SYNC,
                    progress = 0.92f,
                    statusDetail = strings.stepSyncing
                )
                delay(350)

                _translationState.value = TranslationUiState.Success(item)
                _activePlayerId.value = item.id
                _events.emit(UiEvent.OpenPlayer(item.id))
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Translation timed out", e)
                _translationState.value = TranslationUiState.Error(
                    "Translation timed out. Please check your connection and try again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Translation failed", e)
                _translationState.value = TranslationUiState.Error(
                    e.localizedMessage ?: "Translation failed. Please verify your input and try again."
                )
            }
        }
    }

    fun updatePlaybackPosition(itemId: String, positionMs: Long) {
        viewModelScope.launch {
            repository.updatePlaybackPosition(itemId, positionMs)
        }
    }

    fun addBookmark(itemId: String, positionMs: Long, label: String) {
        val strings = stringsFor(uiLanguage.value)
        viewModelScope.launch {
            repository.addBookmark(itemId, positionMs, label)
            _events.emit(UiEvent.ShowMessage(strings.bookmarkAdded))
        }
    }

    fun removeBookmark(itemId: String, bookmarkId: String) {
        viewModelScope.launch {
            repository.removeBookmark(itemId, bookmarkId)
        }
    }

    fun deleteLibraryItem(itemId: String) {
        viewModelScope.launch {
            repository.deleteItem(itemId)
        }
    }

    fun downloadPackage(item: DubbedMediaItem) {
        val strings = stringsFor(uiLanguage.value)
        viewModelScope.launch {
            try {
                val res = repository.exportTranslationPackage(item)
                _events.emit(UiEvent.ShowMessage("${strings.downloadSuccessToast}: ${res.displayLocation}"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export package", e)
                _events.emit(UiEvent.ShowMessage(e.localizedMessage ?: "Export failed."))
            }
        }
    }

    fun shareSrtFile(item: DubbedMediaItem) {
        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val res = repository.exportTranslationPackage(item)
                val uri = FileProvider.getUriForFile(
                    ctx,
                    "${ctx.packageName}.fileprovider",
                    res.srtFile
                )
                _events.emit(
                    UiEvent.ShareFile(
                        fileUri = uri,
                        mimeType = "text/plain",
                        title = "${item.title} (${item.targetLanguage.displayName}).srt"
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to share SRT", e)
                _events.emit(UiEvent.ShowMessage(e.localizedMessage ?: "Unable to share .srt file."))
            }
        }
    }
}
