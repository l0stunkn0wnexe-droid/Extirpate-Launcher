/*
 * Extirpate Launcher (fork of Zalith Launcher 2)
 *
 * This file is part of Extirpate Launcher and is distributed under the terms of the
 * GNU General Public License v3.0 (see LICENSE).
 *
 * The draggable lens ("droplet") is adapted from PrismalAGSL's PrismalGlassBottomTabs
 * (MIT, https://github.com/styropyr0/PrismalAGSL), through Ray Launcher's RayGlassBottomTabs
 * (GPL-3.0, https://github.com/KedaMC/RayLauncher). Keep both credits in THIRD_PARTY_NOTICES.md.
 */

package android.zeryth.launcher.ui.screens.main

import android.zeryth.launcher.R
import android.zeryth.launcher.setting.LauncherSettings
import android.zeryth.launcher.ui.screens.NestedNavKey
import android.zeryth.launcher.ui.screens.NormalNavKey
import android.zeryth.launcher.ui.screens.content.elements.backgroundGlass
import android.zeryth.launcher.ui.theme.cardColor
import android.zeryth.launcher.ui.theme.onCardColor
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.styropyr0.prismal.depth.PrismalDepthInset
import com.styropyr0.prismal.depth.PrismalDepthShadow
import com.styropyr0.prismal.drawPrismalGlass
import com.styropyr0.prismal.effects.prismalLens
import com.styropyr0.prismal.interactive.PrismalPressRipple
import com.styropyr0.prismal.interactive.PrismalSpringMotion
import com.styropyr0.prismal.shapes.PrismalCapsule
import com.styropyr0.prismal.sources.prismalGlassLayer
import com.styropyr0.prismal.sources.rememberPrismalGlassLayer
import com.styropyr0.prismal.specular.PrismalSpecular
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

//region Tabs and screen mapping

/**
 * Destinations the lens can sit on, left to right.
 * The Files button sits in front of them. It is an action, so the lens never lands on it.
 */
enum class MainNavTab(
    @param:DrawableRes val icon: Int,
    @param:StringRes val label: Int
) {
    MULTIPLAYER(R.drawable.ic_group_filled, R.string.terracotta),
    HOME(R.drawable.ic_home_filled, R.string.generic_main_menu),
    DOWNLOAD(R.drawable.ic_download_2_filled, R.string.generic_download),
    SETTINGS(R.drawable.ic_settings_filled, R.string.generic_setting)
}

/**
 * The tab a main-screen key belongs to. Returns null for screens that should leave the highlight
 * where it was (web view, file selector, log view, anything added later).
 */
fun navTabOf(key: Any?): MainNavTab? = when (key) {
    null,
    is NormalNavKey.LauncherMain,
    is NormalNavKey.AccountManager,
    is NormalNavKey.VersionsManager,
    is NestedNavKey.VersionSettings,
    is NestedNavKey.VersionExport -> MainNavTab.HOME

    is NormalNavKey.Multiplayer -> MainNavTab.MULTIPLAYER

    is NestedNavKey.Download,
    is NestedNavKey.AddonInfo -> MainNavTab.DOWNLOAD

    is NestedNavKey.Settings,
    is NormalNavKey.License -> MainNavTab.SETTINGS

    else -> null
}

/** Highlighted tab for the current main-screen key. Screens without a tab keep the previous one. */
@Composable
fun rememberSelectedNavTab(mainScreenKey: Any?): MainNavTab {
    val mapped = navTabOf(mainScreenKey)
    var last by remember { mutableStateOf(MainNavTab.HOME) }
    LaunchedEffect(mapped) {
        if (mapped != null) last = mapped
    }
    return mapped ?: last
}

//endregion

//region Navigation bar

/**
 * Top navigation pill: Files, Multiplayer, Home, Download, Settings.
 *
 * - Background: the launcher's menu blur (card colour veil over the pre-blurred wallpaper), so it
 *   follows the same blur setting as every other card.
 * - Lens: a draggable liquid glass droplet over the current destination. The icon under it is
 *   drawn in the Material You accent ([MaterialTheme.colorScheme] primary) instead of Prismal's
 *   default iOS blue.
 * - Tapping the lens re-runs navigation for its tab, so Home still takes you back to the main
 *   menu from a sub-screen, like the old Home button did.
 *
 * @param onNavigate Called with the tab to open. Callers should ignore it when already there.
 * @param onOpenFiles Called by the Files button.
 */
