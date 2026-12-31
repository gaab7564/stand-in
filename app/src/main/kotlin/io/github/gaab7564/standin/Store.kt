package io.github.gaab7564.standin

import android.app.UiModeManager
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.edit
import io.github.gaab7564.standin.core.Pose
import io.github.gaab7564.standin.core.SharedState
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ThemeChoice {
    SYSTEM,
    LIGHT,
    DARK,
}

/** What the user has set up. */
data class Settings(
    val enabled: Boolean = false,
    /** Newest first. */
    val photos: List<Long> = emptyList(),
    val selected: Long = 0,
    /** Every photo keeps its own position. */
    val poses: Map<Long, Pose> = emptyMap(),
    val background: Int = SharedState.BLACK,
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    /** Turns off the pixels of an AMOLED screen behind the dark theme. */
    val pureBlack: Boolean = false,
) {
    val pose
        get() = poses[selected] ?: Pose()

    fun toSharedState() = SharedState(enabled, selected, pose, background)
}

/** The Xposed framework, while it is connected. */
data class Framework(val description: String, val scope: Set<String>)

/** The only owner of the settings. The main screen and the floating window both use it. */
class Store(private val context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val library = PhotoLibrary(context.filesDir.resolve("photos"), context.contentResolver)

    private val mutableSettings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = mutableSettings.asStateFlow()

    private val mutableFramework = MutableStateFlow<Framework?>(null)
    val framework: StateFlow<Framework?> = mutableFramework.asStateFlow()

    private val mutableMessage = MutableStateFlow<Int?>(null)

    /** A problem to show, as a string resource. */
    val message: StateFlow<Int?> = mutableMessage.asStateFlow()

    private val service = MutableStateFlow<XposedService?>(null)

    init {
        scope.launch(Dispatchers.IO) {
            var publisher: Publisher? = null
            combine(service, settings) { service, settings -> service to settings.toSharedState() }
                .distinctUntilChanged()
                .collect { (service, state) ->
                    if (service == null) {
                        publisher = null
                        return@collect
                    }
                    val current =
                        publisher?.takeIf { it.service === service }
                            ?: Publisher(service, library).also { publisher = it }
                    try {
                        current.publish(state)
                    } catch (e: Exception) {
                        Log.e(LOG_TAG, "cannot share the settings", e)
                        publisher = null
                        mutableMessage.value = R.string.error_share
                    }
                }
        }
        scope.launch {
            @OptIn(FlowPreview::class) settings.debounce(300).collect(::save)
        }
    }

    fun connect(service: XposedService) {
        this.service.value = service
        refreshScope()
    }

    fun disconnect(service: XposedService) {
        if (this.service.compareAndSet(service, null)) mutableFramework.value = null
    }

    fun setEnabled(enabled: Boolean) = mutableSettings.update { it.copy(enabled = enabled) }

    fun setBackground(color: Int) = mutableSettings.update { it.copy(background = color) }

    fun setPureBlack(pureBlack: Boolean) = mutableSettings.update { it.copy(pureBlack = pureBlack) }

    /** Android remembers the mode too and uses it for the launch window and the system bars. */
    fun setTheme(theme: ThemeChoice) {
        mutableSettings.update { it.copy(theme = theme) }
        val mode =
            when (theme) {
                // For a single app, this means that it follows the system again.
                ThemeChoice.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                ThemeChoice.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeChoice.DARK -> UiModeManager.MODE_NIGHT_YES
            }
        context.getSystemService(UiModeManager::class.java).setApplicationNightMode(mode)
    }

    fun select(photo: Long) = mutableSettings.update { it.copy(selected = photo) }

    fun updatePose(change: (Pose) -> Pose) = mutableSettings.update {
        if (it.selected == 0L) it
        else it.copy(poses = it.poses + (it.selected to change(it.pose).coerced()))
    }

    fun addPhoto(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            try {
                val id = library.add(uri)
                mutableSettings.update { it.copy(photos = listOf(id) + it.photos, selected = id) }
            } catch (e: Exception) {
                Log.e(LOG_TAG, "cannot add a photo", e)
                mutableMessage.value = R.string.error_photo
            }
        }
    }

    fun deletePhoto(photo: Long) {
        mutableSettings.update {
            val rest = it.photos - photo
            it.copy(
                photos = rest,
                poses = it.poses - photo,
                selected = if (it.selected == photo) rest.firstOrNull() ?: 0 else it.selected,
            )
        }
        scope.launch(Dispatchers.IO) { library.delete(photo) }
    }

    fun clearMessage() {
        mutableMessage.value = null
    }

    /** Reads again which apps the framework loads the module into. */
    fun refreshScope() {
        scope.launch(Dispatchers.IO) {
            val current = service.value ?: return@launch
            try {
                mutableFramework.value =
                    Framework(
                        "${current.frameworkName} ${current.frameworkVersion}",
                        current.scope.toSet(),
                    )
            } catch (e: RuntimeException) {
                Log.e(LOG_TAG, "cannot read the scope", e)
            }
        }
    }

    /** Adding an app has to be confirmed in a notification of the framework. */
    fun setInScope(packageName: String, wanted: Boolean) {
        scope.launch(Dispatchers.IO) {
            val current = service.value ?: return@launch
            try {
                if (wanted) {
                    current.requestScope(
                        listOf(packageName),
                        object : XposedService.OnScopeEventListener {
                            override fun onScopeRequestApproved(approved: List<String>) =
                                refreshScope()

                            override fun onScopeRequestFailed(message: String) {
                                Log.w(LOG_TAG, "scope request: $message")
                                mutableMessage.value = R.string.error_scope
                            }
                        },
                    )
                } else {
                    current.removeScope(listOf(packageName))
                    refreshScope()
                }
            } catch (e: RuntimeException) {
                Log.e(LOG_TAG, "cannot change the scope", e)
                mutableMessage.value = R.string.error_scope
            }
        }
    }

    /** An app loads the module only when it starts, so it has to be closed once. */
    fun closeApp(packageName: String) {
        scope.launch(Dispatchers.IO) {
            val closed =
                try {
                    ProcessBuilder("su", "-c", "am force-stop $packageName")
                        .redirectErrorStream(true)
                        .start()
                        .also { it.outputStream.close() }
                        .waitFor() == 0
                } catch (_: java.io.IOException) {
                    false
                }
            mutableMessage.value = if (closed) R.string.app_closed else R.string.error_root
        }
    }

    private fun load(): Settings {
        val photos = library.list()
        val selected = preferences.getLong(KEY_SELECTED, 0)
        return Settings(
            enabled = preferences.getBoolean(KEY_ENABLED, false),
            photos = photos,
            selected = if (selected in photos) selected else photos.firstOrNull() ?: 0,
            poses = photos.associateWith { readPose(preferences.getString("$KEY_POSE$it", null)) },
            background = preferences.getInt(KEY_BACKGROUND, SharedState.BLACK),
            theme =
                preferences.getString(KEY_THEME, null).let { name ->
                    ThemeChoice.entries.find { it.name == name } ?: ThemeChoice.SYSTEM
                },
            pureBlack = preferences.getBoolean(KEY_PURE_BLACK, false),
        )
    }

    private fun save(settings: Settings) = preferences.edit {
        clear()
        putBoolean(KEY_ENABLED, settings.enabled)
        putLong(KEY_SELECTED, settings.selected)
        putInt(KEY_BACKGROUND, settings.background)
        putString(KEY_THEME, settings.theme.name)
        putBoolean(KEY_PURE_BLACK, settings.pureBlack)
        settings.poses.forEach { (photo, pose) -> putString("$KEY_POSE$photo", write(pose)) }
    }

    private fun write(pose: Pose) =
        listOf(pose.centerX, pose.centerY, pose.scale, pose.rotation, if (pose.mirrored) 1f else 0f)
            .joinToString(" ")

    private fun readPose(text: String?): Pose {
        val values = text?.split(' ')?.mapNotNull(String::toFloatOrNull)
        if (values?.size != 5) return Pose()
        return Pose(values[0], values[1], values[2], values[3], values[4] != 0f).coerced()
    }

    private companion object {
        const val LOG_TAG = "StandInApp"
        const val KEY_ENABLED = "enabled"
        const val KEY_SELECTED = "selected"
        const val KEY_BACKGROUND = "background"
        const val KEY_THEME = "theme"
        const val KEY_PURE_BLACK = "pure-black"
        const val KEY_POSE = "pose-"
    }
}
