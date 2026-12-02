// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.dialogs

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.createPrefKeyForBooleanSettings
import helium314.keyboard.latin.settings.findIndexOfDefaultSetting
import helium314.keyboard.latin.settings.getProfileAwarePrefKey
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.ScreenProfile
import helium314.keyboard.latin.utils.ScreenProfileProvider
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.preferences.Preference
import kotlin.math.roundToInt

private const val HEIGHT_MIN = 0.3f
private const val HEIGHT_MAX = 1.5f
private const val SIDE_MIN = 0f
private const val SIDE_MAX = 3f
private const val BOTTOM_MIN = 0f
private const val BOTTOM_MAX = 5f

/**
 * The size settings of the keyboard as the current screen uses them: the same keys the keyboard reads
 * (see [Settings.readHeightScale], [Settings.readSidePaddingScale], [Settings.readBottomPaddingScale]).
 * Values are written to the key the keyboard reads first, so a saved size always takes effect.
 */
private class KeyboardSizePrefs(private val context: Context, private val prefs: SharedPreferences) {
    val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val profile = ScreenProfileProvider.getScreenProfile(context)
    private val foldableLarge = profile.isLarge() && !ScreenProfileProvider.isTablet(context)
    val split = Settings.readSplitKeyboardEnabled(prefs, landscape, profile)

    private val heightIndex = findIndexOfDefaultSetting(landscape)
    private val sideIndex = findIndexOfDefaultSetting(landscape, split)

    val defaultHeight = (if (profile.isLarge()) Defaults.PREF_UNFOLDED_KEYBOARD_HEIGHT_SCALE else Defaults.PREF_KEYBOARD_HEIGHT_SCALE)[heightIndex]
    val defaultBottom = (if (profile.isLarge()) Defaults.PREF_UNFOLDED_BOTTOM_PADDING_SCALE else Defaults.PREF_BOTTOM_PADDING_SCALE)[heightIndex]
    val defaultSide = (if (profile.isLarge()) Defaults.PREF_UNFOLDED_SIDE_PADDING_SCALE else Defaults.PREF_SIDE_PADDING_SCALE)[sideIndex]

    fun readHeight() = Settings.readHeightScale(prefs, landscape, profile)
    fun readBottom() = Settings.readBottomPaddingScale(prefs, landscape, profile)
    fun readSide() = Settings.readSidePaddingScale(prefs, landscape, split, profile)

    /** Keys checked by getProfileAwareFloat, in its order, and the key to use when none of them is set. */
    private fun profileAwareChain(prefix: String): Pair<List<String>, String> {
        val base = createPrefKeyForBooleanSettings(prefix, heightIndex, 1)
        val unfolded = "${base.substringBeforeLast("_")}_large_${base.substringAfterLast("_")}"
        val chain = if (profile.isLarge())
            listOf(getProfileAwarePrefKey(base, profile), unfolded, "${base}_large", base)
        else listOf(getProfileAwarePrefKey(base, profile), base)
        // an unfolded foldable must not change the folded screen, which reads the base key
        return chain to (if (foldableLarge) unfolded else base)
    }

    private fun sideChain(): Pair<List<String>, String> {
        val normal = createPrefKeyForBooleanSettings(Settings.PREF_SIDE_PADDING_SCALE_PREFIX, sideIndex, 2)
        if (!profile.isLarge()) return listOf(normal) to normal
        val large = createPrefKeyForBooleanSettings(Settings.PREF_UNFOLDED_SIDE_PADDING_SCALE_PREFIX, sideIndex, 2)
        return listOf(large, normal) to (if (foldableLarge) large else normal)
    }

    private fun SharedPreferences.Editor.write(chainAndFallback: Pair<List<String>, String>, value: Float) {
        val (chain, fallback) = chainAndFallback
        putFloat(chain.firstOrNull { prefs.contains(it) } ?: fallback, value)
    }

    fun save(height: Float, side: Float, bottom: Float) {
        prefs.edit {
            write(profileAwareChain(Settings.PREF_KEYBOARD_HEIGHT_SCALE_PREFIX), height)
            write(sideChain(), side)
            write(profileAwareChain(Settings.PREF_BOTTOM_PADDING_SCALE_PREFIX), bottom)
        }
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
    }
}

/** Settings entry that opens [KeyboardResizeDialog]. */
@Composable
fun KeyboardResizePreference(name: String, description: String?, onSaved: () -> Unit = {}) {
    var show by remember { mutableStateOf(false) }
    Preference(name = name, description = description, onClick = { show = true })
    if (show)
        KeyboardResizeDialog(onDismissRequest = { show = false }, onSaved = onSaved)
}

