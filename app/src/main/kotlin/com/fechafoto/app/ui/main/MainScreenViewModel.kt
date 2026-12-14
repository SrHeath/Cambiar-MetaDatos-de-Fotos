package com.fechafoto.app.ui.main

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fechafoto.app.data.DateTimeCalculator
import com.fechafoto.app.data.PhotoMetadataProcessor
import com.fechafoto.app.model.BatchDateMode
import com.fechafoto.app.model.CustomDestinationFolder
import com.fechafoto.app.model.DestinationFolder
import com.fechafoto.app.model.SavePhotoResult
import com.fechafoto.app.model.SelectedPhoto
import com.fechafoto.app.model.SequentialStep
import com.fechafoto.app.model.StorageTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

data class PhotoEditorUiState(
    val selectedPhotos: List<SelectedPhoto> = emptyList(),
    val targetDate: LocalDate = LocalDate.now(),
    val targetTime: LocalTime = LocalTime.now().withSecond(0).withNano(0),
    val batchMode: BatchDateMode = BatchDateMode.SAME_DATE,
    val sequentialStep: SequentialStep = SequentialStep.ONE_MINUTE,
    val renameWithNewDate: Boolean = true,
    val destinationFolder: DestinationFolder = DestinationFolder.METAFOTO,
    val customDestination: CustomDestinationFolder? = null,
    val availableStorageTargets: List<StorageTarget> = emptyList(),
    val selectedStorageVolumeName: String? = null,
    val hasAllFilesAccess: Boolean = false,
    val isLoadingPhotos: Boolean = false,
    val isSaving: Boolean = false,
    val saveProgressCompleted: Int = 0,
    val saveProgressTotal: Int = 0,
    val saveResults: List<SavePhotoResult>? = null,
    val snackbarMessage: String? = null,
) {
    val selectedStorageTarget: StorageTarget?
        get() = availableStorageTargets.firstOrNull { it.volumeName == selectedStorageVolumeName }
            ?: availableStorageTargets.firstOrNull()

    val destinationSummary: String
        get() {
            if (destinationFolder == DestinationFolder.CUSTOM && customDestination != null) {
                return customDestination.displayPath
            }
            val storageLabel = selectedStorageTarget?.label ?: "Almacenamiento interno"
            return "$storageLabel · ${destinationFolder.displayPath}"
        }

    val baseTargetDateTime: ZonedDateTime
        get() = ZonedDateTime.of(targetDate, targetTime, ZoneId.systemDefault())

    val computedTargetDates: List<ZonedDateTime>
        get() = DateTimeCalculator.computeTargetDates(
            originalDates = selectedPhotos.map { it.originalDateTaken },
            baseTarget = baseTargetDateTime,
            mode = batchMode,
            stepSeconds = sequentialStep.seconds,
        )

    val exampleOutputFileName: String
        get() {
            val first = selectedPhotos.firstOrNull() ?: return "IMG_20240510_153000.jpg"
            val ext = if (first.willConvertToJpeg) {
                "jpg"
            } else {
                when (first.mimeType) {
                    "image/png" -> "png"
                    "image/webp" -> "webp"
                    else -> "jpg"
                }
            }
            return DateTimeCalculator.buildOutputFileName(
                originalName = first.displayName,
                targetDateTime = baseTargetDateTime,
                extension = ext,
                renameWithNewDate = renameWithNewDate,
                index = 0,
                totalCount = selectedPhotos.size,
            )
        }
}

class MainScreenViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val processor = PhotoMetadataProcessor(application.applicationContext)

    private val _uiState = MutableStateFlow(PhotoEditorUiState())
    val uiState: StateFlow<PhotoEditorUiState> = _uiState.asStateFlow()

    init {
        refreshEnvironment()
    }

    fun refreshEnvironment() {
        val storages = processor.getAvailableStorageTargets()
        val allFilesGranted = processor.hasAllFilesAccess()
        _uiState.update { state ->
            val validSelected = state.selectedStorageVolumeName?.takeIf { vol ->
                storages.any { it.volumeName == vol }
            } ?: storages.firstOrNull()?.volumeName
            state.copy(
                availableStorageTargets = storages,
                selectedStorageVolumeName = validSelected,
                hasAllFilesAccess = allFilesGranted,
            )
        }
    }

    fun onPhotosPicked(uris: List<Uri>, append: Boolean = false) {
        if (uris.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPhotos = true, saveResults = null) }
            val inspected = processor.inspectPhotos(uris)
            _uiState.update { current ->
                val merged = if (append) {
                    val existingUris = current.selectedPhotos.mapTo(HashSet()) { it.uri }
                    current.selectedPhotos + inspected.filter { it.uri !in existingUris }
                } else {
                    inspected.distinctBy { it.uri }
                }
                current.copy(
                    selectedPhotos = merged,
                    isLoadingPhotos = false,
                )
            }
        }
    }

    fun removePhoto(uri: Uri) {
        _uiState.update { state ->
            state.copy(
                selectedPhotos = state.selectedPhotos.filterNot { it.uri == uri },
            )
        }
    }

    fun clearSelection() {
        _uiState.update { state ->
            state.copy(
                selectedPhotos = emptyList(),
                saveResults = null,
            )
        }
    }

    fun updateTargetDate(newDate: LocalDate) {
        _uiState.update { it.copy(targetDate = newDate) }
    }

    fun updateTargetTime(hour: Int, minute: Int) {
        _uiState.update {
            it.copy(targetTime = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59), 0))
        }
    }

    fun applyQuickDateOffset(
        daysDelta: Long = 0,
        monthsDelta: Long = 0,
        yearsDelta: Long = 0,
        resetToNow: Boolean = false,
    ) {
        _uiState.update { state ->
            if (resetToNow) {
                state.copy(
                    targetDate = LocalDate.now(),
                    targetTime = LocalTime.now().withSecond(0).withNano(0),
                )
            } else {
                val updated = state.targetDate
                    .plusDays(daysDelta)
                    .plusMonths(monthsDelta)
                    .plusYears(yearsDelta)
                state.copy(targetDate = updated)
            }
        }
    }

    fun setDateFromFirstOriginal() {
        val original = _uiState.value.selectedPhotos.firstOrNull()?.originalDateTaken ?: return
        _uiState.update {
            it.copy(
                targetDate = original.toLocalDate(),
                targetTime = original.toLocalTime().withNano(0),
            )
        }
    }

    fun updateBatchMode(mode: BatchDateMode) {
        _uiState.update { it.copy(batchMode = mode) }
    }

    fun updateSequentialStep(step: SequentialStep) {
        _uiState.update { it.copy(sequentialStep = step) }
    }

    fun updateRenameWithNewDate(enabled: Boolean) {
        _uiState.update { it.copy(renameWithNewDate = enabled) }
    }

    fun updateDestinationFolder(folder: DestinationFolder) {
        _uiState.update { it.copy(destinationFolder = folder) }
    }

    fun onCustomFolderPicked(treeUri: Uri) {
        val described = processor.describeCustomTreeUri(treeUri)
        _uiState.update {
            it.copy(
                destinationFolder = DestinationFolder.CUSTOM,
                customDestination = described,
            )
        }
    }

    fun updateSelectedStorage(volumeName: String) {
        _uiState.update { it.copy(selectedStorageVolumeName = volumeName) }
    }

    fun saveCopies() {
        val snapshot = _uiState.value
        if (snapshot.selectedPhotos.isEmpty() || snapshot.isSaving) return

        val photos = snapshot.selectedPhotos
        val targets = snapshot.computedTargetDates
        val destinationFolder = snapshot.destinationFolder
        val customDestination = snapshot.customDestination
        val storageTarget = snapshot.selectedStorageTarget

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSaving = true,
                    saveProgressCompleted = 0,
                    saveProgressTotal = photos.size,
                    saveResults = null,
                )
            }

            val results = processor.saveCopiesWithNewDate(
                photos = photos,
                targetDates = targets,
                renameWithNewDate = snapshot.renameWithNewDate,
                destinationFolder = destinationFolder,
                customDestination = customDestination,
                storageTarget = storageTarget,
                onProgress = { completed, total ->
                    _uiState.update { state ->
                        state.copy(
                            saveProgressCompleted = completed,
                            saveProgressTotal = total,
                        )
                    }
                },
            )

            _uiState.update {
                it.copy(
                    isSaving = false,
                    saveResults = results,
                )
            }
        }
    }

    fun dismissResults(clearAfterwards: Boolean = false) {
        _uiState.update { state ->
            state.copy(
                saveResults = null,
                selectedPhotos = if (clearAfterwards) emptyList() else state.selectedPhotos,
            )
        }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