@Composable
fun GlassNavigationBar(
    selectedTab: MainNavTab,
    onNavigate: (MainNavTab) -> Unit,
    onOpenFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs = MainNavTab.entries
    //Slot 0 is the Files button, slots 1..n are the destinations the lens can move between
    val slotCount = tabs.size + 1

    val currentSelected by rememberUpdatedState(selectedTab)
    val currentOnNavigate by rememberUpdatedState(onNavigate)
    val currentOnOpenFiles by rememberUpdatedState(onOpenFiles)
    //The tab group restarts its effects when these lambdas change identity, so they are created once
    val selectedSlot = remember { { currentSelected.ordinal + 1 } }
    val onSlotSelected: (Int) -> Unit = remember {
        { slot ->
            MainNavTab.entries.getOrNull(slot - 1)?.let { tab ->
                if (tab != currentSelected) currentOnNavigate(tab)
            }
        }
    }
    val onLensTapped: () -> Unit = remember { { currentOnNavigate(currentSelected) } }

    //Same recipe as BackgroundCard: card colour veil on top of the blurred wallpaper
    val veil = cardColor(true)
    val opaqueBase = cardColor(false).copy(alpha = 1f)
    val blur = LauncherSettings.backgroundBlur.state
    val barBackground = Modifier
        .background(veil)
        .backgroundGlass(blur, veil)
    //The lens looks at an opaque copy of the bar, otherwise the icon under it would show twice
    val lensBarBackground = Modifier
        .background(opaqueBase)
        .background(veil)
        .backgroundGlass(blur, veil)

    val colors = MaterialTheme.colorScheme
    val iconColor = onCardColor()

    GlassNavTabs(
        selectedTabIndex = selectedSlot,
        onTabSelected = onSlotSelected,
        onSelectedTabTapped = onLensTapped,
        tabsCount = slotCount,
        firstSelectableIndex = 1,
        barBackground = barBackground,
        lensBarBackground = lensBarBackground,
        lensContentTint = colors.primary,
        isLightTheme = colors.surface.luminance() >= 0.5f,
        modifier = modifier.width(NavTabWidth * slotCount + NavBarPadding * 2)
    ) {
        GlassNavTab(
            onClick = { currentOnOpenFiles() },
            role = Role.Button,
            showRipple = true
        ) {
            Icon(
                modifier = Modifier.size(NavIconSize),
                painter = painterResource(R.drawable.ic_folder_filled),
                contentDescription = null,
                tint = iconColor
            )
        }

        tabs.forEach { tab ->
            GlassNavTab(onClick = { currentOnNavigate(tab) }) {
                Icon(
                    modifier = Modifier.size(NavIconSize),
                    painter = painterResource(tab.icon),
                    contentDescription = stringResource(tab.label),
                    tint = iconColor
                )
            }
        }
    }
}

//endregion

//region Tab group with the lens (adapted from PrismalGlassBottomTabs)

/**
 * Differences from Prismal's own tab bar:
 * - The bar background comes from the caller (menu blur) instead of a Prismal glass panel, so the
 *   lens samples only the bar itself and no wallpaper layer has to be plumbed through the app.
 * - The lens can only travel between [firstSelectableIndex] and the last slot, which keeps the
 *   leading Files slot a plain button.
 * - The hidden copy of the bar that the lens looks through is non-interactive, so the visible
 *   row keeps its own clicks and ripples.
 * - Taps on the lens itself are reported through [onSelectedTabTapped].
 *
 * Every child of [content] must be a [GlassNavTab]; there must be exactly [tabsCount] of them.
 */