/**
 * Shows a stand-in of the keyboard at its real size and position. The top edge sets the height, the side edges set
 * the width (side padding), and the bottom edge lifts the keys (bottom padding). Saved for the current orientation.
 */
@Composable
fun KeyboardResizeDialog(onDismissRequest: () -> Unit, onSaved: () -> Unit = {}) {
    val ctx = LocalContext.current
    val orientation = LocalConfiguration.current.orientation
    val sizePrefs = remember(orientation) { KeyboardSizePrefs(ctx, ctx.prefs()) }
    val res = ctx.resources
    val density = LocalDensity.current

    // geometry in pixels, as the keyboard computes it
    val screenWidth = remember(orientation) { ResourceUtils.getDefaultKeyboardWidth(ctx).toFloat() }
    val showsNumberRow = ctx.prefs().getBoolean(Settings.PREF_SHOW_NUMBER_ROW, Defaults.PREF_SHOW_NUMBER_ROW)
    val baseHeight = remember(orientation) { ResourceUtils.getDefaultKeyboardHeight(res, showsNumberRow).toFloat() }
    val stripHeight = remember(orientation) { ResourceUtils.getSuggestionsStripHeight(res).toFloat() }
    val screenHeight = res.displayMetrics.heightPixels.toFloat()
    // keep room for the buttons above the keyboard
    // (but never below the saved height, so opening and saving does not shrink the keyboard)
    val maxHeightScale = remember(orientation) {
        maxOf(
            ((screenHeight - stripHeight - with(density) { 160.dp.toPx() }) / baseHeight).coerceIn(HEIGHT_MIN + 0.1f, HEIGHT_MAX),
            sizePrefs.readHeight().coerceAtMost(HEIGHT_MAX)
        )
    }

    var heightScale by remember(orientation) { mutableFloatStateOf(sizePrefs.readHeight().coerceIn(HEIGHT_MIN, maxHeightScale)) }
    var sideScale by remember(orientation) { mutableFloatStateOf(sizePrefs.readSide().coerceIn(SIDE_MIN, SIDE_MAX)) }
    var bottomScale by remember(orientation) { mutableFloatStateOf(sizePrefs.readBottom().coerceIn(BOTTOM_MIN, BOTTOM_MAX)) }

    val keyboardHeight = baseHeight * heightScale
    val sidePaddingUnit = res.getFraction(R.fraction.config_keyboard_left_padding, screenWidth.toInt(), screenWidth.toInt())
    val sidePadding = sidePaddingUnit * sideScale
    val handleHalf = with(density) { 16.dp.toPx() }
    val bottomUnit = res.getFraction(R.fraction.config_keyboard_bottom_padding_holo, keyboardHeight.toInt(), keyboardHeight.toInt())
    val bottomPadding = bottomUnit * bottomScale
    val topPadding = res.getFraction(R.fraction.config_keyboard_top_padding_holo, keyboardHeight.toInt(), keyboardHeight.toInt())

    fun Float.pxToDp() = with(density) { this@pxToDp.toDp() }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))) {
            // instructions and buttons, drawn above the keyboard if a tall keyboard reaches them
            Column(
                Modifier.align(Alignment.TopCenter).zIndex(1f).statusBarsPadding().padding(16.dp).fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.resize_keyboard_title), style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(
                    stringResource(R.string.resize_keyboard_instructions) + "\n" +
                        stringResource(if (sizePrefs.landscape) R.string.landscape else R.string.portrait) +
                        (if (sizePrefs.split) " · " + stringResource(R.string.split) else ""),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(
                        R.string.resize_keyboard_values,
                        (100 * heightScale).roundToInt(),
                        (100 * (screenWidth - 2 * sidePadding) / screenWidth).roundToInt(),
                        (100 * bottomScale).roundToInt()
                    ),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = {
                        heightScale = sizePrefs.defaultHeight.coerceIn(HEIGHT_MIN, maxHeightScale)
                        sideScale = sizePrefs.defaultSide
                        bottomScale = sizePrefs.defaultBottom
                    }) { Text(stringResource(R.string.button_default)) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismissRequest) { Text(stringResource(android.R.string.cancel)) }
                    Button(onClick = {
                        sizePrefs.save(heightScale, sideScale, bottomScale)
                        onSaved()
                        onDismissRequest()
                    }) { Text(stringResource(R.string.save)) }
                }
            }

            // the keyboard stand-in, docked at the bottom like the real one
            Box(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    .width(screenWidth.pxToDp()).height((stripHeight + keyboardHeight).pxToDp())
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Column(Modifier.fillMaxSize()) {
                    ToolbarStandIn(Modifier.fillMaxWidth().height(stripHeight.pxToDp()))
                    Box(Modifier.fillMaxWidth().height(keyboardHeight.pxToDp())) {
                        KeysStandIn(
                            Modifier.fillMaxSize().padding(
                                start = sidePadding.pxToDp(), end = sidePadding.pxToDp(),
                                top = topPadding.pxToDp(), bottom = bottomPadding.pxToDp()
                            ),
                            rows = if (showsNumberRow) 5 else 4,
                            split = sizePrefs.split
                        )
                        // left / right edges: width
                        SideHandle(
                            Modifier.align(Alignment.CenterStart).offset { IntOffset((sidePadding - handleHalf).coerceAtLeast(0f).roundToInt(), 0) },
                            onDrag = { dx -> sideScale = ((sideScale * sidePaddingUnit + dx) / sidePaddingUnit).coerceIn(SIDE_MIN, SIDE_MAX) }
                        )
                        SideHandle(
                            Modifier.align(Alignment.CenterEnd).offset { IntOffset(-(sidePadding - handleHalf).coerceAtLeast(0f).roundToInt(), 0) },
                            onDrag = { dx -> sideScale = ((sideScale * sidePaddingUnit - dx) / sidePaddingUnit).coerceIn(SIDE_MIN, SIDE_MAX) }
                        )
                        // bottom edge: lift
                        EdgeHandle(
                            Modifier.align(Alignment.BottomCenter).offset { IntOffset(0, -(bottomPadding - handleHalf).coerceAtLeast(0f).roundToInt()) },
                            onDrag = { dy ->
                                if (bottomUnit > 0f)
                                    bottomScale = ((bottomScale * bottomUnit - dy) / bottomUnit).coerceIn(BOTTOM_MIN, BOTTOM_MAX)
                            }
                        )
                    }
                }
                // top edge: height
                EdgeHandle(
                    Modifier.align(Alignment.TopCenter),
                    onDrag = { dy -> heightScale = ((heightScale * baseHeight - dy) / baseHeight).coerceIn(HEIGHT_MIN, maxHeightScale) }
                )
                // outline of the resize frame
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

@Composable
private fun ToolbarStandIn(modifier: Modifier) {
    Row(modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly) {
        repeat(6) {
            Box(Modifier.size(18.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(50)))
        }
    }
}

@Composable
private fun KeysStandIn(modifier: Modifier, rows: Int, split: Boolean) {
    // relative key widths per row, roughly a QWERTY layout
    val letterRows = listOf(
        List(10) { 1f },
        listOf(0.5f) + List(9) { 1f } + listOf(0.5f),
        listOf(1.5f) + List(7) { 1f } + listOf(1.5f),
        listOf(1.5f, 1f, 4.5f, 1f, 1.5f),
    )
    val allRows = if (rows == 5) listOf(List(10) { 1f }) + letterRows else letterRows
    Column(modifier) {
        allRows.forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f)) {
                row.forEachIndexed { i, w ->
                    if (split && i == row.size / 2) Spacer(Modifier.weight(2f))
                    StandInKey(w, spacer = row.size == 11 && (i == 0 || i == row.lastIndex))
                }
            }
        }
    }
}

