package io.github.gaab7564.standin.ui

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.toSize
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.gaab7564.standin.R
import io.github.gaab7564.standin.Store
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The whole control panel in a window above other apps. It shrinks to a round button.
 *
 * Changing the size of a window for every step of the finger is slow, because each time the system
 * gives it a new surface. So, while the size changes, the window covers the whole screen, is
 * transparent, and only what it draws changes size.
 */
@SuppressLint("ViewConstructor")
class FloatingWindow(service: Service, store: Store, private val onClose: () -> Unit) :
    SavedStateRegistryOwner {
    private val manager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = service.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(service).scaledTouchSlop

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    private val preferences = service.getSharedPreferences("window", Context.MODE_PRIVATE)
    private val bubbleSize = IntSize(BUBBLE_SIZE.toPixels(), BUBBLE_SIZE.toPixels())

    /** The size that the user chose, also when the screen is now too small for it. */
    private var wantedSize =
        IntSize(
            preferences.getInt("width", 320.dp.toPixels()),
            preferences.getInt("height", 560.dp.toPixels()),
        )

    /** The part of the screen between the system bars, where positions start from. */
    private var screen = availableSize()

    private var panel by
        mutableStateOf(
            fitPanel(
                IntOffset(
                    preferences.getInt("x", 16.dp.toPixels()),
                    preferences.getInt("y", 64.dp.toPixels()),
                )
            )
        )
    private var bubble by mutableStateOf(fit(panel.topLeft, bubbleSize))
    private var expanded by mutableStateOf(true)

    private var resizing by mutableStateOf(false)
    /** The window opens with an animation. */
    private var animating by mutableStateOf(true)
    private var closing by mutableStateOf(false)
    private val coversScreen
        get() = resizing || animating

    private val layout =
        WindowManager.LayoutParams(
                screen.width,
                screen.height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // Without the focus the app below keeps its keyboard and the back gesture.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            )
            .apply {
                gravity = Gravity.TOP or Gravity.START
                // Otherwise the window follows the finger late.
                setCanPlayMoveAnimation(false)
                title = "Stand-In"
            }

    private val view =
        ComposeView(service).apply {
            setViewTreeLifecycleOwner(this@FloatingWindow)
            setViewTreeSavedStateRegistryOwner(this@FloatingWindow)
            setContent { StandInTheme(store) { Content(store) } }
        }

    init {
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        manager.addView(view, layout)
    }

    fun close() {
        manager.removeView(view)
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
    }

    /** To call when the size of the screen changes. */
    fun keepOnScreen() {
        screen = availableSize()
        resizing = false
        panel = fitPanel(panel.topLeft)
        bubble = fit(bubble.topLeft, bubbleSize)
        updateWindow()
    }

    private fun availableSize(): IntSize {
        val metrics = manager.currentWindowMetrics
        val bars =
            metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
        return IntSize(
            metrics.bounds.width() - bars.left - bars.right,
            metrics.bounds.height() - bars.top - bars.bottom,
        )
    }

    private fun fitPanel(position: IntOffset) =
        fit(
            position,
            IntSize(
                wantedSize.width.within(MIN_WIDTH, screen.width),
                wantedSize.height.within(MIN_HEIGHT, screen.height),
            ),
        )

    private fun fit(position: IntOffset, size: IntSize) =
        IntRect(
            IntOffset(
                position.x.coerceIn(0, maxOf(0, screen.width - size.width)),
                position.y.coerceIn(0, maxOf(0, screen.height - size.height)),
            ),
            size,
        )

    private fun Int.within(smallest: Dp, largest: Int) =
        coerceIn(smallest.toPixels(), maxOf(largest, smallest.toPixels()))

    private fun place() = if (expanded) panel else bubble

    /** Android applies this together with the next frame of the content. */
    private fun updateWindow() {
        val area = if (coversScreen) IntRect(IntOffset.Zero, screen) else place()
        val current = IntRect(IntOffset(layout.x, layout.y), IntSize(layout.width, layout.height))
        if (area == current || !view.isAttachedToWindow) return
        layout.x = area.left
        layout.y = area.top
        layout.width = area.width
        layout.height = area.height
        manager.updateViewLayout(view, layout)
    }

    private fun savePlace() = preferences.edit {
        putInt("x", place().left)
        putInt("y", place().top)
        putInt("width", wantedSize.width)
        putInt("height", wantedSize.height)
    }

    private fun expand(value: Boolean) {
        screen = availableSize()
        resizing = false
        if (value) panel = fitPanel(bubble.topLeft) else bubble = fit(panel.topLeft, bubbleSize)
        expanded = value
    }

    /** The button grows into the panel, and the panel shrinks into the button. */
    @Composable
    private fun Content(store: Store) {
        val open = remember { Animatable(0f) }
        val visible = remember { Animatable(1f) }
        LaunchedEffect(closing) {
            if (!closing) return@LaunchedEffect
            visible.animateTo(0f, tween(CLOSING_MILLIS))
            onClose()
        }
        LaunchedEffect(expanded) {
            val target = if (expanded) 1f else 0f
            if (open.value != target) {
                animating = true
                updateWindow()
                open.animateTo(target, tween(OPENING_MILLIS, easing = OPENING_EASING))
            }
            animating = false
            updateWindow()
        }
        val showBubble by remember { derivedStateOf { open.value < 1f } }
        val showPanel by remember { derivedStateOf { open.value > 0f } }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = visible.value }) {
            if (showBubble) {
                Box(Modifier.placedAt { lerp(bubble, panel, open.value) }) { Bubble() }
            }
            if (showPanel) {
                // The panel keeps its size and only its visible part grows.
                Box(
                    Modifier.placedAt {
                            IntRect(lerp(bubble, panel, open.value).topLeft, panel.size)
                        }
                        .graphicsLayer {
                            if (open.value < 1f) {
                                alpha = open.value
                                clip = true
                                shape = PartShape(lerp(bubble, panel, open.value).size, CORNER)
                            }
                        }
                ) {
                    Panel(store)
                }
            }
        }
    }

    /** Fills the window, or takes its place in it while the window covers the screen. */
    private fun Modifier.placedAt(area: () -> IntRect) = layout { measurable, constraints ->
        val window = IntSize(constraints.maxWidth, constraints.maxHeight)
        val place = if (coversScreen) area() else IntRect(IntOffset.Zero, window)
        val content = measurable.measure(Constraints.fixed(place.width, place.height))
        layout(window.width, window.height) { content.place(place.topLeft) }
    }

    @Composable
    private fun Panel(store: Store) {
        Surface(
            Modifier.fillMaxSize(),
            shape = RoundedCornerShape(CORNER),
            // Otherwise a black window has no edges above a black app.
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.app_name),
                        // Only the title: the drag would take the taps away from the buttons.
                        Modifier.weight(1f)
                            .dragging(onDrag = ::move)
                            .padding(start = 16.dp, top = 14.dp, bottom = 14.dp),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    val settings by store.settings.collectAsStateWithLifecycle()
                    val label = stringResource(R.string.virtual_camera)
                    MarkedSwitch(
                        settings.enabled,
                        store::setEnabled,
                        Modifier.semantics { contentDescription = label },
                    )
                    IconButton({ expand(false) }) {
                        Icon(
                            painterResource(R.drawable.ic_minimize),
                            stringResource(R.string.minimize),
                        )
                    }
                    IconButton({ closing = true }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                    }
                }
                ControlPanel(store, Modifier.weight(1f), onOpenWindow = null)
                ResizeBar()
            }
        }
    }

    /** Both lower corners change the size, and the middle changes only the height. */
    @Composable
    private fun ResizeBar() {
        val label = stringResource(R.string.resize_window)
        Row(
            Modifier.fillMaxWidth()
                .height(36.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(64.dp, 36.dp).dragging { start, x, y -> resize(start, -1, x, y) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_resize),
                    label,
                    Modifier.size(20.dp).scale(scaleX = -1f, scaleY = 1f),
                )
            }
            Box(
                Modifier.weight(1f).fillMaxHeight().dragging { start, x, y ->
                    resize(start, 0, x, y)
                },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(40.dp, 4.dp)
                        .background(MaterialTheme.colorScheme.outline, CircleShape)
                )
            }
            Box(
                Modifier.size(64.dp, 36.dp).dragging { start, x, y -> resize(start, 1, x, y) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_resize), label, Modifier.size(20.dp))
            }
        }
    }

    @Composable
    private fun Bubble() {
        Box(
            Modifier.fillMaxSize()
                .clip(RoundedCornerShape(CORNER))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .semantics {
                    onClick {
                        expand(true)
                        true
                    }
                }
                .dragging(onTap = { expand(true) }, onDrag = ::move),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_photo_camera),
                stringResource(R.string.expand),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }

    private fun move(start: IntRect, x: Int, y: Int) {
        val place = fit(start.topLeft + IntOffset(x, y), start.size)
        if (expanded) panel = place else bubble = place
        updateWindow()
    }

    /** [side] tells which edge follows the finger: -1 for the left one, 1 for the right one. */
    private fun resize(start: IntRect, side: Int, x: Int, y: Int) {
        val widest = if (side < 0) start.right else screen.width - start.left
        val size =
            IntSize(
                (start.width + side * x).within(MIN_WIDTH, widest),
                (start.height + y).within(MIN_HEIGHT, screen.height - start.top),
            )
        val left = if (side < 0) start.right - size.width else start.left
        wantedSize = size
        panel = fit(IntOffset(left, start.top), size)
        resizing = true
        updateWindow()
    }

    private fun endDrag() {
        resizing = false
        updateWindow()
        savePlace()
    }

    /**
     * Reports how far the finger is from where it started, together with the place of the window at
     * that moment. Positions on the screen are used, because the window itself moves or changes
     * size below the finger.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun Modifier.dragging(
        onTap: () -> Unit = {},
        onDrag: (start: IntRect, x: Int, y: Int) -> Unit,
    ): Modifier {
        val drag = remember { Drag() }
        return pointerInteropFilter { event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> drag.start(event)
                MotionEvent.ACTION_MOVE -> drag.move(event, onDrag)
                MotionEvent.ACTION_UP -> if (drag.moved) endDrag() else onTap()
                MotionEvent.ACTION_CANCEL -> if (drag.moved) endDrag()
            }
            true
        }
    }

    private inner class Drag {
        var moved = false
            private set

        private var x = 0f
        private var y = 0f
        private var place = IntRect.Zero

        fun start(event: MotionEvent) {
            moved = false
            x = event.rawX
            y = event.rawY
            screen = availableSize()
            place = place()
        }

        fun move(event: MotionEvent, onDrag: (IntRect, Int, Int) -> Unit) {
            if (!moved) {
                if (abs(event.rawX - x) < touchSlop && abs(event.rawY - y) < touchSlop) return
                // Starting from here avoids a jump.
                moved = true
                x = event.rawX
                y = event.rawY
            }
            onDrag(place, (event.rawX - x).roundToInt(), (event.rawY - y).roundToInt())
        }
    }

    private fun Dp.toPixels() = (value * density).roundToInt()

    private companion object {
        val MIN_WIDTH = 260.dp
        val MIN_HEIGHT = 300.dp
        val BUBBLE_SIZE = 56.dp
        /** Half of the button, which is therefore round. */
        val CORNER = 28.dp
        const val OPENING_MILLIS = 280
        const val CLOSING_MILLIS = 150
        val OPENING_EASING = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    }
}

/** A rounded rectangle that covers only the first part of what it clips. */
private class PartShape(private val part: IntSize, private val corner: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Rounded(
            RoundRect(part.toSize().toRect(), CornerRadius(with(density) { corner.toPx() }))
        )
}
