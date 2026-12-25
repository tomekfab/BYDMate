package com.bydmate.app.ui.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.bydmate.app.MainActivity
import com.bydmate.app.data.camera.CameraStateMonitor
import com.bydmate.app.data.local.LocalePreferences
import com.bydmate.app.data.vehicle.HelperBootstrap
import com.bydmate.app.diagnostics.Trace
import com.bydmate.app.diagnostics.TraceArea
import com.bydmate.app.service.TrackingService
import com.bydmate.app.data.repository.HybridUsageRepository
import com.bydmate.app.data.repository.UsageLiveBridge
import com.bydmate.app.domain.usage.RealRange
import com.bydmate.app.ui.dashboard.HybridPetrolPresentation
import com.bydmate.app.ui.dashboard.livePetrolPresentation
import com.bydmate.app.data.automation.ActionDispatcher
import com.bydmate.app.data.local.entity.ActionDef
import com.bydmate.app.data.vehicle.HelperClient
import com.bydmate.app.data.vehicle.WriteAllowlist
import com.bydmate.app.split.QuickSplitShortcut
import com.bydmate.app.split.SplitOverlayController
import com.bydmate.app.split.SplitPair
import com.bydmate.app.split.SplitSessionManager
import com.bydmate.app.split.SplitStartResult
import com.bydmate.app.ui.overlay.OverlayLifecycleOwner
import com.bydmate.app.ui.overlay.OverlayNotificationManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import com.bydmate.app.data.nativestack.VehicleKind
import com.bydmate.app.data.nativestack.VehicleKindMonitor
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import com.bydmate.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Hilt entry point used by [WidgetController] (a singleton object, not Hilt-managed)
 * to reach the split-screen singletons without constructor injection.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface SplitWidgetEntryPoint {
    fun splitSessionManager(): SplitSessionManager
    fun splitOverlayController(): SplitOverlayController
    fun helperBootstrap(): HelperBootstrap
    fun vehicleKindMonitor(): VehicleKindMonitor
    fun hybridUsageRepository(): HybridUsageRepository
    fun usageLiveBridge(): UsageLiveBridge
    fun actionDispatcher(): ActionDispatcher
    fun helperClient(): HelperClient
}

/**
 * DM-i hybrid (#184) inputs of the widget: the car type, this drive's petrol and the learned real
 * range, which leads the widget on a hybrid.
 */
private data class WidgetHybrid(
    val kind: VehicleKind = VehicleKind.UNKNOWN,
    val petrol: HybridPetrolPresentation? = null,
    val realRange: RealRange? = null,
)

