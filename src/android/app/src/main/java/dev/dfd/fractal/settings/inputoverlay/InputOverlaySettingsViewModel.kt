package dev.dfd.fractal.settings.inputoverlay

import android.content.ContentResolver
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.dfd.fractal.common.settings.AppSettings
import dev.dfd.fractal.common.settings.AppSettingsStore
import dev.dfd.fractal.common.settings.InputOverlaySettings
import dev.dfd.fractal.common.settings.OverlayInputConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class InputOverlaySettingsViewModel(
    val dataStore: DataStore<AppSettings> = AppSettingsStore.dataStore
) : ViewModel() {
    val overlaySettings = dataStore.data.map { it.inputOverlaySettings }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            InputOverlaySettings(),
        )

    fun update(transform: (InputOverlaySettings) -> InputOverlaySettings) {
        viewModelScope.launch {
            dataStore.updateData {
                it.copy(
                    inputOverlaySettings = transform(it.inputOverlaySettings)
                )
            }
        }
    }

    fun setOverlayEnabled(enabled: Boolean) = update {
        it.copy(isOverlayEnabled = enabled)
    }

    fun setControllerIndex(index: Int) = update {
        it.copy(controllerIndex = index)
    }

    fun setInputVisibility(input: OverlayInputConfig, visible: Boolean) = update {
        it.copy(inputVisibilityMap = it.inputVisibilityMap + (input to visible))
    }

    /** Writes every on-screen control setting (profiles, macros, shortcuts, look) to [uri] as JSON. */
    suspend fun exportLayout(resolver: ContentResolver, uri: Uri) {
        val settings = dataStore.data.first().inputOverlaySettings
        val text = LayoutFileJson.encodeToString(InputOverlaySettings.serializer(), settings)
        withContext(Dispatchers.IO) {
            requireNotNull(resolver.openOutputStream(uri, "wt")) { "Cannot write $uri" }.use {
                it.write(text.toByteArray())
            }
        }
    }

    /**
     * Replaces every on-screen control setting with the ones in the JSON file at [uri].
     * Returns false when the file is not a layout file.
     */
    suspend fun importLayout(resolver: ContentResolver, uri: Uri): Boolean {
        val text = withContext(Dispatchers.IO) {
            requireNotNull(resolver.openInputStream(uri)) { "Cannot read $uri" }.use { it.readBytes().decodeToString() }
        }
        // 用户选错文件属于输入错误，告诉用户；其他错误照常抛出
        val settings = try {
            LayoutFileJson.decodeFromString(InputOverlaySettings.serializer(), text)
        } catch (_: SerializationException) {
            return false
        }
        dataStore.updateData { it.copy(inputOverlaySettings = settings) }
        return true
    }

    private companion object {
        // 较新版本写的文件里多出的字段跳过
        val LayoutFileJson = Json {
            encodeDefaults = true
            prettyPrint = true
            ignoreUnknownKeys = true
        }
    }
}
