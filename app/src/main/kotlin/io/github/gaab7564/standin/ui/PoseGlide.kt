package io.github.gaab7564.standin.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import io.github.gaab7564.standin.Store
import io.github.gaab7564.standin.core.Pose
import io.github.gaab7564.standin.core.between
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Moves the photo to where a button sends it within a moment, instead of at once. */
class PoseGlide(private val store: Store, private val scope: CoroutineScope) {
    private var job: Job? = null

    /** Where the photo is going, so that quick taps add up. */
    private var goal: Pose? = null

    fun to(change: (Pose) -> Pose) {
        val settings = store.settings.value
        val photo = settings.selected
        val start = settings.pose
        val end = change(goal ?: start).coerced()
        goal = end
        job?.cancel()
        var last = start
        // Something else, such as a finger, may move the photo or choose another one meanwhile.
        fun untouched() = store.settings.value.let { it.selected == photo && it.pose == last }
        fun show(pose: Pose) {
            last = pose
            store.updatePose { pose }
        }
        // Started at once, so that the end is reached even if the screen closes immediately.
        job =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    animate(0f, 1f, animationSpec = tween(GLIDE_MILLIS)) { fraction, _ ->
                        if (goal === end && untouched()) show(between(start, end, fraction))
                        else if (goal === end) goal = null
                    }
                } finally {
                    if (goal === end) {
                        if (untouched()) show(end)
                        goal = null
                    }
                }
            }
    }

    private companion object {
        const val GLIDE_MILLIS = 220
    }
}
