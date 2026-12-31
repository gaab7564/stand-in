package io.github.gaab7564.standin.hook

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

internal const val TAG = "StandIn"

/** Entry point in every app chosen by the user. */
class StandInModule : XposedModule() {
    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        if (param.isSystemServer) return
        SceneSource.attach(this)
        install("images") { ImageHooks.install(this) }
        install("camera2") { Camera2Hooks.install(this) }
        install("old camera") { LegacyCameraHooks.install(this) }
        Log.i(TAG, "loaded in ${param.processName}")
    }

    /** One missing framework method must not disable the other hooks. */
    private fun install(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Throwable) {
            log(Log.ERROR, TAG, "cannot install the hooks for $name", e)
        }
    }
}

/** Hooks every method called [name] that [type] declares itself. */
internal fun XposedInterface.hookMethods(
    type: Class<*>,
    name: String,
    hooker: XposedInterface.Hooker,
) {
    val methods = type.declaredMethods.filter { it.name == name }
    if (methods.isEmpty()) throw NoSuchMethodException("${type.name}.$name")
    methods.forEach { hook(it).intercept(hooker) }
}