@Suppress("TooGenericExceptionCaught") // A failed widget subscription must leave the overlay usable.
private suspend fun collectHybridPetrol(
    appCtx: Context,
    onUsage: (VehicleKind, HybridPetrolPresentation?) -> Unit,
) {
    try {
        val entryPoint = EntryPointAccessors.fromApplication(appCtx, SplitWidgetEntryPoint::class.java)
        entryPoint.vehicleKindMonitor().kind.collectLatest { kind ->
            onUsage(kind, null)
            if (widgetShowsFuel(kind)) {
                entryPoint.hybridUsageRepository().observe()
                    .catch { error ->
                        onUsage(kind, null)
                        Log.w("WidgetController", "petrol measurements unavailable", error)
                    }
                    .collect { snapshot ->
                        onUsage(kind, snapshot.currentDrive.livePetrolPresentation())
                    }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onUsage(VehicleKind.UNKNOWN, null)
        Log.w("WidgetController", "hybrid usage subscription failed", e)
    }
}

@Suppress("TooGenericExceptionCaught") // A failed range subscription must leave the overlay usable.
private suspend fun collectRealRange(appCtx: Context, onRange: (RealRange?) -> Unit) {
    try {
        EntryPointAccessors.fromApplication(appCtx, SplitWidgetEntryPoint::class.java)
            .usageLiveBridge().realRange.collect(onRange)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onRange(null)
        Log.w("WidgetController", "real range subscription failed", e)
    }
}

private val petrolDetailRequested = MutableStateFlow(false)
internal val widgetPetrolDetailRequested = petrolDetailRequested.asStateFlow()

internal fun onWidgetPetrolDetailOpened() {
    petrolDetailRequested.value = false
}

@Suppress("TooGenericExceptionCaught") // The overlay stays usable if the app cannot be opened.
private fun openBydMate(context: Context, showPetrol: Boolean) {
    try {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        if (showPetrol) petrolDetailRequested.value = true
    } catch (e: Exception) {
        Log.w("WidgetController", "openBydMate failed: ${e.message}")
    }
}

private fun localizedContext(appCtx: Context): Context {
    val lang = LocalePreferences(appCtx).getLanguage() ?: return appCtx
    val config = Configuration(appCtx.resources.configuration).apply {
        setLocale(Locale.forLanguageTag(lang))
    }
    return appCtx.createConfigurationContext(config)
}

/**
 * Singleton controller that owns the floating-widget + trash-zone overlay
 * lifecycle. Called from TrackingService when the preference + permission
 * allow, and from ActivityLifecycleCallbacks to show/hide across fore/back.
 */
object WidgetController {

    private const val TAG = "WidgetController"

    // Widget dimensions in dp — matches FloatingWidgetView layout
    private const val WIDGET_WIDTH_DP = WidgetStyle.WIDTH_DP
    private const val WIDGET_HEIGHT_DP = WidgetStyle.HEIGHT_DP
    private const val DRAG_THRESHOLD_DP = 8
    private const val TRASH_RADIUS_DP = 48
    private const val LONG_PRESS_MS = 1500L
    private const val SUPPRESSED_PREFIX = "suppressed:"
    /** How often the steering wheel heat state is read while the widget is attached. One daemon
     *  binder read; the seat level needs none, it comes with every data sample. */
    private const val HEAT_POLL_MS = 2_000L
    private const val ICON_PX = 64

    @Volatile private var appForegrounded: Boolean = false
    @Volatile private var previewMode: Boolean = false

    /** Overlays of our own that currently cover the widget (the blind-spot camera PiP today).
     *  Non-empty = the widget is hidden for the duration, without touching its preference. */
    internal val suppressReasons = MutableStateFlow<Set<String>>(emptySet())

    private var wm: WindowManager? = null
    private var widgetView: ComposeView? = null
    private var widgetLifecycle: OverlayLifecycleOwner? = null
    private var widgetParams: WindowManager.LayoutParams? = null

    // Current widget bounds in px after scale; touch-listener reads these
    // to clamp drag positions correctly when the user resized the widget.
    @Volatile private var currentWidgetWpx: Int = 0
    @Volatile private var currentWidgetHpx: Int = 0

    private var trashView: ComposeView? = null
    private var trashLifecycle: OverlayLifecycleOwner? = null

    private var dataScope: CoroutineScope? = null
    private var dataJob: Job? = null
    private lateinit var prefsAlphaFlow: kotlinx.coroutines.flow.Flow<Float>
    private lateinit var prefsScaleFlow: kotlinx.coroutines.flow.Flow<Float>
    private lateinit var prefsHideOnYoutubeFlow: kotlinx.coroutines.flow.Flow<Boolean>
    private lateinit var prefsHideInAppsFlow: kotlinx.coroutines.flow.Flow<Set<String>>
    private lateinit var prefsHomeOnlyFlow: kotlinx.coroutines.flow.Flow<Boolean>
    // Launcher packages for the "only on the home screen" rule; null until resolved non-empty.
    @Volatile private var resolvedHomePackages: Set<String>? = null

    // Compose state for the widget data
    private var socState = mutableStateOf<Int?>(null)
    private var rangeState = mutableStateOf<Double?>(null)
    private var tripDistanceKmState = mutableStateOf<Double?>(null)
    private var tripKwhState = mutableStateOf<Double?>(null)
    private var voltsState = mutableStateOf<Double?>(null)
    private var hybridState = mutableStateOf(WidgetHybrid())
    private var alphaState = mutableStateOf(1.0f)
    private var scaleState = mutableStateOf(1.0f)
    private var trashActive = mutableStateOf(false)
    private var buttonsState = mutableStateOf(WidgetButtonsState())
    /** The button under a resting finger, lit at once; the tap itself acts on finger up. */
    private var pressedState = mutableStateOf<WidgetTarget?>(null)

    /**
     * Split starts and heat taps run here, not in [dataScope]: a detach must not cut a command in
     * half or leave a button stuck on "Opening…".
     */
    private val actionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @Volatile private var heatToggle: WidgetHeatToggle? = null

    @Synchronized
    fun attach(context: Context, reason: String = "unspecified") {
        if (appForegrounded && !previewMode) return  // race-guard, but preview wins
        if (widgetView != null) return               // already attached

        val appCtx = context.applicationContext
        val prefs = WidgetPreferences(appCtx)
        // long-press hid widget until user opens MainActivity (preview wins)
        if (prefs.isHiddenUntilAppLaunch() && !previewMode) return

        // AppCompatDelegate.setApplicationLocales does not always refresh the
        // applicationContext's Configuration, so the overlay's ComposeView ends
        // up resolving stringResource against a stale locale. Wrap appCtx with
        // an explicit locale context so the widget always matches the user's
        // chosen language.
        val viewCtx = localizedContext(appCtx)

        val windowManager = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = windowManager

        prefsAlphaFlow = prefs.alphaFlow()
        prefsScaleFlow = prefs.scaleFlow()
        prefsHideOnYoutubeFlow = prefs.hideOnYoutubeFlow()
        prefsHideInAppsFlow = prefs.hideInAppsFlow()
        prefsHomeOnlyFlow = prefs.homeOnlyFlow()
        val metrics = viewCtx.resources.displayMetrics

        val initialScale = prefs.getScale()
        scaleState.value = initialScale
        val widgetWpx = (dp(viewCtx, WIDGET_WIDTH_DP) * initialScale).toInt()
        val widgetHpx = (dp(viewCtx, WIDGET_HEIGHT_DP) * initialScale).toInt()
        currentWidgetWpx = widgetWpx
        currentWidgetHpx = widgetHpx
        val (startX, startY) = resolveStartPosition(prefs, metrics, widgetWpx, widgetHpx)

        val params = WindowManager.LayoutParams(
            widgetWpx,
            widgetHpx,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
        }
        widgetParams = params

        val lifecycleOwner = OverlayLifecycleOwner().also { it.onCreate() }
        widgetLifecycle = lifecycleOwner

        buttonsState.value = loadButtons(appCtx, buttonsState.value.heat)
        pressedState.value = null

        val panelCompose = ComposeView(viewCtx).apply {
            // Dispose on view detach to avoid attach-vs-onDestroy race (see ListeningOverlay).
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                val hybrid = hybridState.value
                FloatingWidgetView(
                    soc = socState.value,
                    rangeKm = rangeState.value,
                    tripDistanceKm = tripDistanceKmState.value,
                    tripKwh = tripKwhState.value,
                    voltage12v = voltsState.value,
                    alpha = alphaState.value,
                    scaleFactor = scaleState.value,
                    kind = hybrid.kind,
                    petrol = hybrid.petrol,
                    realRange = hybrid.realRange,
                    buttons = buttonsState.value,
                    pressed = pressedState.value,
                    onTap = { target -> onTarget(viewCtx, target) },
                )
            }
            setOnTouchListener(WidgetTouchListener(viewCtx, prefs, metrics))
        }
        widgetView = panelCompose

        try {
            windowManager.addView(panelCompose, params)
        } catch (e: Exception) {
            Log.e(TAG, "addView failed: ${e.message}")
            detach("addview_failed")
            return
        }

        Log.i(TAG, "widget: attached ($reason)")
        Trace.event(TraceArea.WIDGET, "attach", "reason" to reason)
        startDataSubscription(appCtx)
        startHeatPolling(appCtx)
    }

    @Synchronized
    fun setAppForegrounded(foreground: Boolean) {
        appForegrounded = foreground
        if (foreground && !previewMode) detach("app_foreground")
    }

    /**
     * Hides the widget while [reason] is on screen and restores it on release. Nothing is
     * persisted and no preference is touched, so the widget comes back only if the user's own
     * enabled/visibility rules still ask for it.
     */
    fun setSuppressed(reason: String, on: Boolean) {
        val before = suppressReasons.value
        val after = if (on) before + reason else before - reason
        if (after == before) return
        suppressReasons.value = after
        if (on) Log.i(TAG, "widget: suppressed ($reason)")
        else Log.i(TAG, "widget: restored ($reason closed)")
    }

    /**
     * Settings UI calls this while user drags the alpha or size slider so the
     * widget pops over Settings, letting the user see the change live. Set to
     * false on screen leave (DisposableEffect.onDispose) to restore normal
     * foreground-detach behavior.
     */
    @Synchronized
    fun setPreviewMode(context: Context, active: Boolean) {
        previewMode = active
        val appCtx = context.applicationContext
        val prefs = WidgetPreferences(appCtx)
        if (active) {
            // Skip preview-attach silently if overlay permission was revoked —
            // attach() would throw on addView. User toggles widget back on
            // through the main switch which handles the permission flow.
            if (prefs.isEnabled() &&
                widgetView == null &&
                android.provider.Settings.canDrawOverlays(appCtx)
            ) attach(appCtx, "preview")
        } else if (appForegrounded) {
            detach("preview_end")
        }
    }

    @Synchronized
    fun detach(reason: String = "unspecified") {
        val wasAttached = widgetView != null
        dataJob?.cancel()
        dataJob = null
        dataScope?.cancel()
        dataScope = null
        hybridState.value = hybridState.value.copy(petrol = null)
        pressedState.value = null

        hideTrashZone()

        widgetView?.let { v ->
            v.setOnTouchListener(null)
            try {
                wm?.removeView(v)
            } catch (e: Exception) {
                Log.w(TAG, "removeView widget: ${e.message}")
            }
        }
        widgetLifecycle?.onDestroy()
        widgetView = null
        widgetLifecycle = null
        widgetParams = null
        wm = null
        if (wasAttached) {
            Log.i(TAG, "widget: detached ($reason)")
            Trace.event(TraceArea.WIDGET, "detach", "reason" to reason)
        }
    }

    private fun startDataSubscription(appCtx: Context) {
        val scope = CoroutineScope(Dispatchers.Main)
        dataScope = scope
        // Camera, car settings and (opt-in) YouTube/hide-list hide the widget with their own
        // named reason; our own overlays (blind-spot camera PiP) are ORed on top under a
        // "suppressed:<reasons>" label. combine(...) is typed only up to 5 flows, so the
        // suppression is folded in around the five inputs above.
        val hideFlow = combine(
            combine(
                TrackingService.cameraActive,
                TrackingService.youtubeForeground,
                prefsHideOnYoutubeFlow,
                TrackingService.foregroundPackage,
                combine(prefsHideInAppsFlow, prefsHomeOnlyFlow, ::Pair),
            ) { cam, yt, hideYt, fgPkg, (hideApps, homeOnly) ->
                val home = if (homeOnly) homePackagesForWidget(appCtx) else emptySet()
                hideReason(cam, yt, hideYt, fgPkg, hideApps, homeOnly, home)
            },
            suppressReasons,
        ) { reason, reasons ->
            reason ?: reasons.takeIf { it.isNotEmpty() }?.let { SUPPRESSED_PREFIX + it.joinToString(",") }
        }
        // Stock combine(...) is typed only up to 5 flows — bundle this drive's energy +
        // alpha + scale + hideOverlay into one UiBundle so we stay under the limit.
        val uiFlow = combine(
            TrackingService.tripKwhConsumed,
            prefsAlphaFlow,
            prefsScaleFlow,
            hideFlow,
        ) { kwh, a, s, hide -> UiBundle(kwh, a, s, hide) }
        var lastHideReason: String? = null
        dataJob = scope.launch {
            combine(
                TrackingService.lastData,
                TrackingService.lastRangeKm,
                TrackingService.sessionStartedAt,
                TrackingService.tripDistanceKm,
                uiFlow,
            ) { data, range, sessionStart, tripDist, bundled ->
                WidgetSnapshot(
                    data = data,
                    range = range,
                    // The drive line shows only during a drive.
                    tripDistanceKm = tripDist.takeIf { sessionStart != null },
                    tripKwh = bundled.tripKwh,
                    alpha = bundled.alpha,
                    scale = bundled.scale,
                    hideOverlay = bundled.hideOverlay,
                )
            }.collect { snap ->
                socState.value = snap.data?.soc
                rangeState.value = snap.range
                voltsState.value = snap.data?.voltage12v
                tripDistanceKmState.value = snap.tripDistanceKm
                tripKwhState.value = snap.tripKwh
                alphaState.value = snap.alpha
                updateHeatHighlight()

                if (scaleState.value != snap.scale) {
                    scaleState.value = snap.scale
                    applyScaleChange(snap.scale)
                }

                // Hide the widget while the BYD camera or car-settings surface is up, or, when
                // opted in, over YouTube/a listed app, or one of our own overlays covers it.
                val reason = snap.hideOverlay
                if (reason != lastHideReason) {
                    if (reason != null) Log.i(TAG, "widget: hidden ($reason)")
                    else Log.i(TAG, "widget: shown (was $lastHideReason)")
                    traceVisibility(reason, lastHideReason)
                    lastHideReason = reason
                }
                widgetView?.visibility = if (reason != null) View.GONE else View.VISIBLE
                if (reason != null) {
                    hideTrashZone()
                    // A hidden view gets no finger-up: do not bring a stale press back with it.
                    pressedState.value = null
                }
            }
        }

        scope.launch {
            collectHybridPetrol(appCtx) { kind, petrol ->
                if (petrol != null && petrol != hybridState.value.petrol) TrackingService.dataLag.petrolUpdated()
                hybridState.value = hybridState.value.copy(kind = kind, petrol = petrol)
            }
        }

        scope.launch { collectRealRange(appCtx) { hybridState.value = hybridState.value.copy(realRange = it) } }
    }

    @Synchronized
    private fun applyScaleChange(scale: Float) {
        val view = widgetView ?: return
        val params = widgetParams ?: return
        val windowManager = wm ?: return
        val ctx = view.context ?: return
        val metrics = ctx.resources.displayMetrics
        val widgetWpx = (dp(ctx, WIDGET_WIDTH_DP) * scale).toInt()
        val widgetHpx = (dp(ctx, WIDGET_HEIGHT_DP) * scale).toInt()
        currentWidgetWpx = widgetWpx
        currentWidgetHpx = widgetHpx
        // Force-fit the explicit pixel size so WindowManager respects the new
        // bounds (WRAP_CONTENT alone doesn't re-measure on density override).
        params.width = widgetWpx
        params.height = widgetHpx
        // Re-clamp current position so an enlarged widget doesn't end up off-screen.
        val (clampedX, clampedY) = DragGestureLogic.clampToScreen(
            x = params.x,
            y = params.y,
            widgetWidth = widgetWpx,
            widgetHeight = widgetHpx,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
        )
        params.x = clampedX
        params.y = clampedY
        try {
            windowManager.updateViewLayout(view, params)
        } catch (e: Exception) {
            Log.w(TAG, "updateViewLayout scale: ${e.message}")
        }
    }

    private data class WidgetSnapshot(
        val data: com.bydmate.app.data.remote.DiParsData?,
        val range: Double?,
        val tripDistanceKm: Double?,
        val tripKwh: Double?,
        val alpha: Float,
        val scale: Float,
        val hideOverlay: String?,
    )

    private data class UiBundle(
        val tripKwh: Double?,
        val alpha: Float,
        val scale: Float,
        val hideOverlay: String?,
    )

    // --- Buttons ---

    /** A tap (or an accessibility click) on [target]. Runs on the main thread. */
    private fun onTarget(context: Context, target: WidgetTarget) {
        Trace.event(TraceArea.WIDGET, "tap", "target" to target.name)
        when (target) {
            WidgetTarget.OPEN_APP -> openBydMate(context, widgetShowsFuel(hybridState.value.kind))
            WidgetTarget.SPLIT_POCKET_CASTS -> startPair(context, target, QuickSplitShortcut.PAIR)
            WidgetTarget.SPLIT_SPOTIFY -> startPair(context, target, QuickSplitShortcut.SPOTIFY_PAIR)
            WidgetTarget.HEAT -> tapHeat(context)
        }
    }

    private fun WidgetButtonsState.splitState(target: WidgetTarget): SplitButtonState =
        if (target == WidgetTarget.SPLIT_SPOTIFY) spotify else pocketCasts

    private fun WidgetButtonsState.withSplit(target: WidgetTarget, state: SplitButtonState): WidgetButtonsState =
        if (target == WidgetTarget.SPLIT_SPOTIFY) copy(spotify = state) else copy(pocketCasts = state)

    /**
     * Starts [pair] through [SplitSessionManager.start], so the split chosen in Settings applies.
     * Every tap starts the pair; it never closes a split. A missing app or a start already under
     * way makes the tap do nothing.
     */
    private fun startPair(context: Context, target: WidgetTarget, pair: SplitPair) {
        val buttons = buttonsState.value
        if (buttons.splitState(target) != SplitButtonState.READY) return
        if (buttons.pocketCasts == SplitButtonState.OPENING || buttons.spotify == SplitButtonState.OPENING) return
        val appCtx = context.applicationContext
        buttonsState.value = buttons.withSplit(target, SplitButtonState.OPENING)
        actionScope.launch {
            try {
                val ep = EntryPointAccessors.fromApplication(appCtx, SplitWidgetEntryPoint::class.java)
                val manager = ep.splitSessionManager()
                val result = manager.start(pair)
                val bootstrap = ep.helperBootstrap()
                val message = QuickSplitShortcut.errorMessage(
                    result = result,
                    freeformUnsupported = manager.freeformUnsupported(),
                    // Only a daemon that is dead RIGHT NOW makes the recorded reason relevant.
                    adbBlocked = result == SplitStartResult.LAUNCH_FAILED && !bootstrap.isHealthy() &&
                        bootstrap.lastSpawnFailure()?.reason == HelperBootstrap.SpawnFailReason.ADB_UNREACHABLE,
                )
                if (message != null) OverlayNotificationManager.show(appCtx, context.getString(message), "")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "split start failed: ${e.message}")
            } finally {
                buttonsState.value = buttonsState.value.withSplit(target, SplitButtonState.READY)
            }
        }
    }

    /**
     * Seat + wheel heating: on to seat level 1 and wheel on, or both off. The button switches to
     * "Turning on…/off…" in this same frame, before the 1–3 s the car takes to confirm, and
     * refuses further taps until then.
     */
    private fun tapHeat(context: Context) {
        val toggle = heatToggle(context.applicationContext) ?: return
        if (!toggle.begin(TrackingService.lastData.value?.seatHeatDriver)) return
        updateHeatHighlight()
        val appCtx = context.applicationContext
        actionScope.launch {
            try {
                if (!toggle.send()) {
                    OverlayNotificationManager.show(appCtx, context.getString(R.string.widget_heat_failed), "")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "heat tap failed: ${e.message}")
            } finally {
                updateHeatHighlight()
            }
        }
    }

    /** The heat button's state, built once: commands go through [ActionDispatcher], the wheel is read through the daemon. */
    @Synchronized
    private fun heatToggle(appCtx: Context): WidgetHeatToggle? {
        heatToggle?.let { return it }
        return try {
            val ep = EntryPointAccessors.fromApplication(appCtx, SplitWidgetEntryPoint::class.java)
            val dispatcher = ep.actionDispatcher()
            val helper = ep.helperClient()
            val label = appCtx.getString(R.string.widget_button_heat)
            WidgetHeatToggle(
                readWheel = {
                    helper.read(WriteAllowlist.STEERING_HEAT_STATE_DEV, WriteAllowlist.STEERING_HEAT_STATE_FID)?.toInt()
                },
                dispatch = { command ->
                    dispatcher.dispatch(ActionDef(command, label), TrackingService.lastData.value).success
                },
                now = android.os.SystemClock::elapsedRealtime,
            ).also { heatToggle = it }
        } catch (e: Exception) {
            Log.w(TAG, "heat button unavailable: ${e.message}")
            null
        }
    }

    /** Reads the wheel heat state every [HEAT_POLL_MS] while the widget is attached. */
    private fun startHeatPolling(appCtx: Context) {
        val toggle = heatToggle(appCtx) ?: return
        dataScope?.launch {
            while (true) {
                try {
                    toggle.refresh()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "wheel heat read failed: ${e.message}")
                }
                updateHeatHighlight()
                delay(HEAT_POLL_MS)
            }
        }
    }

    private fun updateHeatHighlight() {
        val toggle = heatToggle ?: return
        val heat = toggle.state(TrackingService.lastData.value?.seatHeatDriver)
        if (buttonsState.value.heat != heat) buttonsState.value = buttonsState.value.copy(heat = heat)
    }

    /** Which pair apps are installed and their launcher icons. A missing Waze disables both pairs. */
    private fun loadButtons(context: Context, heat: HeatButtonState): WidgetButtonsState {
        val pm = context.packageManager
        fun icon(pkg: String): androidx.compose.ui.graphics.ImageBitmap? = try {
            pm.getApplicationIcon(pkg).toBitmap(ICON_PX, ICON_PX).asImageBitmap()
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            // Not installed: the button draws its plain glyph instead.
            Log.i(TAG, "no launcher icon for $pkg: ${e.message}")
            null
        }
        fun installed(pkg: String) = pm.getLaunchIntentForPackage(pkg) != null
        val waze = installed(QuickSplitShortcut.WAZE_PKG)
        fun state(pkg: String) = if (waze && installed(pkg)) SplitButtonState.READY else SplitButtonState.NOT_INSTALLED
        return WidgetButtonsState(
            pocketCasts = state(QuickSplitShortcut.POCKET_CASTS_PKG),
            spotify = state(QuickSplitShortcut.SPOTIFY_PKG),
            heat = heat,
            wazeIcon = icon(QuickSplitShortcut.WAZE_PKG),
            pocketCastsIcon = icon(QuickSplitShortcut.POCKET_CASTS_PKG),
            spotifyIcon = icon(QuickSplitShortcut.SPOTIFY_PKG),
        )
    }
    // --- Trash zone ---

    internal fun showTrashZone(context: Context) {
        if (trashView != null) return
        val windowManager = wm ?: return

        val lifecycleOwner = OverlayLifecycleOwner().also { it.onCreate() }
        trashLifecycle = lifecycleOwner

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }

        val compose = ComposeView(context).apply {
            // Dispose on view detach to avoid attach-vs-onDestroy race (see ListeningOverlay).
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                TrashZoneView(active = trashActive.value)
            }
        }
        trashView = compose

        try {
            windowManager.addView(compose, params)
        } catch (e: Exception) {
            Log.w(TAG, "addView trash: ${e.message}")
        }
    }

    internal fun hideTrashZone() {
        trashActive.value = false
        trashView?.let { v ->
            try { wm?.removeView(v) } catch (_: Exception) {}
        }
        trashLifecycle?.onDestroy()
        trashView = null
        trashLifecycle = null
    }

    internal fun setTrashActive(active: Boolean) {
        trashActive.value = active
    }

    // --- Helpers ---

    private fun resolveStartPosition(
        prefs: WidgetPreferences,
        metrics: DisplayMetrics,
        widgetWpx: Int,
        widgetHpx: Int,
    ): Pair<Int, Int> {
        val savedX = prefs.getX()
        val savedY = prefs.getY()
        return if (savedX == 0 && savedY == 0) {
            // Default: centered on screen so user notices it immediately.
            val x = (metrics.widthPixels - widgetWpx) / 2
            val y = (metrics.heightPixels - widgetHpx) / 2
            DragGestureLogic.clampToScreen(
                x = x,
                y = y,
                widgetWidth = widgetWpx,
                widgetHeight = widgetHpx,
                screenWidth = metrics.widthPixels,
                screenHeight = metrics.heightPixels,
            )
        } else {
            DragGestureLogic.clampToScreen(
                x = savedX,
                y = savedY,
                widgetWidth = widgetWpx,
                widgetHeight = widgetHpx,
                screenWidth = metrics.widthPixels,
                screenHeight = metrics.heightPixels,
            )
        }
    }

    /**
     * Called from SettingsViewModel after the user switches app language.
     * Detaches the widget overlay (if attached) and re-localizes the split pill.
     *
     * [appCtx] must be supplied by the caller — NOT derived from [widgetView]. The
     * widget is detached while the Settings Activity is foregrounded (BYDMateApp
     * .onActivityResumed → setAppForegrounded(true) → detach()), so widgetView is
     * always null at the moment the user changes the language. A widgetView-based
     * lookup would be a silent no-op; using the caller's context fixes this regardless
     * of whether the floating widget is enabled (C-5).
     *
     * [splitOverlayRelocaleAction] is overridable in unit tests to avoid requiring a
     * Hilt-initialized application context in the test environment.
     */
    internal var splitOverlayRelocaleAction: (Context) -> Unit = { ctx ->
        EntryPointAccessors.fromApplication(ctx, SplitWidgetEntryPoint::class.java)
            .splitOverlayController().relocale()
    }

    @Synchronized
    fun relocale(appCtx: Context) {
        if (widgetView != null) detach("relocale")
        // C-5: always invoke via caller-supplied appCtx, not widgetView?.context.
        splitOverlayRelocaleAction(appCtx)
    }

    private fun dp(context: Context, dp: Int): Int =
        (dp * context.resources.displayMetrics.density).toInt()

    private fun dpFromMetrics(metrics: DisplayMetrics, dp: Int): Int =
        (dp * metrics.density).toInt()

    // Official BYD car-settings app: some of its screens sit under the widget, so it
    // always hides it while foreground, no preference involved (like the camera).
    // Package not yet confirmed on every car; extend if another variant surfaces.
    private val CAR_SETTINGS_PACKAGES = setOf("com.byd.carsettings")

    /**
     * Packages that answer the HOME intent (the car's launcher differs per model, so it is never
     * hardcoded), plus our own package: the widget never shows over BYDMate except in the settings
     * preview, and the home-only rule must not take that preview away. Empty when nothing
     * resolved, which keeps the widget visible; an empty result is retried on the next call.
     */
    internal fun homePackagesForWidget(context: Context): Set<String> {
        resolvedHomePackages?.let { return it }
        val found = queryHomePackages(context)
        if (found.isEmpty()) {
            Log.w(TAG, "home packages: none resolved, home-only rule keeps the widget visible")
            return emptySet()
        }
        Log.i(TAG, "home packages: $found")
        Trace.event(TraceArea.WIDGET, "home-packages", "pkgs" to found.joinToString(","))
        return (found + context.packageName).also { resolvedHomePackages = it }
    }

    /** Raw HOME-intent query, no caching or tracing; also read by the diagnostics dump. */
    fun queryHomePackages(context: Context): Set<String> = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val all = context.packageManager.queryIntentActivities(intent, 0)
        // AOSP Settings registers FallbackHome (priority -1000) as a HOME activity; it is not a
        // launcher, so skip negative-priority entries unless nothing else is left.
        (all.filter { it.priority >= 0 }.ifEmpty { all })
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()
    } catch (e: Exception) {
        Log.w(TAG, "home packages: query failed: ${e.message}")
        emptySet()
    }

    /**
     * Pure visibility decision, unit-tested: camera and car settings always hide, YouTube
     * only by opt-in, plus any package the user put on the "hide in these apps" list.
     * With [homeOnly] on, any foreground app outside [homePackages] hides it too; an unknown
     * foreground or an empty (unresolved) launcher set keeps it visible.
     * Returns the reason that fired, or null when the widget should stay visible.
     */
    @Suppress("LongParameterList") // one flat input per visibility rule, so tests pin each one
    fun hideReason(
        cameraActive: Boolean,
        youtubeForeground: Boolean,
        hideOnYoutube: Boolean,
        foregroundPkg: String?,
        hideInApps: Set<String>,
        homeOnly: Boolean = false,
        homePackages: Set<String> = emptySet(),
    ): String? = when {
        cameraActive -> "camera"
        foregroundPkg != null && foregroundPkg in CAR_SETTINGS_PACKAGES -> "car_settings"
        youtubeForeground && hideOnYoutube -> "youtube"
        foregroundPkg != null && foregroundPkg in hideInApps -> "app:$foregroundPkg"
        homeOnly && foregroundPkg != null && homePackages.isNotEmpty() &&
            foregroundPkg !in homePackages -> "not_home:$foregroundPkg"
        else -> null
    }

    /** Trace event of a hide ([reason]) or show (was [previous]). Every reason but our own
     *  overlays ("suppressed:...") follows from what took the screen, so the last screen change
     *  is its cause. */
    internal fun traceVisibility(reason: String?, previous: String?): Long {
        val fromScreen = (reason ?: previous)?.startsWith(SUPPRESSED_PREFIX) == false
        val cause = CameraStateMonitor.lastForegroundTraceId.takeIf { fromScreen }
        return if (reason != null) Trace.event(TraceArea.WIDGET, "hide", "reason" to reason, by = cause)
        else Trace.event(TraceArea.WIDGET, "show", "was" to previous, by = cause)
    }

    /** Boolean wrapper over [hideReason] for callers that only need the yes/no answer. */
    fun shouldHideOverlay(
        cameraActive: Boolean,
        youtubeForeground: Boolean,
        hideOnYoutube: Boolean,
        foregroundPkg: String?,
        hideInApps: Set<String>,
    ): Boolean = hideReason(cameraActive, youtubeForeground, hideOnYoutube, foregroundPkg, hideInApps) != null

    // --- Touch handling ---

    private class WidgetTouchListener(
        private val context: Context,
        private val prefs: WidgetPreferences,
        private val metrics: DisplayMetrics,
    ) : android.view.View.OnTouchListener {

        // Read from controller state on each gesture so resize-mid-session
        // (e.g. user moved the size slider in Settings) doesn't leave us
        // clamping with stale dimensions.
        private val widgetWpx: Int get() = currentWidgetWpx
        private val widgetHpx: Int get() = currentWidgetHpx

        private var downX = 0f
        private var downY = 0f
        private var initialParamX = 0
        private var initialParamY = 0
        private var dragging = false
        private val longPressHandler = android.os.Handler(android.os.Looper.getMainLooper())
        private var longPressRunnable: Runnable? = null

        override fun onTouch(v: android.view.View, event: MotionEvent): Boolean {
            val params = widgetParams ?: return false
            val windowManager = wm ?: return false
            val thresholdPx = dpFromMetrics(metrics, DRAG_THRESHOLD_DP)

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    initialParamX = params.x
                    initialParamY = params.y
                    dragging = false
                    pressedState.value = WidgetGestureLogic.pressedTarget(
                        WidgetGestureLogic.hitTest(event.x, event.y, v.width, v.height),
                        buttonsState.value,
                    )
                    // Schedule long-press: if finger stays still for LONG_PRESS_MS,
                    // hide widget until user opens BYDMate. Canceled in ACTION_MOVE
                    // as soon as finger travels past drag threshold, and in ACTION_UP.
                    val runnable = Runnable {
                        if (dragging) return@Runnable
                        pressedState.value = null
                        prefs.setHiddenUntilAppLaunch(true)
                        detach("long_press_hide")
                        try {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.widget_toast_hidden),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        } catch (_: Exception) {}
                    }
                    longPressRunnable = runnable
                    longPressHandler.postDelayed(runnable, LONG_PRESS_MS)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    val totalDistPx = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toInt()
                    if (!dragging && totalDistPx > thresholdPx) {
                        dragging = true
                        pressedState.value = null
                        longPressRunnable?.let { longPressHandler.removeCallbacks(it) }
                        longPressRunnable = null
                        showTrashZone(context)
                    }
                    if (dragging) {
                        val (clampedX, clampedY) = DragGestureLogic.clampToScreen(
                            x = initialParamX + dx,
                            y = initialParamY + dy,
                            widgetWidth = widgetWpx,
                            widgetHeight = widgetHpx,
                            screenWidth = metrics.widthPixels,
                            screenHeight = metrics.heightPixels,
                        )
                        params.x = clampedX
                        params.y = clampedY
                        try {
                            windowManager.updateViewLayout(v, params)
                        } catch (_: Exception) {}

                        // Trash zone hit-test (center-to-center)
                        val widgetCx = clampedX + widgetWpx / 2
                        val widgetCy = clampedY + widgetHpx / 2
                        val trashCx = metrics.widthPixels / 2
                        val trashRadiusPx = dpFromMetrics(metrics, TRASH_RADIUS_DP)
                        val trashBottomMarginPx = dpFromMetrics(metrics, 24 + 36)  // 24dp from bottom + half of 72dp halo
                        val trashCy = metrics.heightPixels - trashBottomMarginPx
                        val inside = DragGestureLogic.isInsideTrash(
                            widgetCx = widgetCx, widgetCy = widgetCy,
                            trashCx = trashCx, trashCy = trashCy,
                            radiusPx = trashRadiusPx,
                        )
                        setTrashActive(inside)
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pressedState.value = null
                    longPressRunnable?.let { longPressHandler.removeCallbacks(it) }
                    longPressRunnable = null
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    val wasTap = DragGestureLogic.isTap(0, 0, dx, dy, thresholdPx)

                    if (wasTap) {
                        // A cancelled gesture is never a tap; an ended one acts at once (no
                        // double-tap wait): the button under the finger, or BYDMate.
                        if (event.action == MotionEvent.ACTION_UP) {
                            onTarget(context, WidgetGestureLogic.hitTest(event.x, event.y, v.width, v.height))
                        }
                    } else {
                        // End drag
                        if (trashActive.value) {
                            prefs.setEnabled(false)
                            detach("disabled")
                            return true
                        } else {
                            prefs.savePosition(params.x, params.y)
                        }
                        hideTrashZone()
                    }
                    dragging = false
                    return true
                }
            }
            return false
        }
    }
}