@Composable
private fun GlassNavTabs(
    selectedTabIndex: () -> Int,
    onTabSelected: (index: Int) -> Unit,
    onSelectedTabTapped: () -> Unit,
    tabsCount: Int,
    firstSelectableIndex: Int,
    barBackground: Modifier,
    lensBarBackground: Modifier,
    lensContentTint: Color,
    isLightTheme: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val density = LocalDensity.current
    val lastIndex = tabsCount - 1
    val firstIndex = firstSelectableIndex.coerceIn(0, lastIndex)
    val lensHeight = NavBarHeight - NavBarPadding * 2
    //The lens values were tuned for Prismal's 56dp droplet, scale them to this bar
    val effectScale = lensHeight / 56.dp
    val latestOnTabSelected by rememberUpdatedState(onTabSelected)
    val latestLensTap by rememberUpdatedState(onSelectedTabTapped)

    //Records the inside of the bar (background and recoloured icons) for the lens to look through
    val tabsBackdrop = rememberPrismalGlassLayer()
    tabsBackdrop.readSamplingState()

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        val padPx = with(density) { NavBarPadding.toPx() }
        val maxWidthPx = constraints.maxWidth
        val tabWidth = (maxWidthPx.toFloat() - padPx * 2f) / tabsCount

        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(padPx, maxWidthPx) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / maxWidthPx).fastCoerceIn(-1f, 1f)
                padPx * fraction.sign * EaseOut.transform(abs(fraction))
            }
        }

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        var currentIndex by remember(selectedTabIndex) {
            mutableIntStateOf(selectedTabIndex())
        }
        var dragHighlightIndex by remember { mutableStateOf<Int?>(null) }

        val lens = remember(animationScope, tabsCount, tabWidth, isLtr) {
            PrismalSpringMotion(
                animationScope = animationScope,
                initialValue = selectedTabIndex().toFloat(),
                valueRange = firstIndex.toFloat()..lastIndex.toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = LensPressedScale,
                onDragStarted = {
                    dragHighlightIndex = value.fastRoundToInt().coerceIn(firstIndex, lastIndex)
                },
                onDragStopped = {
                    val targetIndex = targetValue.fastRoundToInt().coerceIn(firstIndex, lastIndex)
                    dragHighlightIndex = targetIndex
                    currentIndex = targetIndex
                    animateToValue(targetIndex.toFloat())
                    animationScope.launch {
                        offsetAnimation.animateTo(
                            0f,
                            spring(1f, 300f, 0.5f)
                        )
                    }
                },
                onDrag = { _, dragAmount ->
                    val nextValue =
                        (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f).fastCoerceIn(
                            firstIndex.toFloat(),
                            lastIndex.toFloat()
                        )
                    updateValue(nextValue)
                    dragHighlightIndex = nextValue.fastRoundToInt()
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                }
            )
        }

        val haptic = LocalHapticFeedback.current
        LaunchedEffect(haptic) {
            snapshotFlow { dragHighlightIndex ?: currentIndex }
                .drop(1)
                .collect {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
        }
        LaunchedEffect(selectedTabIndex) {
            snapshotFlow { selectedTabIndex() }
                .collectLatest { index ->
                    currentIndex = index
                    dragHighlightIndex = null
                }
        }
        LaunchedEffect(lens) {
            snapshotFlow { currentIndex }
                .drop(1)
                .collectLatest { index ->
                    lens.animateToValue(index.toFloat())
                    latestOnTabSelected(index)
                }
        }

        val pressRipple = remember(animationScope, tabWidth, padPx, isLtr) {
            PrismalPressRipple(
                animationScope = animationScope,
                intensity = LensPressGlow,
                position = { size, _ ->
                    val centerX = (lens.value + 0.5f) * tabWidth + padPx
                    Offset(
                        if (isLtr) centerX + panelOffset else size.width - centerX + panelOffset,
                        size.height / 2f
                    )
                }
            )
        }

        //What you see: the bar with the menu-blur background and the normal icons
        CompositionLocalProvider(
            LocalGlassNavTabScale provides {
                lerp(1f, 1.05f, lens.pressProgress)
            }
        ) {
            Row(
                modifier = Modifier
                    .graphicsLayer {
                        translationX = panelOffset
                        if (size.width > 0f) {
                            val scale = lerp(1f, 1f + padPx * 4f / size.width, lens.pressProgress)
                            scaleX = scale
                            scaleY = scale
                        }
                    }
                    .height(NavBarHeight)
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .then(barBackground)
                    .padding(NavBarPadding),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }

        //What the lens looks through: an opaque copy of the bar with the icons in the accent colour
        CompositionLocalProvider(
            LocalGlassNavTabScale provides {
                lerp(1f, LensIconScale, lens.pressProgress)
            },
            LocalGlassNavTabInteractive provides false
        ) {
            Row(
                modifier = Modifier
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .prismalGlassLayer(tabsBackdrop)
                    .graphicsLayer {
                        translationX = panelOffset
                    }
                    .height(NavBarHeight)
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .then(lensBarBackground)
                    .then(pressRipple.modifier)
                    .padding(NavBarPadding)
                    .drawWithContent {
                        val paint = Paint().apply {
                            colorFilter = ColorFilter.tint(lensContentTint)
                        }
                        drawContext.canvas.saveLayer(
                            Rect(0f, 0f, size.width, size.height),
                            paint
                        )
                        drawContent()
                        drawContext.canvas.restore()
                    },
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }

        //The lens
        Box(
            modifier = Modifier
                .padding(horizontal = NavBarPadding)
                .graphicsLayer {
                    translationX = if (isLtr) {
                        lens.value * tabWidth + panelOffset
                    } else {
                        size.width - (lens.value + 1f) * tabWidth + panelOffset
                    }
                }
                .then(pressRipple.gestureModifier)
                .then(lens.modifier)
                .pointerInput(lens) {
                    //Observe only: a press that did not move the lens counts as a tap on its tab
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val valueAtDown = lens.value
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.pressed })
                        if (abs(lens.value - valueAtDown) < TapMovementInSlots) latestLensTap()
                    }
                }
                .height(lensHeight)
                .fillMaxWidth(1f / tabsCount)
                .drawPrismalGlass(
                    backdrop = tabsBackdrop,
                    shape = { PrismalCapsule() },
                    effects = {
                        val progress = lens.pressProgress
                        prismalLens(
                            refractionHeight = with(density) { (LensRefraction * effectScale).toPx() } * progress,
                            refractionAmount = with(density) { (LensRefraction * effectScale).toPx() } * progress,
                            depthEffect = true,
                            chromaticAberration = LensChromaticAberration
                        )
                    },
                    specular = {
                        PrismalSpecular.Default.copy(alpha = lens.pressProgress)
                    },
                    depthShadow = {
                        PrismalDepthShadow(alpha = lens.pressProgress)
                    },
                    depthInset = {
                        val progress = lens.pressProgress
                        PrismalDepthInset(
                            radius = 8.dp * effectScale * lerp(RestingInsetRadiusFraction, 1f, progress),
                            alpha = lerp(RestingInsetAlpha, 1f, progress)
                        )
                    },
                    layerBlock = {
                        val (sx, sy) = lensScale(lens)
                        scaleX = sx
                        scaleY = sy
                    },
                    onDrawSurface = {
                        val progress = lens.pressProgress
                        drawRect(
                            if (isLightTheme) Color.Black.copy(0.1f)
                            else Color.White.copy(0.1f),
                            alpha = 1f - progress
                        )
                        drawRect(Color.Black.copy(alpha = 0.03f * progress))
                        val glow = progress * LensPressGlow
                        if (glow > 0f) {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.30f * glow),
                                        Color.White.copy(alpha = 0.06f * glow)
                                    )
                                ),
                                blendMode = BlendMode.Plus
                            )
                        }
                    }
                )
        )
    }
}

