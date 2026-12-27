package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.domain.model.libraryToggleMessage
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.isSeriesWithWatchableEpisodes
import com.nuvio.tv.domain.model.LibraryEntryInput
import com.nuvio.tv.domain.model.ListMembershipChanges
import com.nuvio.tv.core.tracking.TrackingMembershipRemovalConfirmation
import com.nuvio.tv.core.tracking.toggleTrackingMembershipSelection
import com.nuvio.tv.livetv.ui.plainError
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.nuvio.tv.R

internal fun MetaDetailsViewModel.toggleLibrary() {
    if (
        _uiState.value.defaultLibraryTogglePending ||
        _uiState.value.removalConfirmations.isNotEmpty()
    ) {
        return
    }
    val meta = _uiState.value.meta ?: return
    viewModelScope.launch {
        val input = meta.toLibraryEntryInput()
        val wasInWatchlist = _uiState.value.isInWatchlist
        val wasInLibrary = _uiState.value.isInLibrary
        _uiState.update { it.copy(defaultLibraryTogglePending = true) }
        runCatching {
            libraryRepository.toggleDefault(input)
        }.onSuccess { result ->
            if (result.requiresRemovalConfirmation) {
                pendingDefaultLibraryToggle = input
                _uiState.update {
                    it.copy(
                        defaultLibraryTogglePending = false,
                        removalConfirmations = result.requiredRemovalConfirmations
                    )
                }
                return@onSuccess
            }
            pendingDefaultLibraryToggle = null
            _uiState.update { it.copy(defaultLibraryTogglePending = false) }
            showMessage(localizedContext.libraryToggleMessage(wasInLibrary || wasInWatchlist, result.addedStatus))
        }.onFailure { error ->
            pendingDefaultLibraryToggle = null
            _uiState.update { it.copy(defaultLibraryTogglePending = false) }
            showMessage(
                message = plainError(context, error, context.getString(com.nuvio.tv.R.string.detail_error_update_library_failed)),
                isError = true
            )
        }
    }
}
internal fun MetaDetailsViewModel.openListPicker() {
    val meta = _uiState.value.meta ?: return
    viewModelScope.launch {
        _uiState.update { it.copy(pickerPending = true, pickerError = null) }
        runCatching {
            val snapshot = libraryRepository.getMembershipSnapshot(meta.toLibraryEntryInput())
            _uiState.update {
                it.copy(
                    showListPicker = true,
                    pickerMembership = snapshot.listMembership,
                    pickerPending = false,
                    pickerError = null
                )
            }
        }.onFailure { error ->
            _uiState.update {
                it.copy(
                    pickerPending = false,
                    pickerError = plainError(context, error, context.getString(com.nuvio.tv.R.string.detail_error_load_lists_failed)),
                    showListPicker = false
                )
            }
            showMessage(plainError(context, error, context.getString(com.nuvio.tv.R.string.detail_error_load_lists_failed)), isError = true)
        }
    }
}
internal fun MetaDetailsViewModel.togglePickerMembership(listKey: String) {
    _uiState.update { current ->
        val updatedMembership = toggleTrackingMembershipSelection(
            tabs = current.libraryListTabs,
            membership = current.pickerMembership,
            listKey = listKey,
            contentType = current.meta?.apiType
        ) ?: return@update current
        current.copy(
            pickerMembership = updatedMembership,
            pickerError = null
        )
    }
}
internal fun MetaDetailsViewModel.savePickerMembership() {
    if (_uiState.value.pickerPending) return
    val meta = _uiState.value.meta ?: return

    viewModelScope.launch {
        _uiState.update { it.copy(pickerPending = true, pickerError = null) }
        runCatching {
            libraryRepository.applyMembershipChanges(
                item = meta.toLibraryEntryInput(),
                changes = ListMembershipChanges(
                    desiredMembership = _uiState.value.pickerMembership
                )
            )
        }.onSuccess { result ->
            if (result.requiresRemovalConfirmation) {
                pendingDefaultLibraryToggle = null
                _uiState.update {
                    it.copy(
                        pickerPending = false,
                        removalConfirmations = result.requiredRemovalConfirmations
                    )
                }
            } else {
                completePickerSave()
            }
        }.onFailure { error ->
            _uiState.update {
                it.copy(
                    pickerPending = false,
                    pickerError = plainError(context, error, context.getString(com.nuvio.tv.R.string.detail_error_update_lists_failed))
                )
            }
            showMessage(plainError(context, error, context.getString(com.nuvio.tv.R.string.detail_error_update_lists_failed)), isError = true)
        }
    }
}
internal fun MetaDetailsViewModel.dismissListPicker() {
    pendingDefaultLibraryToggle = null
    _uiState.update {
        it.copy(
            showListPicker = false,
            pickerPending = false,
            pickerError = null,
            defaultLibraryTogglePending = false,
            removalConfirmations = emptyList()
        )
    }
}
internal fun MetaDetailsViewModel.confirmPickerRemoval() {
    if (_uiState.value.pickerPending || _uiState.value.defaultLibraryTogglePending) return
    val meta = _uiState.value.meta ?: return
    val confirmations = _uiState.value.removalConfirmations
    if (confirmations.isEmpty()) return
    val defaultToggle = pendingDefaultLibraryToggle
    if (defaultToggle != null) {
        confirmDefaultLibraryRemoval(defaultToggle, confirmations)
        return
    }
    viewModelScope.launch {
        _uiState.update { it.copy(pickerPending = true) }
        runCatching {
            libraryRepository.applyMembershipChanges(
                item = meta.toLibraryEntryInput(),
                changes = ListMembershipChanges(_uiState.value.pickerMembership),
                confirmedRemovalProviders = confirmations.mapTo(linkedSetOf(), TrackingMembershipRemovalConfirmation::providerId)
            )
        }.onSuccess { result ->
            if (result.requiresRemovalConfirmation) {
                _uiState.update {
                    it.copy(
                        pickerPending = false,
                        removalConfirmations = result.requiredRemovalConfirmations
                    )
                }
            } else {
                completePickerSave()
            }
        }.onFailure { error ->
            _uiState.update {
                it.copy(
                    pickerPending = false,
                    removalConfirmations = emptyList(),
                    pickerError = plainError(context, error, context.getString(com.nuvio.tv.R.string.detail_error_update_lists_failed))
                )
            }
        }
    }
}
internal fun MetaDetailsViewModel.confirmDefaultLibraryRemoval(
    input: LibraryEntryInput,
    confirmations: List<TrackingMembershipRemovalConfirmation>
) {
    viewModelScope.launch {
        _uiState.update { it.copy(defaultLibraryTogglePending = true) }
        runCatching {
            libraryRepository.toggleDefault(
                item = input,
                confirmedRemovalProviders = confirmations.mapTo(
                    linkedSetOf(),
                    TrackingMembershipRemovalConfirmation::providerId
                )
            )
        }.onSuccess { result ->
            if (result.requiresRemovalConfirmation) {
                _uiState.update {
                    it.copy(
                        defaultLibraryTogglePending = false,
                        removalConfirmations = result.requiredRemovalConfirmations
                    )
                }
            } else {
                pendingDefaultLibraryToggle = null
                _uiState.update {
                    it.copy(
                        defaultLibraryTogglePending = false,
                        removalConfirmations = emptyList()
                    )
                }
                showMessage(localizedContext.getString(R.string.detail_removed_from_library))
            }
        }.onFailure { error ->
            pendingDefaultLibraryToggle = null
            _uiState.update {
                it.copy(
                    defaultLibraryTogglePending = false,
                    removalConfirmations = emptyList()
                )
            }
            showMessage(
                message = plainError(context, error, context.getString(com.nuvio.tv.R.string.detail_error_update_library_failed)),
                isError = true
            )
        }
    }
}
internal fun MetaDetailsViewModel.cancelPickerRemoval() {
    pendingDefaultLibraryToggle = null
    _uiState.update {
        it.copy(
            defaultLibraryTogglePending = false,
            removalConfirmations = emptyList()
        )
    }
}
internal fun MetaDetailsViewModel.completePickerSave() {
    pendingDefaultLibraryToggle = null
    _uiState.update {
        it.copy(
            pickerPending = false,
            showListPicker = false,
            pickerError = null,
            defaultLibraryTogglePending = false,
            removalConfirmations = emptyList()
        )
    }
    showMessage(localizedContext.getString(R.string.detail_lists_updated))
}