@Composable
private fun RowScope.StandInKey(weight: Float, spacer: Boolean) {
    if (spacer) {
        Spacer(Modifier.weight(weight))
        return
    }
    Box(
        Modifier.weight(weight).fillMaxHeight().padding(horizontal = 2.dp, vertical = 3.dp)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(6.dp))
    )
}

@Composable
private fun EdgeHandle(modifier: Modifier, onDrag: (Float) -> Unit) {
    val currentOnDrag by rememberUpdatedState(onDrag)
    Box(
        modifier.width(120.dp).height(32.dp)
            .pointerInput(Unit) { detectDragGestures { change, amount -> change.consume(); currentOnDrag(amount.y) } },
        contentAlignment = Alignment.Center
    ) {
        HandleBar(Modifier.width(56.dp).height(8.dp))
    }
}

@Composable
private fun SideHandle(modifier: Modifier, onDrag: (Float) -> Unit) {
    val currentOnDrag by rememberUpdatedState(onDrag)
    Box(
        modifier.width(32.dp).height(120.dp)
            .pointerInput(Unit) { detectDragGestures { change, amount -> change.consume(); currentOnDrag(amount.x) } },
        contentAlignment = Alignment.Center
    ) {
        HandleBar(Modifier.width(8.dp).height(56.dp))
    }
}

@Composable
private fun HandleBar(modifier: Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)))
}