/** One slot of the bar. Slot width is shared equally, see [GlassNavTabs]. */
@Composable
private fun RowScope.GlassNavTab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: Role = Role.Tab,
    showRipple: Boolean = false,
    content: @Composable () -> Unit
) {
    val scale = LocalGlassNavTabScale.current
    val interactive = LocalGlassNavTabInteractive.current
    Box(
        modifier = modifier
            .clip(CircleShape)
            .then(
                when {
                    !interactive -> Modifier
                    //The Files button is never under the lens, so it needs its own press feedback
                    showRipple -> Modifier.clickable(role = role, onClick = onClick)
                    //Tabs get their feedback from the lens
                    else -> Modifier.clickable(
                        interactionSource = null,
                        indication = null,
                        role = role,
                        onClick = onClick
                    )
                }
            )
            .fillMaxHeight()
            .weight(1f)
            .graphicsLayer {
                val s = scale()
                scaleX = s
                scaleY = s
            },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/** Squash and stretch of the lens while it is dragged. */
private fun lensScale(motion: PrismalSpringMotion): Pair<Float, Float> {
    val velocity = motion.velocity / 10f
    val sx = motion.scaleX / (1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f))
    val sy = motion.scaleY * (1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f))
    return sx to sy
}

/** Scale applied to the icons while the lens is pressed. */
private val LocalGlassNavTabScale = staticCompositionLocalOf<() -> Float> { { 1f } }

/** False inside the hidden copy of the bar, so only the visible row reacts to touches. */
private val LocalGlassNavTabInteractive = staticCompositionLocalOf { true }

//endregion

//region Sizes, tweak to taste

private val NavBarHeight = 36.dp
private val NavBarPadding = 3.dp
private val NavTabWidth = 44.dp
private val NavIconSize = 20.dp

private val LensRefraction = 14.dp
private const val LensPressedScale = 1.3f
private const val LensIconScale = 1.15f
private const val LensChromaticAberration = 0.45f
private const val LensPressGlow = 0.7f
private const val RestingInsetAlpha = 0.5f
private const val RestingInsetRadiusFraction = 0.75f

/** A press that moves the lens by less than this many slots still counts as a tap. */
private const val TapMovementInSlots = 0.05f

//endregion
