package io.github.gaab7564.standin.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import io.github.gaab7564.standin.PhotoPickerActivity
import io.github.gaab7564.standin.R
import io.github.gaab7564.standin.Settings
import io.github.gaab7564.standin.Store
import io.github.gaab7564.standin.core.DEFAULT_SENSOR_ASPECT
import io.github.gaab7564.standin.core.Extent
import io.github.gaab7564.standin.core.Pose
import io.github.gaab7564.standin.core.fillScale
import io.github.gaab7564.standin.core.fitScale
import io.github.gaab7564.standin.core.photoToFrame
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun PhotoTab(store: Store, settings: Settings, modifier: Modifier = Modifier) {
    // Turning the phone turns the camera frame too.
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val frame = if (wide) Extent(DEFAULT_SENSOR_ASPECT, 1f) else Extent(1f, DEFAULT_SENSOR_ASPECT)
    val photo by rememberPhoto(store, settings.selected, 1280)
    val scope = rememberCoroutineScope()
    val glide = remember(store) { PoseGlide(store, scope) }
    PhotoLayout(
        frame,
        modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        editor = { Editor(settings, photo, frame, Modifier, store::updatePose) },
        controls = {
            val scroll = rememberScrollState()
            Column(
                Modifier.scrollMarker(scroll).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PhotoStrip(store, settings)
                AnimatedVisibility(settings.selected != 0L) {
                    PoseControls(settings.pose, photo, frame, glide::to, store::updatePose)
                }
                BackgroundChoice(settings.background, store::setBackground)
            }
        },
    )
}

/**
 * The photo never scrolls away: only the controls do, below it or, in a wide space, next to it.
 * While the user resizes the window only the measures change, without composing anything again.
 */
@Composable
private fun PhotoLayout(
    frame: Extent,
    modifier: Modifier,
    editor: @Composable () -> Unit,
    controls: @Composable () -> Unit,
) {
    var wide by remember { mutableStateOf<Boolean?>(null) }
    // From 0, controls below, to 1, controls beside. There is nothing to animate at the start.
    val beside = remember { Animatable(UNKNOWN) }
    val density = LocalDensity.current
    LaunchedEffect(wide) {
        val target = if (wide ?: return@LaunchedEffect) 1f else 0f
        if (beside.value == UNKNOWN) beside.snapTo(target) else beside.animateTo(target, tween(250))
    }
    Layout(
        listOf(editor, controls),
        modifier.onSizeChanged { wide = density.isWide(it.width, it.height, wide == true) },
    ) { (editors, controlLists), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val fraction =
            if (beside.value != UNKNOWN) beside.value
            else if (isWide(width, height, false)) 1f else 0f

        val gap = 12.dp.roundToPx()
        val half = ((width - gap) * 0.45f).roundToInt()
        val tallest = minOf(height * 0.55f, width * frame.height / frame.width).roundToInt()
        val editorPlace = lerp(IntRect(0, 0, width, tallest), IntRect(0, 0, half, height), fraction)
        val controlsPlace =
            if (fraction < 0.5f) IntRect(0, minOf(tallest + gap, height), width, height)
            else IntRect(half + gap, 0, width, height)

        val editorContent = editors.single().measure(editorPlace.toConstraints())
        val controlsContent = controlLists.single().measure(controlsPlace.toConstraints())
        layout(width, height) {
            editorContent.place(editorPlace.topLeft)
            // The controls fade out in one place and in at the other.
            controlsContent.placeWithLayer(controlsPlace.topLeft) {
                alpha = abs(1f - 2f * fraction)
            }
        }
    }
}

private const val UNKNOWN = -1f

/**
 * Whether the controls have enough room next to the photo. Near the limit the answer stays the
 * same, or a trembling finger would change it all the time.
 */
private fun Density.isWide(width: Int, height: Int, before: Boolean): Boolean {
    val tolerance = if (before) 0.95f else 1.05f
    return width > height * tolerance && width > 380.dp.toPx() * tolerance
}

private fun IntRect.toConstraints() = Constraints.fixed(width, height)

