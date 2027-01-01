package com.cinehub.exoplayer.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cinehub.exoplayer.data.addons.AddonManifestDataSource
import com.cinehub.exoplayer.data.addons.InstallAddonUseCase
import com.cinehub.exoplayer.data.addons.InstalledAddon
import com.cinehub.exoplayer.data.addons.LoadAddonsUseCase
import com.cinehub.exoplayer.data.addons.RemoveAddonUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class AddonManagementUiState(
    val installed: List<InstalledAddon> = emptyList(),
    val isLoading: Boolean = true,
    val isWorking: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

/** UDF ViewModel: Compose emits intents and renders the immutable StateFlow snapshot. */
internal class AddonManagementViewModel(
    private val loadAddons: LoadAddonsUseCase,
    private val installAddon: InstallAddonUseCase,
    private val removeAddon: RemoveAddonUseCase
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(AddonManagementUiState())
    val uiState: StateFlow<AddonManagementUiState> = mutableUiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        if (mutableUiState.value.isWorking) return
        mutableUiState.update {
            it.copy(isLoading = true, isWorking = true, error = null, message = null)
        }
        viewModelScope.launch {
            loadAddons().fold(
                onSuccess = { installed ->
                    mutableUiState.update {
                        it.copy(installed = installed, isLoading = false, isWorking = false)
                    }
                },
                onFailure = ::publishFailure
            )
        }
    }

    fun install(rawUrl: String) {
        if (mutableUiState.value.isWorking || rawUrl.isBlank()) return
        mutableUiState.update {
            it.copy(isWorking = true, error = null, message = null)
        }
        viewModelScope.launch {
            installAddon(rawUrl).fold(
                onSuccess = { installed ->
                    mutableUiState.update {
                        it.copy(
                            installed = installed,
                            isWorking = false,
                            message = "Addon instalado."
                        )
                    }
                },
                onFailure = ::publishFailure
            )
        }
    }

    fun remove(manifestId: String) {
        if (mutableUiState.value.isWorking || manifestId.isBlank()) return
        mutableUiState.update {
            it.copy(isWorking = true, error = null, message = null)
        }
        viewModelScope.launch {
            removeAddon(manifestId).fold(
                onSuccess = { installed ->
                    mutableUiState.update {
                        it.copy(
                            installed = installed,
                            isWorking = false,
                            message = "Addon removido."
                        )
                    }
                },
                onFailure = ::publishFailure
            )
        }
    }

    private fun publishFailure(error: Throwable) {
        if (error is CancellationException) throw error
        mutableUiState.update {
            it.copy(
                isLoading = false,
                isWorking = false,
                error = error.message ?: "Não foi possível atualizar os addons."
            )
        }
    }
}

internal class AddonManagementViewModelFactory : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(AddonManagementViewModel::class.java)) {
            "ViewModel não suportado: ${modelClass.name}"
        }
        val manifestSource = AddonManifestDataSource()
        val addonStore = CineHubNativeAddonStore
        return AddonManagementViewModel(
            loadAddons = LoadAddonsUseCase(addonStore),
            installAddon = InstallAddonUseCase(manifestSource, addonStore),
            removeAddon = RemoveAddonUseCase(addonStore)
        ) as T
    }
}