/** A thin bar in the right margin that shows that there is more, and where. */
@Composable
private fun Modifier.scrollMarker(state: ScrollState): Modifier {
    val color = MaterialTheme.colorScheme.outline
    return drawWithContent {
        drawContent()
        if (state.maxValue in 1..<Int.MAX_VALUE) {
            val total = size.height + state.maxValue
            val width = 4.dp.toPx()
            drawRoundRect(
                color,
                topLeft = Offset(size.width + width, size.height * state.value / total),
                size = Size(width, size.height * size.height / total),
                cornerRadius = CornerRadius(width / 2),
            )
        }
    }
}

@Composable
private fun rememberPhoto(store: Store, id: Long, maxSide: Int) =
    produceState<Bitmap?>(null, id) {
        value = null
        if (id != 0L) value = withContext(Dispatchers.IO) { store.library.load(id, maxSide) }
    }

/**
 * Shows the frame of the camera as other people see it, so the front camera is not mirrored. The
 * fingers may also be next to the frame, which leaves more room in a small window.
 */
@Composable
private fun Editor(
    settings: Settings,
    photo: Bitmap?,
    frame: Extent,
    modifier: Modifier,
    onChange: ((Pose) -> Pose) -> Unit,
) {
    val change by rememberUpdatedState(onChange)
    val photoAlpha = remember { Animatable(0f) }
    LaunchedEffect(photo) {
        photoAlpha.snapTo(0f)
        if (photo != null) photoAlpha.animateTo(1f, tween(220))
    }
    val background by animateColorAsState(Color(settings.background))
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier.pointerInput(frame) {
            detectTransformGestures { focus, pan, zoom, _ ->
                // Pixels to short sides of the frame, from the middle.
                val unit = maxOf(frame.width / size.width, frame.height / size.height)
                change { pose ->
                    pose.transformed(
                        panX = pan.x * unit,
                        panY = pan.y * unit,
                        zoom = zoom,
                        focusX = (focus.x - pan.x - size.width / 2f) * unit,
                        focusY = (focus.y - pan.y) * unit - frame.height / 2,
                    )
                }
            }
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            Modifier.aspectRatio(frame.width / frame.height)
                .clip(shape)
                .border(1.dp, MaterialTheme.colorScheme.outline, shape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(background)
                if (photo != null) {
                    val map = photoToFrame(settings.pose, photo.width, photo.height, frame)
                    val matrix = Matrix()
                    matrix.values[Matrix.ScaleX] = map.a * size.width
                    matrix.values[Matrix.SkewX] = map.b * size.width
                    matrix.values[Matrix.TranslateX] = map.c * size.width
                    matrix.values[Matrix.SkewY] = map.d * size.height
                    matrix.values[Matrix.ScaleY] = map.e * size.height
                    matrix.values[Matrix.TranslateY] = map.f * size.height
                    withTransform({
                        transform(matrix)
                        scale(1f / photo.width, 1f / photo.height, Offset.Zero)
                    }) {
                        drawImage(
                            photo.asImageBitmap(),
                            dstSize = IntSize(photo.width, photo.height),
                            alpha = photoAlpha.value,
                            filterQuality = FilterQuality.Medium,
                        )
                    }
                }
                drawWideFrame(frame)
            }
            AnimatedVisibility(settings.photos.isEmpty(), enter = fadeIn(), exit = fadeOut()) {
                Text(
                    stringResource(R.string.no_photo),
                    Modifier.padding(16.dp),
                    color = if (Color(settings.background).red > 0.4f) Color.Black else Color.White,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** Many apps, and all videos, show only this part of the frame. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWideFrame(frame: Extent) {
    val short = DEFAULT_SENSOR_ASPECT * 9f / 16f
    val part =
        if (frame.width > frame.height) Size(size.width, size.height * short)
        else Size(size.width * short, size.height)
    drawRect(
        Color.Gray,
        topLeft = Offset((size.width - part.width) / 2, (size.height - part.height) / 2),
        size = part,
        style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 12f))),
    )
}

@Composable
private fun PhotoStrip(store: Store, settings: Settings) {
    val context = LocalContext.current
    LazyRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "add") {
            FilledTonalIconButton(
                {
                    context.startActivity(
                        Intent(context, PhotoPickerActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                },
                Modifier.size(56.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_photo))
            }
        }
        items(settings.photos, key = { it }) { id ->
            val selected = id == settings.selected
            val thumbnail by rememberPhoto(store, id, 192)
            val colors = MaterialTheme.colorScheme
            val edge by animateDpAsState(if (selected) 3.dp else 1.dp)
            val edgeColor by
                animateColorAsState(if (selected) colors.primary else colors.outlineVariant)
            Box(
                Modifier.animateItem()
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(edge, edgeColor, RoundedCornerShape(16.dp))
                    .clickable { store.select(id) }
            ) {
                thumbnail?.let {
                    Image(
                        it.asImageBitmap(),
                        stringResource(R.string.photo),
                        Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }
        if (settings.selected != 0L) {
            item(key = "delete") {
                FilledTonalIconButton(
                    { store.deletePhoto(settings.selected) },
                    Modifier.animateItem().size(56.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        stringResource(R.string.remove_photo),
                    )
                }
            }
        }
    }
}

@Composable
private fun PoseControls(
    pose: Pose,
    photo: Bitmap?,
    frame: Extent,
    onButton: ((Pose) -> Pose) -> Unit,
    onChange: ((Pose) -> Pose) -> Unit,
) {
    Section(R.string.position) {
        Column(Modifier.fillMaxWidth()) {
            val range = ln(Pose.MAX_SCALE / Pose.MIN_SCALE)
            LabelledSlider(
                stringResource(R.string.size, (pose.scale * 100).roundToInt()),
                ln(pose.scale / Pose.MIN_SCALE) / range,
                0f..1f,
                onStep = { step -> onButton { it.copy(scale = it.scale * 1.03f.pow(step)) } },
            ) { value ->
                val scale = Pose.MIN_SCALE * (Pose.MAX_SCALE / Pose.MIN_SCALE).pow(value)
                onChange { it.copy(scale = scale) }
            }
            LabelledSlider(
                stringResource(R.string.rotation, pose.rotation.roundToInt()),
                pose.rotation,
                -180f..180f,
                onStep = { step -> onButton { it.copy(rotation = it.rotation + step) } },
            ) { value ->
                val straight = (value / 90f).roundToInt() * 90f
                val rotation = if (abs(value - straight) < 4f) straight else value
                onChange { it.copy(rotation = rotation) }
            }
        }
        // The photo may still be loading.
        val reset = { scaleOf: (Int, Int, Extent) -> Float ->
            if (photo != null) {
                val scale = scaleOf(photo.width, photo.height, frame)
                onButton { Pose(scale = scale, mirrored = it.mirrored) }
            }
        }
        ButtonPair {
            PoseButton(R.string.fit) { reset(::fitScale) }
            PoseButton(R.string.fill) { reset(::fillScale) }
        }
        ButtonPair {
            PoseButton(R.string.center) { onButton { it.copy(centerX = 0f, centerY = 0f) } }
            PoseButton(R.string.mirror, active = pose.mirrored) {
                onButton { it.copy(mirrored = !it.mirrored) }
            }
        }
    }
}

@Composable
private fun ButtonPair(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** [active] is null for a button that does something once instead of staying on. */
@Composable
private fun RowScope.PoseButton(name: Int, active: Boolean? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by
        animateColorAsState(if (active == true) colors.primary else colors.secondaryContainer)
    val content by
        animateColorAsState(if (active == true) colors.onPrimary else colors.onSecondaryContainer)
    Button(
        onClick,
        Modifier.weight(1f).semantics { if (active != null) selected = active },
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Text(stringResource(name), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LabelledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onStep: (Int) -> Unit,
    onChange: (Float) -> Unit,
) {
    // In a narrow window, or with large text, the buttons go below the label.
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge)
        Row {
            IconButton({ onStep(-1) }) {
                Icon(painterResource(R.drawable.ic_remove), stringResource(R.string.less))
            }
            IconButton({ onStep(1) }) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.more))
            }
        }
    }
    Slider(value, onChange, valueRange = range)
}

private val BACKGROUNDS =
    listOf(
        R.string.black to 0xFF000000.toInt(),
        R.string.gray to 0xFF808080.toInt(),
        R.string.white to 0xFFFFFFFF.toInt(),
    )

@Composable
private fun BackgroundChoice(selected: Int, onSelect: (Int) -> Unit) {
    Section(R.string.background) { Choice(BACKGROUNDS, selected, onSelect = onSelect) }
}
