package com.ridhoae303.touchfx

/*
 * Based on BA Touch FX by ridhoae303.
 * Copyright (c) 2026 ridhoae303.
 * Modified for eXMusic; see BA-TOUCH-FX-LICENSE.
 */

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.opengl.GLES20
import android.opengl.GLException
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.FrameLayout
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.WeakHashMap
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10

@Suppress("TooManyFunctions")
object TouchEvent {
    private val ANDROID_API = readAndroidApiLevel()
    private val INSTALLED = WeakHashMap<Activity, WeakReference<View>>()
    @Volatile private var touchEffectsEnabled = true
    private val ACTIVITY_GUARDS = WeakHashMap<Activity, ActivityGuard>()
    private const val LIFECYCLE_UNKNOWN = 0
    private const val LIFECYCLE_PAUSED = 1
    private const val LIFECYCLE_RESUMED = 2

    @JvmStatic
    fun installTouchEffectsAfterSetContentView(activity: Activity?) {
        if (activity == null || activity.isFinishing) {
            return
        }
        val guard = getActivityGuard(activity, true) ?: return
        if (!tryBeginInstall(guard)) {
            return
        }
        val dispatched = dispatchOnUi(activity, Runnable {
            var success = false
            try {
                if (isGuardAlive(guard)) {
                    success = installTouchEffectsInternal(activity, guard)
                }
            } catch (ignored: Throwable) {
            } finally {
                finishInstall(guard, success)
                if (success) {
                    try {
                        applyLifecycleToInstalledLayer(activity, guard)
                    } catch (ignored: Throwable) {
                    }
                }
            }
        })
        if (!dispatched) {
            finishInstall(guard, false)
        }
    }

    @JvmStatic
    fun setTouchEffectsEnabled(enabled: Boolean) {
        touchEffectsEnabled = enabled
        val installedViews = synchronized(INSTALLED) {
            INSTALLED.mapNotNull { (activity, reference) ->
                reference.get()?.let { activity to it }
            }
        }
        installedViews.forEach { (activity, view) ->
            dispatchOnUi(activity, Runnable {
                view.visibility = if (enabled) View.VISIBLE else View.GONE
                (view as? FxLayer)?.let { layer ->
                    if (enabled) layer.resumeLayer() else layer.pauseLayer()
                }
                (view.parent as? TouchDispatchLayout)?.effectsEnabled = enabled
            })
        }
    }

    @JvmStatic
    fun removeTouchEffectsInOnDestroy(activity: Activity?) {
        if (activity == null) {
            return
        }
        val guard = getActivityGuard(activity, true) ?: return
        if (!tryBeginDestroy(guard)) {
            return
        }
        val dispatched = dispatchOnUi(activity, Runnable {
            try {
                removeTouchEffectsInternal(activity)
            } finally {
                finishDestroy(guard)
            }
        })
        if (!dispatched) {
            finishDestroy(guard)
        }
    }

    @JvmStatic
    fun pauseTouchEffectsInOnPause(activity: Activity?) {
        requestLifecycle(activity, LIFECYCLE_PAUSED)
    }

    @JvmStatic
    fun resumeTouchEffectsInOnResume(activity: Activity?) {
        requestLifecycle(activity, LIFECYCLE_RESUMED)
    }

    private fun requestLifecycle(activity: Activity?, targetState: Int) {
        if (activity == null) {
            return
        }
        val guard = getActivityGuard(activity, true) ?: return
        if (!transitionLifecycle(guard, targetState)) {
            return
        }
        scheduleLifecycleApply(activity, guard)
    }

    private fun dispatchOnUi(activity: Activity?, action: Runnable?): Boolean {
        if (activity == null || action == null) {
            return false
        }
        return try {
            if (Looper.myLooper() === Looper.getMainLooper()) {
                action.run()
            } else {
                activity.runOnUiThread(action)
            }
            true
        } catch (ignored: Throwable) {
            false
        }
    }

    private fun getActivityGuard(activity: Activity, create: Boolean): ActivityGuard? {
        synchronized(ACTIVITY_GUARDS) {
            var guard = ACTIVITY_GUARDS[activity]
            if (guard == null && create) {
                guard = ActivityGuard()
                ACTIVITY_GUARDS[activity] = guard
            }
            return guard
        }
    }

    private fun tryBeginInstall(guard: ActivityGuard): Boolean {
        synchronized(guard) {
            if (guard.destroyed || guard.installPending || guard.installed) {
                return false
            }
            guard.installPending = true
            return true
        }
    }

    private fun finishInstall(guard: ActivityGuard, success: Boolean) {
        synchronized(guard) {
            guard.installPending = false
            if (success && !guard.destroyed) {
                guard.installed = true
                guard.appliedLifecycle = LIFECYCLE_UNKNOWN
            }
        }
    }

    private fun tryBeginDestroy(guard: ActivityGuard): Boolean {
        synchronized(guard) {
            if (guard.destroyed) {
                return false
            }
            guard.destroyed = true
            return true
        }
    }

    private fun finishDestroy(guard: ActivityGuard) {
        synchronized(guard) {
            guard.installPending = false
            guard.installed = false
            guard.lifecycleDispatchPending = false
            guard.desiredLifecycle = LIFECYCLE_UNKNOWN
            guard.appliedLifecycle = LIFECYCLE_UNKNOWN
        }
    }

    private fun transitionLifecycle(guard: ActivityGuard, targetState: Int): Boolean {
        synchronized(guard) {
            if (guard.destroyed || guard.desiredLifecycle == targetState) {
                return false
            }
            guard.desiredLifecycle = targetState
            return true
        }
    }

    private fun isGuardAlive(guard: ActivityGuard): Boolean {
        synchronized(guard) {
            return !guard.destroyed
        }
    }

    private fun tryBeginLifecycleDispatch(guard: ActivityGuard): Boolean {
        synchronized(guard) {
            if (guard.destroyed || guard.lifecycleDispatchPending ||
                guard.desiredLifecycle == LIFECYCLE_UNKNOWN ||
                guard.desiredLifecycle == guard.appliedLifecycle
            ) {
                return false
            }
            guard.lifecycleDispatchPending = true
            return true
        }
    }

    private fun finishLifecycleDispatch(guard: ActivityGuard) {
        synchronized(guard) {
            guard.lifecycleDispatchPending = false
        }
    }

    private fun markLifecycleApplied(guard: ActivityGuard, targetState: Int) {
        synchronized(guard) {
            if (!guard.destroyed && guard.desiredLifecycle == targetState) {
                guard.appliedLifecycle = targetState
            }
        }
    }

    private fun scheduleLifecycleApply(activity: Activity?, guard: ActivityGuard) {
        if (activity == null || !tryBeginLifecycleDispatch(guard)) {
            return
        }
        val dispatched = dispatchOnUi(activity, Runnable {
            try {
                val targetState: Int
                synchronized(guard) {
                    if (guard.destroyed) {
                        return@Runnable
                    }
                    targetState = guard.desiredLifecycle
                    if (targetState == LIFECYCLE_UNKNOWN ||
                        targetState == guard.appliedLifecycle
                    ) {
                        return@Runnable
                    }
                }
                val view = getInstalled(activity)
                if (view !is FxLayer) {
                    return@Runnable
                }
                try {
                    applyLifecycleToLayer(view, targetState)
                    markLifecycleApplied(guard, targetState)
                } catch (ignored: Throwable) {
                }
            } finally {
                finishLifecycleDispatch(guard)
            }
            scheduleLifecycleApply(activity, guard)
        })
        if (!dispatched) {
            finishLifecycleDispatch(guard)
        }
    }

    private fun applyLifecycleToInstalledLayer(activity: Activity, guard: ActivityGuard) {
        val view = getInstalled(activity)
        if (view !is FxLayer) {
            return
        }
        val targetState: Int
        synchronized(guard) {
            if (guard.destroyed) {
                return
            }
            targetState = guard.desiredLifecycle
            guard.appliedLifecycle = LIFECYCLE_UNKNOWN
        }
        if (targetState == LIFECYCLE_UNKNOWN) {
            view.wake()
        } else {
            applyLifecycleToLayer(view, targetState)
            markLifecycleApplied(guard, targetState)
            scheduleLifecycleApply(activity, guard)
        }
    }

    private fun applyLifecycleToLayer(layer: FxLayer?, targetState: Int) {
        if (layer == null) {
            return
        }
        if (targetState == LIFECYCLE_PAUSED) {
            layer.pauseLayer()
        } else if (targetState == LIFECYCLE_RESUMED) {
            layer.resumeLayer()
        }
    }

    private class ActivityGuard {
        var installPending = false
        var installed = false
        var destroyed = false
        var lifecycleDispatchPending = false
        var desiredLifecycle = LIFECYCLE_UNKNOWN
        var appliedLifecycle = LIFECYCLE_UNKNOWN
    }

    private fun findActivity(context: Context?): Activity? {
        var current = context
        var depth = 0
        while (current != null && depth < 16) {
            depth++
            (current as? Activity)?.let { return it }
            val wrapper = current as? ContextWrapper ?: return null
            val next = wrapper.baseContext
            if (next === current) return null
            current = next
        }
        return null
    }

    private fun getInstalled(activity: Activity?): View? {
        if (activity == null) {
            return null
        }
        synchronized(INSTALLED) {
            val reference = INSTALLED[activity]
            return reference?.get()
        }
    }

    private fun putInstalled(activity: Activity?, view: View) {
        if (activity == null) {
            return
        }
        synchronized(INSTALLED) {
            INSTALLED[activity] = WeakReference(view)
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun installTouchEffectsInternal(activity: Activity?, guard: ActivityGuard): Boolean {
        if (activity == null || activity.isFinishing || !isGuardAlive(guard)) {
            return false
        }
        val installed = getInstalled(activity)
        if (installed != null && installed.parent != null) {
            return true
        }
        if (installed is FxLayer) {
            installed.dispose()
        }

        val content: View? = activity.findViewById(android.R.id.content)
        if (content !is ViewGroup) {
            return false
        }
        val rawParent = content.parent
        if (rawParent !is ViewGroup) {
            return false
        }

        val parent = rawParent
        val index = parent.indexOfChild(content)
        if (index < 0) {
            return false
        }
        val oldParams = content.layoutParams
        val state = EffectState(activity.resources.displayMetrics.density)

        val layer: View
        val fxLayer: FxLayer
        val preferredGlVersion = detectPreferredGlVersion()
        if (preferredGlVersion >= 2) {
            var candidate: View? = null
            try {
                candidate = createGlView(activity, state, preferredGlVersion)
            } catch (ignored: Throwable) {
            }
            if (candidate is FxLayer) {
                layer = candidate
                fxLayer = candidate
            } else {
                val canvas = CanvasFxView(activity, state)
                layer = canvas
                fxLayer = canvas
            }
        } else {
            val canvas = CanvasFxView(activity, state)
            layer = canvas
            fxLayer = canvas
        }

        val host = TouchDispatchLayout(activity, state, fxLayer).apply {
            effectsEnabled = touchEffectsEnabled
        }
        layer.visibility = if (touchEffectsEnabled) View.VISIBLE else View.GONE
        if (!isGuardAlive(guard)) {
            fxLayer.dispose()
            return false
        }
        try {
            parent.removeView(content)
            parent.addView(host, index, oldParams)
            host.addView(
                content,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            host.addView(
                layer,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        } catch (ignored: IllegalStateException) {
            if (content.parent === host) {
                host.removeView(content)
            }
            if (layer.parent === host) {
                host.removeView(layer)
            }
            if (host.parent === parent) {
                parent.removeView(host)
            }
            if (content.parent == null) {
                try {
                    parent.addView(content, Math.min(index, parent.childCount), oldParams)
                } catch (ignored: Throwable) {
                }
            }
            fxLayer.dispose()
            return false
        }

        layer.isFocusable = false
        layer.isFocusableInTouchMode = false
        layer.isClickable = false
        disableOverlayAccessibility(layer)
        putInstalled(activity, layer)
        return true
    }

    @Suppress("CyclomaticComplexMethod")
    private fun removeTouchEffectsInternal(activity: Activity) {
        val layer = getInstalled(activity)
        if (layer == null) {
            synchronized(INSTALLED) {
                INSTALLED.remove(activity)
            }
            return
        }
        try {
            val rawHost = layer.parent
            if (rawHost !is TouchDispatchLayout) {
                return
            }
            val host = rawHost
            var content: View? = null
            for (i in 0 until host.childCount) {
                val child = host.getChildAt(i)
                if (child !== layer) {
                    content = child
                    break
                }
            }
            val rawParent = host.parent
            if (rawParent is ViewGroup) {
                val parent = rawParent
                val index = parent.indexOfChild(host)
                val params = host.layoutParams
                if (content != null && content.parent === host) {
                    host.removeView(content)
                }
                if (layer.parent === host) {
                    host.removeView(layer)
                }
                if (host.parent === parent) {
                    parent.removeView(host)
                }
                if (content != null && content.parent == null && index >= 0) {
                    try {
                        parent.addView(content, Math.min(index, parent.childCount), params)
                    } catch (ignored: Throwable) {
                    }
                }
            } else if (layer.parent === host) {
                host.removeView(layer)
            }
        } catch (ignored: IllegalStateException) {
        } finally {
            if (layer is FxLayer) {
                layer.dispose()
            }
            synchronized(INSTALLED) {
                INSTALLED.remove(activity)
            }
        }
    }

    private fun detectPreferredGlVersion(): Int {
        if (ANDROID_API < 8) {
            return 0
        }
        return if (ANDROID_API >= 18) 3 else 2
    }

    private fun readAndroidApiLevel(): Int {
        return try {
            val field: Field = Build.VERSION::class.java.getField("SDK_INT")
            field.getInt(null)
        } catch (ignored: Throwable) {
            1
        }
    }

    private fun createGlView(context: Context, state: EffectState, preferredVersion: Int): View? {
        return try {
            val type = Class.forName("com.ridhoae303.touchfx.TouchEvent\$GLFxView")
            val constructor = type.getDeclaredConstructor(
                Context::class.java,
                EffectState::class.java,
                Int::class.java
            )
            constructor.isAccessible = true
            val created = constructor.newInstance(context, state, preferredVersion)
            created as? View
        } catch (ignored: Throwable) {
            null
        }
    }

    private fun disableOverlayAccessibility(view: View?) {
        if (view == null || ANDROID_API < 16) {
            return
        }
        try {
            val method: Method = View::class.java.getMethod(
                "setImportantForAccessibility",
                Int::class.java
            )
            method.invoke(view, 2)
        } catch (ignored: Throwable) {
        }
    }

    private interface FxLayer {
        fun wake()
        fun pauseLayer()
        fun resumeLayer()
        fun dispose()
    }

    private class TouchDispatchLayout(
        context: Context,
        private val state: EffectState,
        private var layer: FxLayer?
    ) : FrameLayout(context) {
        @Volatile var effectsEnabled: Boolean = true

        init {
            clipChildren = false
            clipToPadding = false
        }

        override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
            if (effectsEnabled && event != null && state.accept(event)) {
                val current = layer
                current?.wake()
            }
            return super.dispatchTouchEvent(event)
        }

        override fun onTouchEvent(event: MotionEvent?): Boolean {
            return event != null
        }

        fun replaceLayer(oldView: View, newView: View?, newLayer: FxLayer?): Boolean {
            val index = indexOfChild(oldView)
            if (index < 0 || newView == null || newLayer == null) {
                return false
            }
            val params = oldView.layoutParams
            return try {
                removeView(oldView)
                this.layer = newLayer
                addView(newView, Math.min(index, childCount), params)
                true
            } catch (ignored: IllegalStateException) {
                if (newView.parent === this) {
                    removeView(newView)
                }
                this.layer = oldView as? FxLayer
                if (oldView.parent == null) {
                    try {
                        addView(oldView, Math.min(index, childCount), params)
                    } catch (ignored: Throwable) {
                    }
                }
                false
            }
        }
    }

    private class TrailTrack {
        val x = FloatArray(EffectState.MAX_TRAIL_POINTS)
        val y = FloatArray(EffectState.MAX_TRAIL_POINTS)
        val distanceAt = FloatArray(EffectState.MAX_TRAIL_POINTS)
        val miterX = FloatArray(EffectState.MAX_TRAIL_POINTS)
        val miterY = FloatArray(EffectState.MAX_TRAIL_POINTS)
        val time = LongArray(EffectState.MAX_TRAIL_POINTS)
        var start = 0
        var count = 0
        var pointerId = -1
        var pointerDown = false
        var sampleX = 0.0f
        var sampleY = 0.0f
        var previousX = 0.0f
        var previousY = 0.0f
        var pathDistance = 0.0f
        var bubbleDistance = 0.0f
        var smokeDistance = 0.0f
        var glowDistance = 0.0f
        var strokeWidth = 0.0f
        var sampleTime = 0L
        var releaseTime = 0L
        var lastColorChange = 0L
        var transitionStart = 0L
        var lastSpectralSpawn = 0L
        var colorIndex = 0
        var previousColorIndex = 0
        var currentColor = 0
        var fromColor = 0
        var targetColor = 0
        var colorTransitioning = false

        fun reset() {
            start = 0
            count = 0
            pointerId = -1
            pointerDown = false
            sampleX = 0.0f
            sampleY = 0.0f
            previousX = 0.0f
            previousY = 0.0f
            pathDistance = 0.0f
            bubbleDistance = 0.0f
            smokeDistance = 0.0f
            glowDistance = 0.0f
            strokeWidth = 0.0f
            sampleTime = 0L
            releaseTime = 0L
            lastColorChange = 0L
            transitionStart = 0L
            lastSpectralSpawn = 0L
            colorIndex = 0
            previousColorIndex = 0
            currentColor = Color.WHITE
            fromColor = Color.WHITE
            targetColor = Color.WHITE
            colorTransitioning = false
        }
    }

    private class FxParticle {
        var active = false
        var type = 0
        var color = 0
        var secondaryColor = 0
        var alpha = 0
        var x = 0.0f
        var y = 0.0f
        var vx = 0.0f
        var vy = 0.0f
        var size = 0.0f
        var wobbleAmplitude = 0.0f
        var wobbleFrequency = 0.0f
        var phase = 0.0f
        var startTime = 0L
        var lifeTime = 0L

        fun clear() {
            active = false
            type = 0
            startTime = 0L
            lifeTime = 0L
        }

        companion object {
            const val BUBBLE = 1
            const val SMOKE = 2
            const val GLOW = 3
            const val SPECTRAL = 4
        }
    }

    @Suppress("LargeClass", "TooManyFunctions")
    private class EffectState(density: Float) {
        val density: Float = if (isFinite(density) && density > 0.0f) {
            Math.max(0.75f, density)
        } else {
            1.0f
        }
        val trailWidth: Float = this.density * 5.0f
        val tracks = Array(MAX_TRAIL_TRACKS) { TrailTrack() }
        val normalX = FloatArray(MAX_TRAIL_POINTS)
        val normalY = FloatArray(MAX_TRAIL_POINTS)

        val ringX = FloatArray(MAX_RINGS)
        val ringY = FloatArray(MAX_RINGS)
        val ringColor = IntArray(MAX_RINGS)
        val ringVariant = IntArray(MAX_RINGS)
        val ringPhase = FloatArray(MAX_RINGS)
        val ringStart = LongArray(MAX_RINGS)
        var ringWrite = 0
        private var lastTapVariant = -1

        val particles = Array(MAX_PARTICLES) { FxParticle() }
        var particleWrite = 0
        var seed = 0x51f15e
        private var lastInputEventTime = 0L

        @Suppress("CyclomaticComplexMethod")
        @Synchronized
        fun accept(event: MotionEvent?): Boolean {
            if (event == null) {
                return false
            }
            val action = event.action and 0xff
            val actionIndex = (event.action and 0xff00) shr 8
            var eventTime = MultiTouchCompat.getEventTime(event)
            if (eventTime <= 0L) {
                eventTime = SystemClock.uptimeMillis()
            }
            if (eventTime < lastInputEventTime) {
                eventTime = lastInputEventTime
            }
            lastInputEventTime = eventTime

            if (action == ACTION_DOWN_VALUE || action == ACTION_POINTER_DOWN_VALUE) {
                val count = if (ANDROID_API >= 5) MultiTouchCompat.getPointerCount(event) else 1
                if (actionIndex < 0 || actionIndex >= count) {
                    return active(eventTime)
                }
                val pointerId = if (ANDROID_API >= 5) {
                    MultiTouchCompat.getPointerId(event, actionIndex)
                } else {
                    0
                }
                val x = if (ANDROID_API >= 5) {
                    MultiTouchCompat.getX(event, actionIndex)
                } else {
                    event.x
                }
                val y = if (ANDROID_API >= 5) {
                    MultiTouchCompat.getY(event, actionIndex)
                } else {
                    event.y
                }
                begin(pointerId, x, y, eventTime)
            } else if (action == ACTION_MOVE_VALUE) {
                if (ANDROID_API >= 5) {
                    val pointerCount = MultiTouchCompat.getPointerCount(event)
                    val historySize = MultiTouchCompat.getHistorySize(event)
                    for (h in 0 until historySize) {
                        val historyTime = MultiTouchCompat.getHistoricalEventTime(event, h)
                        for (i in 0 until pointerCount) {
                            val pointerId = MultiTouchCompat.getPointerId(event, i)
                            val slot = findTrackForPointer(pointerId)
                            if (slot >= 0) {
                                move(
                                    tracks[slot],
                                    MultiTouchCompat.getHistoricalX(event, i, h),
                                    MultiTouchCompat.getHistoricalY(event, i, h),
                                    historyTime
                                )
                            }
                        }
                    }
                    for (i in 0 until pointerCount) {
                        val pointerId = MultiTouchCompat.getPointerId(event, i)
                        val slot = findTrackForPointer(pointerId)
                        if (slot >= 0) {
                            move(
                                tracks[slot],
                                MultiTouchCompat.getX(event, i),
                                MultiTouchCompat.getY(event, i),
                                eventTime
                            )
                        }
                    }
                } else {
                    val slot = findTrackForPointer(0)
                    if (slot >= 0) {
                        move(tracks[slot], event.x, event.y, eventTime)
                    }
                }
            } else if (action == ACTION_UP_VALUE || action == ACTION_POINTER_UP_VALUE) {
                val count = if (ANDROID_API >= 5) MultiTouchCompat.getPointerCount(event) else 1
                if (actionIndex < 0 || actionIndex >= count) {
                    return active(eventTime)
                }
                val pointerId = if (ANDROID_API >= 5) {
                    MultiTouchCompat.getPointerId(event, actionIndex)
                } else {
                    0
                }
                val x = if (ANDROID_API >= 5) {
                    MultiTouchCompat.getX(event, actionIndex)
                } else {
                    event.x
                }
                val y = if (ANDROID_API >= 5) {
                    MultiTouchCompat.getY(event, actionIndex)
                } else {
                    event.y
                }
                finishPointer(pointerId, x, y, eventTime)
            } else if (action == ACTION_CANCEL_VALUE) {
                cancelPointers(eventTime)
            }
            return active(eventTime)
        }

        @Synchronized
        fun cancelActivePointers(now: Long) {
            cancelPointers(now)
        }

        private fun findTrackForPointer(pointerId: Int): Int {
            for (i in tracks.indices) {
                if (tracks[i].pointerDown && tracks[i].pointerId == pointerId) {
                    return i
                }
            }
            return -1
        }

        private fun begin(pointerId: Int, x: Float, y: Float, now: Long) {
            if (!isFinite(x) || !isFinite(y)) {
                return
            }
            val previous = findTrackForPointer(pointerId)
            if (previous >= 0) {
                val old = tracks[previous]
                old.pointerDown = false
                old.pointerId = -1
                old.releaseTime = now
            }
            val slot = allocateTrack()
            if (slot < 0) {
                return
            }
            val track = tracks[slot]
            track.reset()
            track.pointerId = pointerId
            track.pointerDown = true
            track.sampleX = x
            track.sampleY = y
            track.previousX = x
            track.previousY = y
            track.sampleTime = now
            track.strokeWidth = trailWidth
            track.colorIndex = randomInt(RAINBOW_COLORS.size)
            track.previousColorIndex = track.colorIndex
            track.currentColor = RAINBOW_COLORS[track.colorIndex]
            track.fromColor = track.currentColor
            track.targetColor = track.currentColor
            track.lastColorChange = now
            track.lastSpectralSpawn = now
            addTrailPoint(track, x, y, now)

            val ring = ringWrite++ % MAX_RINGS
            ringX[ring] = x
            ringY[ring] = y
            ringColor[ring] = track.currentColor
            ringVariant[ring] = chooseTapVariant()
            ringPhase[ring] = random01() * (Math.PI * 2.0).toFloat()
            ringStart[ring] = now
            spawnTouchImpact(x, y, track.currentColor, ringVariant[ring], now)
        }

        private fun allocateTrack(): Int {
            for (i in tracks.indices) {
                if (!tracks[i].pointerDown && tracks[i].count == 0) {
                    return i
                }
            }
            var oldestIndex = -1
            var oldestTime = Long.MAX_VALUE
            for (i in tracks.indices) {
                val track = tracks[i]
                if (!track.pointerDown && track.releaseTime > 0L && track.releaseTime < oldestTime) {
                    oldestTime = track.releaseTime
                    oldestIndex = i
                }
            }
            return oldestIndex
        }

        private fun finishPointer(pointerId: Int, x: Float, y: Float, now: Long) {
            val slot = findTrackForPointer(pointerId)
            if (slot < 0) {
                return
            }
            val track = tracks[slot]
            val releaseTime = Math.max(now, track.sampleTime)
            move(track, x, y, releaseTime, true)
            track.pointerDown = false
            track.pointerId = -1
            track.releaseTime = releaseTime
            spawnParticle(
                FxParticle.GLOW,
                track.sampleX,
                track.sampleY,
                0.0f,
                -density * 1.2f,
                density * 5.0f,
                track.currentColor,
                92,
                300L,
                0.0f,
                0.0f,
                0.0f,
                now
            )
        }

        private fun cancelPointers(now: Long) {
            for (i in tracks.indices) {
                val track = tracks[i]
                if (track.pointerDown) {
                    track.pointerDown = false
                    track.pointerId = -1
                    track.releaseTime = now
                }
            }
        }

        @Suppress("CyclomaticComplexMethod")
        private fun move(
            track: TrailTrack?,
            x: Float,
            y: Float,
            eventTime: Long,
            forceEndpoint: Boolean = false
        ) {
            if (track == null || !track.pointerDown || !isFinite(x) || !isFinite(y)) {
                return
            }
            var endTime = eventTime
            if (endTime < track.sampleTime) {
                endTime = track.sampleTime
            }

            val segmentStartX = track.sampleX
            val segmentStartY = track.sampleY
            val segmentStartTime = track.sampleTime
            var dx = x - segmentStartX
            var dy = y - segmentStartY
            var distance = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
            if (!isFinite(distance)) {
                return
            }

            if (distance < density * MIN_INPUT_DISTANCE_DP && !forceEndpoint) {
                return
            }
            if (distance < 0.001f) {
                return
            }

            val elapsedMs = Math.max(1L, endTime - segmentStartTime)
            val speedPxPerSecond = distance * 1000.0f / elapsedMs
            val speedFactor = clamp(speedPxPerSecond / (density * 1500.0f), 0.0f, 1.0f)
            val targetWidth = density * (4.6f + 1.7f * speedFactor)
            track.strokeWidth += (targetWidth - track.strokeWidth) * 0.28f

            val maxTail = density * MAX_TRAIL_LENGTH_DP
            var startX = segmentStartX
            var startY = segmentStartY
            var startTime = segmentStartTime
            if (distance > maxTail) {
                val skipped = distance - maxTail
                val ratio = skipped / distance
                startX = segmentStartX + dx * ratio
                startY = segmentStartY + dy * ratio
                startTime = segmentStartTime + ((endTime - segmentStartTime) * ratio).toLong()
                track.start = 0
                track.count = 0
                track.sampleX = startX
                track.sampleY = startY
                track.sampleTime = startTime
                track.previousX = startX
                track.previousY = startY
                track.bubbleDistance = 0.0f
                track.smokeDistance = 0.0f
                track.glowDistance = 0.0f
                addTrailPoint(track, startX, startY, startTime)
                dx = x - startX
                dy = y - startY
                distance = maxTail
            }

            val endX = x
            val endY = y
            val step = density * TRAIL_SAMPLE_STEP_DP

            if (distance < step * 0.75f) {
                addTrailPoint(track, endX, endY, endTime)
            } else {
                var steps = Math.max(1, Math.ceil((distance / Math.max(1.0f, step)).toDouble()).toInt())
                steps = Math.min(64, steps)

                var tangentX = startX - track.previousX
                var tangentY = startY - track.previousY
                var tangentLength = Math.sqrt((tangentX * tangentX + tangentY * tangentY).toDouble()).toFloat()
                if (tangentX * dx + tangentY * dy <= 0.0f) {
                    tangentX = 0.0f
                    tangentY = 0.0f
                    tangentLength = 0.0f
                }
                val maxControl = Math.min(step * 0.16f, distance * 0.08f)
                if (tangentLength > 0.001f) {
                    val scale = Math.min(maxControl / tangentLength, 0.22f)
                    tangentX *= scale
                    tangentY *= scale
                } else {
                    tangentX = 0.0f
                    tangentY = 0.0f
                }

                val controlX = startX + dx * 0.5f + tangentX
                val controlY = startY + dy * 0.5f + tangentY
                val duration = Math.max(0L, endTime - startTime)
                for (i in 1..steps) {
                    val tMid = (i - 0.5f) / steps.toFloat()
                    val tEnd = i / steps.toFloat()
                    val oneMid = 1.0f - tMid
                    val oneEnd = 1.0f - tEnd

                    val midX = oneMid * oneMid * startX +
                        2.0f * oneMid * tMid * controlX + tMid * tMid * endX
                    val midY = oneMid * oneMid * startY +
                        2.0f * oneMid * tMid * controlY + tMid * tMid * endY
                    val midTime = startTime + (duration * tMid).toLong()
                    addTrailPoint(track, midX, midY, midTime)

                    val nextX: Float
                    val nextY: Float
                    if (i == steps) {
                        nextX = endX
                        nextY = endY
                    } else {
                        nextX = oneEnd * oneEnd * startX +
                            2.0f * oneEnd * tEnd * controlX + tEnd * tEnd * endX
                        nextY = oneEnd * oneEnd * startY +
                            2.0f * oneEnd * tEnd * controlY + tEnd * tEnd * endY
                    }
                    val nextTime = startTime + (duration * tEnd).toLong()
                    addTrailPoint(track, nextX, nextY, nextTime)
                }
            }

            track.previousX = startX
            track.previousY = startY
            if (track.sampleX != endX || track.sampleY != endY) {
                addTrailPoint(track, endX, endY, endTime)
            }
            pruneTrail(track, endTime)
        }

        private fun addTrailPoint(track: TrailTrack?, x: Float, y: Float, time: Long) {
            if (track == null || !isFinite(x) || !isFinite(y)) {
                return
            }
            if (track.count > 0) {
                val dx = x - track.sampleX
                val dy = y - track.sampleY
                val segmentLength = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                track.pathDistance += segmentLength
                track.bubbleDistance += segmentLength
                track.smokeDistance += segmentLength
                track.glowDistance += segmentLength

                if (track.bubbleDistance >= density * BUBBLE_SPACING_DP) {
                    track.bubbleDistance %= density * BUBBLE_SPACING_DP
                    spawnTouchBubble(x, y, track.currentColor, time)
                }
                if (track.smokeDistance >= density * SMOKE_SPACING_DP) {
                    track.smokeDistance %= density * SMOKE_SPACING_DP
                    spawnMovingSmoke(x, y, track.currentColor, time)
                }
                if (track.glowDistance >= density * GLOW_SPACING_DP) {
                    track.glowDistance %= density * GLOW_SPACING_DP
                    spawnParticle(
                        FxParticle.GLOW,
                        x,
                        y,
                        0.0f,
                        -density * 2.0f,
                        density * 3.0f,
                        track.currentColor,
                        75,
                        430L,
                        0.0f,
                        0.0f,
                        0.0f,
                        time
                    )
                }
            }

            if (track.count == MAX_TRAIL_POINTS) {
                track.start = (track.start + 1) % MAX_TRAIL_POINTS
                track.count--
            }
            val index = (track.start + track.count) % MAX_TRAIL_POINTS
            track.x[index] = x
            track.y[index] = y
            track.time[index] = time
            track.distanceAt[index] = track.pathDistance
            track.sampleX = x
            track.sampleY = y
            track.sampleTime = time
            track.count++
        }

        private fun pruneTrail(track: TrailTrack, now: Long) {
            val maxTail = density * MAX_TRAIL_LENGTH_DP
            while (track.count > 2) {
                val first = track.start
                val newest = (track.start + track.count - 1) % MAX_TRAIL_POINTS
                if (track.distanceAt[newest] - track.distanceAt[first] <= maxTail) {
                    break
                }
                track.start = (track.start + 1) % MAX_TRAIL_POINTS
                track.count--
            }
            if (!track.pointerDown && track.releaseTime > 0L &&
                now - track.releaseTime >= RELEASE_FADE_MS
            ) {
                track.count = 0
                track.start = 0
                track.releaseTime = 0L
            }
        }

        private fun pruneAllTrails(now: Long) {
            for (i in tracks.indices) {
                pruneTrail(tracks[i], now)
            }
        }

        fun updateTrackColor(track: TrailTrack, now: Long) {
            if (!track.pointerDown) {
                return
            }
            if (now - track.lastColorChange > COLOR_CHECK_INTERVAL_MS.toLong()) {
                if (!track.colorTransitioning) {
                    track.previousColorIndex = track.colorIndex
                    track.colorIndex = (track.colorIndex + 1) % RAINBOW_COLORS.size
                    track.fromColor = track.currentColor
                    track.targetColor = RAINBOW_COLORS[track.colorIndex]
                    track.transitionStart = now
                    track.colorTransitioning = true
                }
                track.lastColorChange = now
            }
            if (track.colorTransitioning) {
                val progress = clamp((now - track.transitionStart) / COLOR_TRANSITION_MS, 0.0f, 1.0f)
                track.currentColor = lerpRgb(track.fromColor, track.targetColor, progress)
                if (progress >= 1.0f) {
                    track.currentColor = track.targetColor
                    track.colorTransitioning = false
                } else if (progress > 0.20f && progress < 0.80f &&
                    now - track.lastSpectralSpawn >= 160L
                ) {
                    track.lastSpectralSpawn = now
                    val spectralColor = if (randomBoolean()) {
                        RAINBOW_COLORS[track.previousColorIndex]
                    } else {
                        RAINBOW_COLORS[track.colorIndex]
                    }
                    spawnSpectralParticle(track.sampleX, track.sampleY, spectralColor, now)
                }
            }
        }

        @Synchronized
        fun active(now: Long): Boolean {
            pruneAllTrails(now)
            for (i in tracks.indices) {
                val track = tracks[i]
                if (track.pointerDown || track.count > 1) {
                    return true
                }
            }
            for (i in 0 until MAX_RINGS) {
                if (ringStart[i] > 0L && now - ringStart[i] < RING_LIFE_MS) {
                    return true
                }
            }
            for (i in particles.indices) {
                val particle = particles[i]
                if (particle.active && now - particle.startTime < particle.lifeTime) {
                    return true
                }
            }
            return false
        }

        @Synchronized
        fun recommendedFrameDelay(now: Long): Long {
            var pointerHeld = false
            for (i in tracks.indices) {
                if (tracks[i].pointerDown) {
                    pointerHeld = true
                    break
                }
            }
            return if (pointerHeld && now - lastInputEventTime < 140L) {
                16L
            } else {
                33L
            }
        }

        @Synchronized
        fun buildVertices(writer: VertexWriter, now: Long): Int {
            pruneAllTrails(now)
            writer.reset()
            for (i in tracks.indices) {
                updateTrackColor(tracks[i], now)
            }
            appendTrails(writer, now)
            appendRings(writer, now)
            appendParticles(writer, now)
            return writer.vertices
        }

        private fun appendTrails(writer: VertexWriter, now: Long) {
            for (trackIndex in tracks.indices) {
                val track = tracks[trackIndex]
                if (track.count < 2) {
                    continue
                }
                val halfWidth = Math.max(density * 1.5f, track.strokeWidth * 0.5f)
                val first = track.start
                val last = (track.start + track.count - 1) % MAX_TRAIL_POINTS
                for (i in 0 until track.count - 1) {
                    val a = (track.start + i) % MAX_TRAIL_POINTS
                    val b = (track.start + i + 1) % MAX_TRAIL_POINTS
                    val dx = track.x[b] - track.x[a]
                    val dy = track.y[b] - track.y[a]
                    val length = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                    if (length > 0.001f) {
                        normalX[i] = -dy / length
                        normalY[i] = dx / length
                    } else {
                        normalX[i] = 0.0f
                        normalY[i] = 0.0f
                    }
                }
                val releaseAlpha = if (track.pointerDown) {
                    1.0f
                } else {
                    clamp(1.0f - (now - track.releaseTime) / RELEASE_FADE_MS.toFloat(), 0.0f, 1.0f)
                }
                appendTrailPass(
                    writer, track, halfWidth + density * 4.2f,
                    track.currentColor, 0.24f * releaseAlpha
                )
                appendTrailPass(
                    writer, track, halfWidth,
                    track.currentColor, 0.98f * releaseAlpha
                )
                appendTrailPass(
                    writer, track, Math.max(density * 0.48f, halfWidth * 0.16f),
                    Color.WHITE, 0.36f * releaseAlpha
                )

                val firstAge = now - track.time[first]
                val lastAge = now - track.time[last]
                if (firstAge >= 0L) {
                    val tailWidth = tailWidthProfile(0.0f)
                    val tailAlpha = tailAlphaProfile(0.0f)
                    appendRoundCap(
                        writer, track.x[first], track.y[first],
                        (halfWidth + density * 4.2f) * tailWidth,
                        track.currentColor, 0.24f * tailAlpha * releaseAlpha
                    )
                    appendRoundCap(
                        writer, track.x[first], track.y[first],
                        halfWidth * tailWidth,
                        track.currentColor, 0.98f * tailAlpha * releaseAlpha
                    )
                }
                if (lastAge >= 0L) {
                    appendRoundCap(
                        writer, track.x[last], track.y[last], halfWidth,
                        track.currentColor, releaseAlpha
                    )
                    appendRoundCap(
                        writer, track.x[last], track.y[last], halfWidth * 0.25f,
                        Color.WHITE, 0.64f * releaseAlpha
                    )
                }
            }
        }

        private fun appendTrailPass(
            writer: VertexWriter,
            track: TrailTrack,
            halfWidth: Float,
            color: Int,
            baseAlpha: Float
        ) {
            val pointCount = track.count
            if (pointCount < 2) {
                return
            }
            for (i in 0 until pointCount) {
                val position = i / (pointCount - 1).toFloat()
                val taper = tailWidthProfile(position)
                val previousNx = if (i > 0) normalX[i - 1] else 0.0f
                val previousNy = if (i > 0) normalY[i - 1] else 0.0f
                val nextNx = if (i < pointCount - 1) normalX[i] else 0.0f
                val nextNy = if (i < pointCount - 1) normalY[i] else 0.0f
                computeMiter(
                    track, i, previousNx, previousNy,
                    nextNx, nextNy, halfWidth * taper
                )
            }
            for (segment in 0 until pointCount - 1) {
                val a = (track.start + segment) % MAX_TRAIL_POINTS
                val b = (track.start + segment + 1) % MAX_TRAIL_POINTS
                val dx = track.x[b] - track.x[a]
                val dy = track.y[b] - track.y[a]
                if (dx * dx + dy * dy < 0.000001f) {
                    continue
                }
                val positionA = segment / (pointCount - 1).toFloat()
                val positionB = (segment + 1) / (pointCount - 1).toFloat()
                val alphaA = baseAlpha * tailAlphaProfile(positionA)
                val alphaB = baseAlpha * tailAlphaProfile(positionB)
                val ax = track.x[a] + track.miterX[segment]
                val ay = track.y[a] + track.miterY[segment]
                val arx = track.x[a] - track.miterX[segment]
                val ary = track.y[a] - track.miterY[segment]
                val bx = track.x[b] + track.miterX[segment + 1]
                val by = track.y[b] + track.miterY[segment + 1]
                val brx = track.x[b] - track.miterX[segment + 1]
                val bry = track.y[b] - track.miterY[segment + 1]
                writer.triangle(
                    ax, ay, color, alphaA,
                    arx, ary, color, alphaA,
                    bx, by, color, alphaB
                )
                writer.triangle(
                    bx, by, color, alphaB,
                    arx, ary, color, alphaA,
                    brx, bry, color, alphaB
                )
            }
        }

        private fun computeMiter(
            track: TrailTrack,
            point: Int,
            previousNx: Float,
            previousNy: Float,
            nextNx: Float,
            nextNy: Float,
            halfWidth: Float
        ) {
            val previousLength = previousNx * previousNx + previousNy * previousNy
            val nextLength = nextNx * nextNx + nextNy * nextNy
            val hasPrevious = previousLength > 0.25f
            val hasNext = nextLength > 0.25f
            if (!hasPrevious && !hasNext) {
                track.miterX[point] = 0.0f
                track.miterY[point] = -halfWidth
                return
            }
            if (!hasPrevious) {
                track.miterX[point] = nextNx * halfWidth
                track.miterY[point] = nextNy * halfWidth
                return
            }
            if (!hasNext) {
                track.miterX[point] = previousNx * halfWidth
                track.miterY[point] = previousNy * halfWidth
                return
            }
            var mx = previousNx + nextNx
            var my = previousNy + nextNy
            val miterLength = Math.sqrt((mx * mx + my * my).toDouble()).toFloat()
            if (miterLength < 0.001f) {
                track.miterX[point] = nextNx * halfWidth
                track.miterY[point] = nextNy * halfWidth
                return
            }
            mx /= miterLength
            my /= miterLength
            val denominator = mx * nextNx + my * nextNy
            if (denominator < 0.28f) {
                track.miterX[point] = nextNx * halfWidth
                track.miterY[point] = nextNy * halfWidth
                return
            }
            val miterScale = Math.min(halfWidth * 2.4f, halfWidth / denominator)
            track.miterX[point] = mx * miterScale
            track.miterY[point] = my * miterScale
        }

        private fun appendRoundCap(
            writer: VertexWriter,
            x: Float,
            y: Float,
            radius: Float,
            color: Int,
            alpha: Float
        ) {
            val sides = 10
            val step = (Math.PI * 2.0 / sides).toFloat()
            val cosStep = Math.cos(step.toDouble()).toFloat()
            val sinStep = Math.sin(step.toDouble()).toFloat()
            var cos0 = 1.0f
            var sin0 = 0.0f
            for (i in 0 until sides) {
                val cos1 = cos0 * cosStep - sin0 * sinStep
                val sin1 = sin0 * cosStep + cos0 * sinStep
                writer.triangle(
                    x, y, color, alpha,
                    x + cos0 * radius, y + sin0 * radius, color, alpha,
                    x + cos1 * radius, y + sin1 * radius, color, alpha
                )
                cos0 = cos1
                sin0 = sin1
            }
        }

        @Suppress("CyclomaticComplexMethod", "LoopWithTooManyJumpStatements")
        private fun appendRings(writer: VertexWriter, now: Long) {
            for (i in 0 until MAX_RINGS) {
                val start = ringStart[i]
                if (start <= 0L) {
                    continue
                }
                val t = (now - start) / RING_LIFE_MS.toFloat()
                if (t < 0.0f || t >= 1.0f) {
                    continue
                }
                val variant = ringVariant[i]
                val color = ringColor[i]
                val innerColor = RAINBOW_COLORS[(findPaletteIndex(color) + 5) % RAINBOW_COLORS.size]
                val phase = ringPhase[i]
                val fade = (1.0f - t) * (1.0f - t * 0.18f)
                val eased = easeOutCubic(t)
                writer.setPositionScale(ringX[i], ringY[i], TAP_SIZE_SCALE)

                if (variant == TAP_TWIN_RIPPLE) {
                    val radius = density * (11.0f + 62.0f * eased)
                    val width = density * (2.7f - 1.0f * t)
                    appendArc(
                        writer, ringX[i], ringY[i], radius, width,
                        phase - t * 1.4f, (Math.PI * 2.0).toFloat() * (1.0f - 0.12f * t),
                        color, fade * 0.92f, 32
                    )
                    val echoT = clamp((t - 0.13f) / 0.87f, 0.0f, 1.0f)
                    if (t >= 0.13f) {
                        val echoFade = (1.0f - echoT) * (1.0f - echoT * 0.12f)
                        val echoRadius = density * (8.0f + 56.0f * easeOutCubic(echoT))
                        appendArc(
                            writer, ringX[i], ringY[i], echoRadius, width * 0.72f,
                            phase + 1.7f + echoT * 1.1f,
                            (Math.PI * 2.0).toFloat() * (1.0f - 0.16f * echoT),
                            innerColor, echoFade * 0.62f, 28
                        )
                    }
                    if (t < 0.20f) {
                        val p = t / 0.20f
                        appendDisk(
                            writer, ringX[i], ringY[i], density * (6.0f + 14.0f * p),
                            Color.WHITE, (1.0f - p) * (1.0f - p) * 0.72f
                        )
                    }
                } else if (variant == TAP_PRISM_SWEEP) {
                    val radius = density * (14.0f + 59.0f * eased)
                    val width = density * (3.0f - 1.35f * t)
                    val sweepA = Math.PI.toFloat() * 0.92f * (1.0f - 0.18f * t)
                    val sweepB = Math.PI.toFloat() * 0.66f * (1.0f - 0.12f * t)
                    appendArc(
                        writer, ringX[i], ringY[i], radius, width,
                        phase + t * 4.8f, sweepA, color, fade * 0.98f, 30
                    )
                    appendArc(
                        writer, ringX[i], ringY[i], radius * 0.76f, width * 0.78f,
                        phase + 2.35f - t * 3.7f, sweepB, innerColor, fade * 0.78f, 22
                    )
                    appendArc(
                        writer, ringX[i], ringY[i], radius * 1.08f, width * 0.42f,
                        phase + 4.20f + t * 2.2f, sweepB * 0.54f,
                        Color.WHITE, fade * 0.48f, 14
                    )
                    if (t < 0.18f) {
                        val p = t / 0.18f
                        appendDisk(
                            writer, ringX[i], ringY[i], density * (7.0f + 10.0f * p),
                            Color.WHITE, (1.0f - p) * (1.0f - p) * 0.76f
                        )
                    }
                } else if (variant == TAP_ORBIT_HALO) {
                    val radius = density * (17.0f + 43.0f * eased)
                    val width = density * (3.2f - 1.25f * t)
                    appendArc(
                        writer, ringX[i], ringY[i], radius, width,
                        phase - t * 2.4f, (Math.PI * 2.0).toFloat(),
                        color, fade * 0.76f, 34
                    )
                    appendArc(
                        writer, ringX[i], ringY[i], radius * 0.66f, width * 0.70f,
                        phase + t * 3.2f + 0.8f, (Math.PI * 1.48).toFloat(),
                        innerColor, fade * 0.72f, 24
                    )
                    val orbitAngle = phase + t * 5.1f
                    val orbitRadius = radius * 0.72f
                    val orbitX = ringX[i] + Math.cos(orbitAngle.toDouble()).toFloat() * orbitRadius
                    val orbitY = ringY[i] + Math.sin(orbitAngle.toDouble()).toFloat() * orbitRadius
                    appendDisk(
                        writer, orbitX, orbitY, density * (2.0f + 1.2f * (1.0f - t)),
                        Color.WHITE, fade * 0.72f
                    )
                    appendDisk(
                        writer, ringX[i], ringY[i], density * (5.0f + 4.0f * (1.0f - t)),
                        color, fade * 0.28f
                    )
                } else if (variant == TAP_TRIPLE_ECHO) {
                    for (echo in 0 until 3) {
                        val delay = echo * 0.105f
                        if (t < delay) {
                            continue
                        }
                        val echoT = clamp((t - delay) / (1.0f - delay), 0.0f, 1.0f)
                        val radius = density * (9.0f + 65.0f * easeOutCubic(echoT))
                        val echoFade = (1.0f - echoT) * (1.0f - echoT * 0.08f)
                        val echoColor = if (echo == 1) innerColor else color
                        appendArc(
                            writer, ringX[i], ringY[i], radius,
                            density * (2.5f - 1.0f * echoT), phase + echo * 0.72f,
                            (Math.PI * 2.0).toFloat() * (1.0f - 0.20f * echoT),
                            echoColor, echoFade * (0.76f - echo * 0.12f), 26
                        )
                    }
                    if (t < 0.18f) {
                        val p = t / 0.18f
                        appendDisk(
                            writer, ringX[i], ringY[i], density * (5.0f + 12.0f * p),
                            Color.WHITE, (1.0f - p) * (1.0f - p) * 0.64f
                        )
                    }
                } else {
                    val radius = density * (15.0f + 66.0f * eased)
                    val width = density * (2.5f - 0.9f * t)
                    val rotation = phase + t * 1.75f
                    val sweep = (Math.PI * 2.0).toFloat() * (1.0f - t * 0.68f)
                    appendArc(
                        writer, ringX[i], ringY[i], radius, width,
                        -rotation, sweep, color, fade * 0.92f, 34
                    )
                    appendArc(
                        writer, ringX[i], ringY[i], radius * 0.69f, width * 0.72f,
                        rotation * 1.6f + 1.1f, sweep * 0.78f,
                        innerColor, fade * 0.76f, 30
                    )
                    if (t < 0.24f) {
                        val p = t / 0.24f
                        val popAlpha = (1.0f - p) * (1.0f - p)
                        appendDisk(
                            writer, ringX[i], ringY[i], density * (7.0f + 19.0f * p),
                            Color.WHITE, popAlpha * 0.88f
                        )
                        appendArc(
                            writer, ringX[i], ringY[i], density * (5.0f + 34.0f * p),
                            density * (2.8f * (1.0f - p) + 0.45f),
                            rotation, (Math.PI * 2.0).toFloat(), Color.WHITE,
                            popAlpha * 0.82f, 26
                        )
                    }
                }
                writer.clearPositionScale()
            }
        }

        private fun appendArc(
            writer: VertexWriter,
            centerX: Float,
            centerY: Float,
            radius: Float,
            width: Float,
            start: Float,
            sweep: Float,
            color: Int,
            alpha: Float,
            segments: Int
        ) {
            if (sweep <= 0.001f || segments <= 0) {
                return
            }
            val inner = Math.max(1.0f, radius - width * 0.5f)
            val outer = radius + width * 0.5f
            val step = sweep / segments
            val cosStep = Math.cos(step.toDouble()).toFloat()
            val sinStep = Math.sin(step.toDouble()).toFloat()
            var cos0 = Math.cos(start.toDouble()).toFloat()
            var sin0 = Math.sin(start.toDouble()).toFloat()
            for (i in 0 until segments) {
                val cos1 = cos0 * cosStep - sin0 * sinStep
                val sin1 = sin0 * cosStep + cos0 * sinStep
                writer.triangle(
                    centerX + cos0 * outer, centerY + sin0 * outer, color, alpha,
                    centerX + cos0 * inner, centerY + sin0 * inner, color, alpha,
                    centerX + cos1 * outer, centerY + sin1 * outer, color, alpha
                )
                writer.triangle(
                    centerX + cos1 * outer, centerY + sin1 * outer, color, alpha,
                    centerX + cos0 * inner, centerY + sin0 * inner, color, alpha,
                    centerX + cos1 * inner, centerY + sin1 * inner, color, alpha
                )
                cos0 = cos1
                sin0 = sin1
            }
        }

        private fun appendDisk(
            writer: VertexWriter,
            centerX: Float,
            centerY: Float,
            radius: Float,
            color: Int,
            alpha: Float
        ) {
            val sides = 20
            val step = (Math.PI * 2.0 / sides).toFloat()
            val cosStep = Math.cos(step.toDouble()).toFloat()
            val sinStep = Math.sin(step.toDouble()).toFloat()
            var cos0 = 1.0f
            var sin0 = 0.0f
            val edgeColor = blendRgb(color, Color.WHITE, 0.18f)
            for (i in 0 until sides) {
                val cos1 = cos0 * cosStep - sin0 * sinStep
                val sin1 = sin0 * cosStep + cos0 * sinStep
                writer.triangle(
                    centerX, centerY, edgeColor, alpha,
                    centerX + cos0 * radius, centerY + sin0 * radius, color, alpha * 0.015f,
                    centerX + cos1 * radius, centerY + sin1 * radius, color, alpha * 0.015f
                )
                cos0 = cos1
                sin0 = sin1
            }
        }

        @Suppress("CyclomaticComplexMethod", "LoopWithTooManyJumpStatements")
        private fun appendParticles(writer: VertexWriter, now: Long) {
            for (i in particles.indices) {
                val p = particles[i]
                if (!p.active) {
                    continue
                }
                val elapsedMs = now - p.startTime
                if (elapsedMs < 0L) {
                    continue
                }
                if (elapsedMs >= p.lifeTime) {
                    val bubbleExpired = p.type == FxParticle.BUBBLE && p.lifeTime > 600L &&
                        elapsedMs - p.lifeTime <= 120L
                    val endSeconds = p.lifeTime / 1000.0f
                    var endX = p.x + p.vx * endSeconds
                    val endY = p.y + p.vy * endSeconds
                    if (bubbleExpired) {
                        endX += Math.sin((endSeconds * p.wobbleFrequency + p.phase).toDouble())
                            .toFloat() * p.wobbleAmplitude
                    }
                    val endColor = p.color
                    p.clear()
                    if (bubbleExpired) {
                        spawnBubblePop(endX, endY, endColor, now)
                    }
                    continue
                }
                val progress = elapsedMs / p.lifeTime.toFloat()
                val seconds = elapsedMs / 1000.0f
                val fade = 1.0f - progress
                val alphaFade = if (p.type == FxParticle.SMOKE) fade else fade * fade
                val alpha = (p.alpha / 255.0f) * alphaFade
                var x = p.x + p.vx * seconds
                var y = p.y + p.vy * seconds
                if (p.type == FxParticle.SMOKE) {
                    val dampedTravel = (
                        1.0f - Math.exp((-3.0f * seconds).toDouble()).toFloat()
                    ) / 3.0f
                    x = p.x + p.vx * dampedTravel
                    y = p.y + p.vy * dampedTravel
                }
                if (p.type == FxParticle.BUBBLE) {
                    x += Math.sin((seconds * p.wobbleFrequency + p.phase).toDouble())
                        .toFloat() * p.wobbleAmplitude
                    val radius = p.size * (0.92f + 0.08f * Math.sin((progress * 6.0f).toDouble()).toFloat())
                    appendArc(
                        writer, x, y, radius, density * 0.72f,
                        0.0f, (Math.PI * 2.0).toFloat(), p.color, alpha * 0.72f, 12
                    )
                    appendDisk(
                        writer, x - radius * 0.30f, y - radius * 0.30f,
                        Math.max(density * 0.38f, radius * 0.19f), Color.WHITE, alpha * 0.70f
                    )
                } else if (p.type == FxParticle.SMOKE) {
                    val radius = p.size * (0.75f + progress * 0.95f)
                    appendDisk(writer, x, y, radius, p.color, alpha * 0.23f)
                    appendDisk(writer, x, y, radius * 0.52f, p.color, alpha * 0.16f)
                } else if (p.type == FxParticle.GLOW) {
                    val radius = p.size * (1.0f + progress * 0.70f)
                    appendDisk(writer, x, y, radius, p.color, alpha * 0.16f)
                    appendArc(
                        writer, x, y, radius * 0.72f, density * 0.85f,
                        0.0f, (Math.PI * 2.0).toFloat(), p.color, alpha * 0.48f, 12
                    )
                } else if (p.type == FxParticle.SPECTRAL) {
                    val size = p.size * (1.0f - progress * 0.35f)
                    appendDisk(writer, x, y, size, p.color, alpha * 0.48f)
                    appendDisk(writer, x, y, size * 0.42f, p.secondaryColor, alpha * 0.74f)
                }
            }
        }

        private fun chooseTapVariant(): Int {
            var next: Int
            if (lastTapVariant < 0) {
                next = randomInt(TAP_VARIANT_COUNT)
            } else {
                next = randomInt(TAP_VARIANT_COUNT - 1)
                if (next >= lastTapVariant) {
                    next++
                }
            }
            lastTapVariant = next
            return next
        }

        private fun spawnTouchImpact(x: Float, y: Float, color: Int, variant: Int, now: Long) {
            var size: Float
            val alpha: Int
            val life: Long
            when (variant) {
                TAP_TWIN_RIPPLE -> {
                    size = density * 7.0f
                    alpha = 112
                    life = 360L
                }
                TAP_PRISM_SWEEP -> {
                    size = density * 5.5f
                    alpha = 96
                    life = 390L
                }
                TAP_ORBIT_HALO -> {
                    size = density * 10.0f
                    alpha = 116
                    life = 520L
                }
                TAP_TRIPLE_ECHO -> {
                    size = density * 6.5f
                    alpha = 104
                    life = 410L
                }
                TAP_CLASSIC_PULSE -> {
                    size = density * 8.5f
                    alpha = 128
                    life = 430L
                }
                else -> {
                    size = density * 8.5f
                    alpha = 128
                    life = 430L
                }
            }
            size *= TAP_SIZE_SCALE
            spawnParticle(
                FxParticle.GLOW, x, y, 0.0f, 0.0f,
                size, color, alpha, life, 0.0f, 0.0f, 0.0f, now
            )
        }

        fun spawnBubblePop(x: Float, y: Float, color: Int, now: Long) {
            spawnParticle(
                FxParticle.GLOW, x, y, 0.0f, -density * 0.6f,
                density * 2.6f, color, 72, 220L,
                0.0f, 0.0f, 0.0f, now
            )
        }

        private fun spawnTouchBubble(x: Float, y: Float, color: Int, now: Long) {
            var activeBubbles = 0
            for (i in particles.indices) {
                val particle = particles[i]
                if (particle.active && particle.type == FxParticle.BUBBLE &&
                    now - particle.startTime < particle.lifeTime
                ) {
                    activeBubbles++
                }
            }
            if (activeBubbles >= MAX_ACTIVE_BUBBLES) {
                return
            }
            val angle = random01() * (Math.PI * 2.0).toFloat()
            spawnParticle(
                FxParticle.BUBBLE, x, y,
                (random01() - 0.5f) * density * 5.0f,
                -density * (9.0f + random01() * 17.0f),
                density * (3.5f + random01() * 4.0f), color,
                125 + randomInt(70), 1300L + randomInt(800),
                density * (1.2f + random01() * 3.0f),
                1.8f + random01() * 2.8f, angle, now
            )
        }

        private fun spawnMovingSmoke(x: Float, y: Float, color: Int, now: Long) {
            val angle = random01() * (Math.PI * 2.0).toFloat()
            val speed = density * (6.0f + random01() * 12.0f)
            spawnParticle(
                FxParticle.SMOKE, x, y,
                Math.cos(angle.toDouble()).toFloat() * speed,
                Math.sin(angle.toDouble()).toFloat() * speed - density * 2.0f,
                density * (2.4f + random01() * 3.0f), color,
                65 + randomInt(50), 520L + randomInt(280),
                0.0f, 0.0f, angle, now
            )
        }

        private fun spawnSpectralParticle(x: Float, y: Float, color: Int, now: Long) {
            spawnParticle(
                FxParticle.SPECTRAL,
                x + (random01() - 0.5f) * density * 2.0f,
                y + (random01() - 0.5f) * density * 2.0f,
                (random01() - 0.5f) * density * 0.8f,
                -density * (0.45f + random01() * 0.9f),
                density * (1.0f + random01() * 1.2f), color,
                82 + randomInt(56), 340L + randomInt(180),
                0.0f, 0.0f, 0.0f, now
            )
        }

        private fun spawnParticle(
            type: Int,
            x: Float,
            y: Float,
            vx: Float,
            vy: Float,
            size: Float,
            color: Int,
            alpha: Int,
            life: Long,
            wobbleAmplitude: Float,
            wobbleFrequency: Float,
            phase: Float,
            now: Long
        ) {
            val slot = allocateParticle(now)
            if (slot < 0) {
                return
            }
            val p = particles[slot]
            p.active = true
            p.type = type
            p.x = x
            p.y = y
            p.vx = vx
            p.vy = vy
            p.size = size
            p.color = color
            p.secondaryColor = blendRgb(color, Color.WHITE, 0.55f)
            p.alpha = clampInt(alpha, 0, 255)
            p.startTime = now
            p.lifeTime = Math.max(80L, life)
            p.wobbleAmplitude = wobbleAmplitude
            p.wobbleFrequency = wobbleFrequency
            p.phase = phase
        }

        private fun allocateParticle(now: Long): Int {
            for (i in particles.indices) {
                val index = (particleWrite + i) % particles.size
                val p = particles[index]
                if (!p.active || now - p.startTime >= p.lifeTime) {
                    particleWrite = (index + 1) % particles.size
                    return index
                }
            }
            var oldestIndex = 0
            var oldestTime = Long.MAX_VALUE
            for (i in particles.indices) {
                if (particles[i].startTime < oldestTime) {
                    oldestTime = particles[i].startTime
                    oldestIndex = i
                }
            }
            particleWrite = (oldestIndex + 1) % particles.size
            return oldestIndex
        }

        fun findPaletteIndex(color: Int): Int {
            for (i in RAINBOW_COLORS.indices) {
                if (RAINBOW_COLORS[i] == color) {
                    return i
                }
            }
            return 0
        }

        private fun random01(): Float {
            seed = seed xor (seed shl 13)
            seed = seed xor (seed ushr 17)
            seed = seed xor (seed shl 5)
            return (seed and 0x00ffffff) / 16777215.0f
        }

        private fun randomInt(bound: Int): Int {
            if (bound <= 1) {
                return 0
            }
            return (random01() * bound).toInt() % bound
        }

        private fun randomBoolean(): Boolean {
            return random01() >= 0.5f
        }

        companion object {
            val RAINBOW_COLORS = intArrayOf(
                Color.rgb(255, 80, 80), Color.rgb(255, 120, 90),
                Color.rgb(255, 160, 80), Color.rgb(255, 200, 80),
                Color.rgb(255, 230, 120), Color.rgb(180, 255, 120),
                Color.rgb(120, 255, 140), Color.rgb(80, 255, 180),
                Color.rgb(80, 255, 220), Color.rgb(80, 220, 255),
                Color.rgb(80, 180, 255), Color.rgb(100, 140, 255),
                Color.rgb(120, 120, 255), Color.rgb(150, 100, 255),
                Color.rgb(180, 90, 255), Color.rgb(210, 90, 255),
                Color.rgb(255, 90, 255), Color.rgb(255, 100, 220),
                Color.rgb(255, 120, 180), Color.rgb(255, 140, 160),
                Color.rgb(255, 180, 200), Color.rgb(255, 220, 240),
                Color.rgb(180, 240, 255), Color.rgb(220, 180, 255),
                Color.rgb(255, 255, 255)
            )

            const val MAX_TRAIL_TRACKS = 32
            const val MAX_TRAIL_POINTS = 96
            const val MAX_RINGS = 32
            const val MAX_PARTICLES = 160
            const val TAP_VARIANT_COUNT = 5
            const val TAP_SIZE_SCALE = 0.80f
            const val TAP_CLASSIC_PULSE = 0
            const val TAP_TWIN_RIPPLE = 1
            const val TAP_PRISM_SWEEP = 2
            const val TAP_ORBIT_HALO = 3
            const val TAP_TRIPLE_ECHO = 4
            const val MAX_ACTIVE_BUBBLES = 24
            const val RELEASE_FADE_MS = 470L
            const val MAX_TRAIL_LENGTH_DP = 76.0f
            const val RING_LIFE_MS = 800L
            private const val COLOR_CHECK_INTERVAL_MS = 220.0f
            private const val COLOR_TRANSITION_MS = 455.0f
            private const val TRAIL_SAMPLE_STEP_DP = 3.2f
            private const val MIN_INPUT_DISTANCE_DP = 0.80f
            private const val BUBBLE_SPACING_DP = 22.0f
            private const val SMOKE_SPACING_DP = 48.0f
            private const val GLOW_SPACING_DP = 66.0f

            private const val ACTION_DOWN_VALUE = 0
            private const val ACTION_UP_VALUE = 1
            private const val ACTION_MOVE_VALUE = 2
            private const val ACTION_CANCEL_VALUE = 3
            private const val ACTION_POINTER_DOWN_VALUE = 5
            private const val ACTION_POINTER_UP_VALUE = 6

            fun tailWidthProfile(position: Float): Float {
                val p = clamp(position, 0.0f, 1.0f)
                val smooth = p * p * (3.0f - 2.0f * p)
                return 0.16f + 0.84f * smooth
            }

            fun tailAlphaProfile(position: Float): Float {
                val p = clamp(position, 0.0f, 1.0f)
                val smooth = p * p * (3.0f - 2.0f * p)
                return 0.62f + 0.38f * smooth
            }

            fun easeOutCubic(value: Float): Float {
                val t = clamp(value, 0.0f, 1.0f)
                val inverse = 1.0f - t
                return 1.0f - inverse * inverse * inverse
            }

            private fun lerpRgb(from: Int, to: Int, progress: Float): Int {
                val p = clamp(progress, 0.0f, 1.0f)
                val r = (Color.red(from) * (1.0f - p) + Color.red(to) * p).toInt()
                val g = (Color.green(from) * (1.0f - p) + Color.green(to) * p).toInt()
                val b = (Color.blue(from) * (1.0f - p) + Color.blue(to) * p).toInt()
                return Color.rgb(r, g, b)
            }

            private fun blendRgb(first: Int, second: Int, amount: Float): Int {
                return lerpRgb(first, second, amount)
            }

            fun clamp(value: Float, min: Float, max: Float): Float {
                return Math.max(min, Math.min(max, value))
            }

            private fun isFinite(value: Float): Boolean {
                return !java.lang.Float.isNaN(value) && !java.lang.Float.isInfinite(value)
            }

            fun clampInt(value: Int, min: Int, max: Int): Int {
                return Math.max(min, Math.min(max, value))
            }
        }
    }

    private object MultiTouchCompat {
        fun getPointerCount(event: MotionEvent): Int = event.pointerCount

        fun getPointerId(event: MotionEvent, index: Int): Int = event.getPointerId(index)

        fun getX(event: MotionEvent, index: Int): Float = event.getX(index)

        fun getY(event: MotionEvent, index: Int): Float = event.getY(index)

        fun getEventTime(event: MotionEvent): Long = event.eventTime

        fun getHistorySize(event: MotionEvent): Int = event.historySize

        fun getHistoricalEventTime(event: MotionEvent, position: Int): Long =
            event.getHistoricalEventTime(position)

        fun getHistoricalX(event: MotionEvent, pointerIndex: Int, position: Int): Float =
            event.getHistoricalX(pointerIndex, position)

        fun getHistoricalY(event: MotionEvent, pointerIndex: Int, position: Int): Float =
            event.getHistoricalY(pointerIndex, position)
    }

    private class VertexWriter(val data: FloatBuffer, val maxVertices: Int) {
        var vertices = 0
        var overflow = false
        private var positionScale = 1.0f
        private var scalePivotX = 0.0f
        private var scalePivotY = 0.0f

        fun reset() {
            vertices = 0
            overflow = false
            positionScale = 1.0f
            data.clear()
        }

        fun setPositionScale(pivotX: Float, pivotY: Float, scale: Float) {
            if (java.lang.Float.isNaN(pivotX) || java.lang.Float.isInfinite(pivotX) ||
                java.lang.Float.isNaN(pivotY) || java.lang.Float.isInfinite(pivotY) ||
                java.lang.Float.isNaN(scale) || java.lang.Float.isInfinite(scale) || scale <= 0.0f
            ) {
                positionScale = 1.0f
                return
            }
            scalePivotX = pivotX
            scalePivotY = pivotY
            positionScale = scale
        }

        fun clearPositionScale() {
            positionScale = 1.0f
        }

        fun triangle(
            x0: Float, y0: Float, color0: Int, alpha0: Float,
            x1: Float, y1: Float, color1: Int, alpha1: Float,
            x2: Float, y2: Float, color2: Int, alpha2: Float
        ) {
            if (vertices + 3 > maxVertices) {
                overflow = true
                return
            }
            vertex(x0, y0, color0, alpha0)
            vertex(x1, y1, color1, alpha1)
            vertex(x2, y2, color2, alpha2)
        }

        fun vertex(x: Float, y: Float, color: Int, alpha: Float) {
            if (vertices >= maxVertices) {
                overflow = true
                return
            }
            var vx = x
            var vy = y
            if (positionScale != 1.0f) {
                vx = scalePivotX + (vx - scalePivotX) * positionScale
                vy = scalePivotY + (vy - scalePivotY) * positionScale
            }
            val position = vertices * 6
            data.put(position, vx)
            data.put(position + 1, vy)
            data.put(position + 2, Color.red(color) / 255.0f)
            data.put(position + 3, Color.green(color) / 255.0f)
            data.put(position + 4, Color.blue(color) / 255.0f)
            data.put(position + 5, Math.max(0.0f, Math.min(1.0f, alpha)))
            vertices++
        }
    }

    @Suppress("TooManyFunctions")
    private class GLFxView(
        context: Context,
        private val state: EffectState,
        preferredVersion: Int
    ) : GLSurfaceView(context), GLSurfaceView.Renderer, FxLayer {

        private val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(MAX_VERTICES * 6 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        private val writer = VertexWriter(vertexBuffer, MAX_VERTICES)
        private val frameLock = Any()

        @Volatile
        private var disposed = false

        @Volatile
        private var lifecyclePaused = false
        private var lifecycleAction = LIFECYCLE_UNKNOWN
        private var framePending = false
        private var lastFrameRequestUptime = 0L

        @Volatile
        private var fallbackRequested = false
        private var fallbackRunnable: Runnable? = null

        @Volatile
        private var firstFrameDrawn = false

        @Volatile
        private var watchdogScheduled = false
        private var program = 0
        private var aPosition = 0
        private var aColor = 0
        private var aAlpha = 0
        private var uResolution = 0
        private var surfaceWidth = 0
        private var surfaceHeight = 0

        private val frameRunnable = Runnable {
            val now = SystemClock.uptimeMillis()
            synchronized(frameLock) {
                framePending = false
                lastFrameRequestUptime = now
            }
            if (!disposed && !lifecyclePaused) {
                requestRender()
            }
        }

        private val surfaceWatchdog = Runnable {
            watchdogScheduled = false
            if (!disposed && !lifecyclePaused && !firstFrameDrawn) {
                requestCanvasFallback()
            }
        }

        init {
            holder.setFormat(PixelFormat.TRANSLUCENT)
            setEGLConfigChooser(AdaptiveEGLConfigChooser(preferredVersion, this))
            setEGLContextClientVersion(2)
            setEGLContextFactory(AdaptiveContextFactory(preferredVersion, this))
            setZOrderOnTop(true)
            setRenderer(this)
            renderMode = RENDERMODE_WHEN_DIRTY
            isFocusable = false
            isClickable = false
            setBackgroundColor(Color.TRANSPARENT)
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            firstFrameDrawn = false
            removeCallbacks(surfaceWatchdog)
            watchdogScheduled = !lifecyclePaused && postDelayed(surfaceWatchdog, 1800L)
            try {
                GLES20.glClearColor(0.0f, 0.0f, 0.0f, 0.0f)
                GLES20.glDisable(GLES20.GL_DEPTH_TEST)
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFuncSeparate(
                    GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA,
                    GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA
                )
                program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
                if (program == 0) {
                    requestCanvasFallback()
                    return
                }
                aPosition = GLES20.glGetAttribLocation(program, "aPosition")
                aColor = GLES20.glGetAttribLocation(program, "aColor")
                aAlpha = GLES20.glGetAttribLocation(program, "aAlpha")
                uResolution = GLES20.glGetUniformLocation(program, "uResolution")
                if (aPosition < 0 || aColor < 0 || aAlpha < 0 || uResolution < 0) {
                    requestCanvasFallback()
                }
            } catch (ignored: GLException) {
                requestCanvasFallback()
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            surfaceWidth = Math.max(1, width)
            surfaceHeight = Math.max(1, height)
            try {
                GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
            } catch (ignored: GLException) {
                requestCanvasFallback()
            }
        }

        override fun onDrawFrame(gl: GL10?) {
            if (disposed || lifecyclePaused) {
                return
            }
            try {
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                if (program == 0 || surfaceWidth <= 0 || surfaceHeight <= 0) {
                    if (program == 0) {
                        requestCanvasFallback()
                    } else {
                        scheduleNextFrame()
                    }
                    return
                }
                val now = SystemClock.uptimeMillis()
                val count = state.buildVertices(writer, now)
                if (writer.overflow) {
                    requestCanvasFallback()
                    return
                }
                if (count > 0) {
                    GLES20.glUseProgram(program)
                    GLES20.glUniform2f(uResolution, surfaceWidth.toFloat(), surfaceHeight.toFloat())
                    vertexBuffer.position(0)
                    GLES20.glEnableVertexAttribArray(aPosition)
                    GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 24, vertexBuffer)
                    vertexBuffer.position(2)
                    GLES20.glEnableVertexAttribArray(aColor)
                    GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, 24, vertexBuffer)
                    vertexBuffer.position(5)
                    GLES20.glEnableVertexAttribArray(aAlpha)
                    GLES20.glVertexAttribPointer(aAlpha, 1, GLES20.GL_FLOAT, false, 24, vertexBuffer)
                    vertexBuffer.position(0)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
                    GLES20.glDisableVertexAttribArray(aPosition)
                    GLES20.glDisableVertexAttribArray(aColor)
                    GLES20.glDisableVertexAttribArray(aAlpha)
                }
                val glError = GLES20.glGetError()
                if (glError != GLES20.GL_NO_ERROR) {
                    requestCanvasFallback()
                    return
                }
                firstFrameDrawn = true
                removeCallbacks(surfaceWatchdog)
                watchdogScheduled = false
                if (state.active(now)) {
                    scheduleNextFrame()
                }
            } catch (ignored: GLException) {
                requestCanvasFallback()
            }
        }

        private fun scheduleNextFrame() {
            val now = SystemClock.uptimeMillis()
            queueFrameRequest(state.recommendedFrameDelay(now), false)
        }

        private fun queueFrameRequest(preferredDelay: Long, urgent: Boolean) {
            synchronized(frameLock) {
                if (disposed || lifecyclePaused) {
                    return
                }
                if (framePending) {
                    if (!urgent) {
                        return
                    }
                    removeCallbacks(frameRunnable)
                    framePending = false
                }
                val now = SystemClock.uptimeMillis()
                val elapsed = now - lastFrameRequestUptime
                val throttleDelay = if (elapsed >= FRAME_INTERVAL_MS) 0L else FRAME_INTERVAL_MS - elapsed
                val delay = Math.max(Math.max(0L, preferredDelay), throttleDelay)
                framePending = true
                val queued = if (delay == 0L) post(frameRunnable) else postDelayed(frameRunnable, delay)
                if (!queued) {
                    framePending = false
                }
            }
        }

        override fun wake() {
            if (disposed || lifecyclePaused) {
                return
            }
            if (!firstFrameDrawn && !watchdogScheduled) {
                watchdogScheduled = postDelayed(surfaceWatchdog, 1800L)
            }
            queueFrameRequest(0L, true)
        }

        override fun pauseLayer() {
            synchronized(this) {
                if (disposed || lifecycleAction == LIFECYCLE_PAUSED) {
                    return
                }
                lifecycleAction = LIFECYCLE_PAUSED
                lifecyclePaused = true
            }
            removeCallbacks(frameRunnable)
            removeCallbacks(surfaceWatchdog)
            watchdogScheduled = false
            synchronized(frameLock) {
                framePending = false
            }
            state.cancelActivePointers(SystemClock.uptimeMillis())
            try {
                onPause()
            } catch (ignored: Throwable) {
            }
        }

        override fun resumeLayer() {
            synchronized(this) {
                if (disposed || lifecycleAction == LIFECYCLE_RESUMED) {
                    return
                }
                lifecycleAction = LIFECYCLE_RESUMED
                lifecyclePaused = false
            }
            try {
                onResume()
            } catch (ignored: Throwable) {
                requestCanvasFallback()
                return
            }
            wake()
        }

        override fun dispose() {
            synchronized(this) {
                if (disposed) {
                    return
                }
                disposed = true
                lifecyclePaused = true
            }
            removeCallbacks(frameRunnable)
            removeCallbacks(surfaceWatchdog)
            watchdogScheduled = false
            val pendingFallback: Runnable?
            synchronized(this) {
                pendingFallback = fallbackRunnable
                fallbackRunnable = null
                fallbackRequested = false
            }
            if (pendingFallback != null) {
                removeCallbacks(pendingFallback)
            }
            synchronized(frameLock) {
                framePending = false
            }
            try {
                if (lifecycleAction != LIFECYCLE_PAUSED) {
                    onPause()
                }
            } catch (ignored: Throwable) {
            }
            lifecycleAction = LIFECYCLE_PAUSED
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(frameRunnable)
            removeCallbacks(surfaceWatchdog)
            watchdogScheduled = false
            synchronized(frameLock) {
                framePending = false
            }
            super.onDetachedFromWindow()
        }

        fun requestCanvasFallback() {
            if (disposed) {
                return
            }
            synchronized(this) {
                if (fallbackRequested) {
                    return
                }
                fallbackRequested = true
            }
            val fallbackTask = object : Runnable {
                private var attempts = 0

                override fun run() {
                    if (disposed) {
                        clearFallbackRequest(this)
                        return
                    }
                    val parent = this@GLFxView.parent
                    if (parent !is TouchDispatchLayout) {
                        if (attempts++ < 40) {
                            if (!postDelayed(this, 50L)) {
                                clearFallbackRequest(this)
                            }
                        } else {
                            clearFallbackRequest(this)
                        }
                        return
                    }
                    val host = parent
                    val canvas = CanvasFxView(context, state)
                    val activity = findActivity(context)
                    if (!host.replaceLayer(this@GLFxView, canvas, canvas)) {
                        canvas.dispose()
                        clearFallbackRequest(this)
                        return
                    }
                    if (activity != null) {
                        putInstalled(activity, canvas)
                        val guard = getActivityGuard(activity, false)
                        if (guard != null) {
                            applyLifecycleToInstalledLayer(activity, guard)
                        } else {
                            canvas.wake()
                        }
                    } else {
                        canvas.wake()
                    }
                    dispose()
                }
            }
            synchronized(this) {
                fallbackRunnable = fallbackTask
            }
            if (!post(fallbackTask)) {
                clearFallbackRequest(fallbackTask)
            }
        }

        private fun clearFallbackRequest(expected: Runnable) {
            synchronized(this) {
                if (fallbackRunnable === expected) {
                    fallbackRunnable = null
                    fallbackRequested = false
                }
            }
        }

        companion object {
            private const val MAX_VERTICES = 102400
            private const val FRAME_INTERVAL_MS = 16L
            private const val VERTEX_SHADER = """
                attribute vec2 aPosition;
                attribute vec3 aColor;
                attribute float aAlpha;
                uniform vec2 uResolution;
                varying vec3 vColor;
                varying float vAlpha;
                void main(){
                 vec2 p=vec2((aPosition.x/uResolution.x)*2.0-1.0,1.0-(aPosition.y/uResolution.y)*2.0);
                 gl_Position=vec4(p,0.0,1.0); vColor=aColor; vAlpha=aAlpha;
                }
            """.trimIndent()
            private const val FRAGMENT_SHADER = """
                precision mediump float;
                varying vec3 vColor;
                varying float vAlpha;
                void main(){
                 gl_FragColor=vec4(vColor,vAlpha);
                }
            """.trimIndent()

            private fun createProgram(vertexSource: String, fragmentSource: String): Int {
                val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
                if (vertex == 0) {
                    return 0
                }
                val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
                if (fragment == 0) {
                    GLES20.glDeleteShader(vertex)
                    return 0
                }
                val program = GLES20.glCreateProgram()
                if (program == 0) {
                    GLES20.glDeleteShader(vertex)
                    GLES20.glDeleteShader(fragment)
                    return 0
                }
                GLES20.glAttachShader(program, vertex)
                GLES20.glAttachShader(program, fragment)
                GLES20.glLinkProgram(program)
                val status = IntArray(1)
                GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
                GLES20.glDeleteShader(vertex)
                GLES20.glDeleteShader(fragment)
                if (status[0] == 0) {
                    GLES20.glDeleteProgram(program)
                    return 0
                }
                return program
            }

            private fun compileShader(type: Int, source: String): Int {
                val shader = GLES20.glCreateShader(type)
                if (shader == 0) {
                    return 0
                }
                GLES20.glShaderSource(shader, source)
                GLES20.glCompileShader(shader)
                val status = IntArray(1)
                GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
                if (status[0] == 0) {
                    GLES20.glDeleteShader(shader)
                    return 0
                }
                return shader
            }
        }
    }

    private class AdaptiveEGLConfigChooser(
        private val preferredVersion: Int,
        private val owner: GLFxView?
    ) : GLSurfaceView.EGLConfigChooser {

        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig? {
            var config: EGLConfig? = null
            if (preferredVersion >= 3) {
                config = choose(egl, display, EGL_ES3_BIT_VALUE or EGL_ES2_BIT_VALUE)
                if (config == null) {
                    config = choose(egl, display, EGL_ES3_BIT_VALUE)
                }
            }
            if (config == null) {
                config = choose(egl, display, EGL_ES2_BIT_VALUE)
            }
            if (config == null && owner != null) {
                owner.requestCanvasFallback()
            }
            return config
        }

        private fun choose(egl: EGL10, display: EGLDisplay, renderableType: Int): EGLConfig? {
            val attributes = intArrayOf(
                EGL_SURFACE_TYPE_VALUE, EGL_WINDOW_BIT_VALUE,
                EGL_RED_SIZE_VALUE, 8,
                EGL_GREEN_SIZE_VALUE, 8,
                EGL_BLUE_SIZE_VALUE, 8,
                EGL_ALPHA_SIZE_VALUE, 8,
                EGL_RENDERABLE_TYPE_VALUE, renderableType,
                EGL10.EGL_NONE
            )
            val count = IntArray(1)
            return try {
                if (!egl.eglChooseConfig(display, attributes, null, 0, count) || count[0] <= 0) {
                    return null
                }
                val configs = arrayOfNulls<EGLConfig>(count[0])
                if (!egl.eglChooseConfig(display, attributes, configs, configs.size, count) ||
                    count[0] <= 0
                ) {
                    return null
                }
                configs[0]
            } catch (ignored: Throwable) {
                null
            }
        }

        companion object {
            private const val EGL_SURFACE_TYPE_VALUE = 0x3033
            private const val EGL_WINDOW_BIT_VALUE = 0x0004
            private const val EGL_RED_SIZE_VALUE = 0x3024
            private const val EGL_GREEN_SIZE_VALUE = 0x3023
            private const val EGL_BLUE_SIZE_VALUE = 0x3022
            private const val EGL_ALPHA_SIZE_VALUE = 0x3021
            private const val EGL_RENDERABLE_TYPE_VALUE = 0x3040
            private const val EGL_ES2_BIT_VALUE = 0x0004
            private const val EGL_ES3_BIT_VALUE = 0x0040
        }
    }

    private class AdaptiveContextFactory(
        private val preferred: Int,
        private val owner: GLFxView?
    ) : GLSurfaceView.EGLContextFactory {

        override fun createContext(egl: EGL10, display: EGLDisplay, config: EGLConfig): EGLContext {
            val value = IntArray(1)
            var renderable = 0
            try {
                if (egl.eglGetConfigAttrib(display, config, EGL_RENDERABLE_TYPE_VALUE, value)) {
                    renderable = value[0]
                }
            } catch (ignored: Throwable) {
                renderable = 0
            }
            if (renderable == 0) {
                renderable = EGL_ES2_BIT_VALUE or if (preferred >= 3) EGL_ES3_BIT_VALUE else 0
            }

            if (preferred >= 3 && ANDROID_API >= 18 &&
                (renderable and EGL_ES3_BIT_VALUE) != 0
            ) {
                val context = tryCreate(egl, display, config, 3)
                if (context != null) {
                    return context
                }
            }
            if ((renderable and EGL_ES2_BIT_VALUE) != 0 || preferred < 3) {
                val context = tryCreate(egl, display, config, 2)
                if (context != null) {
                    return context
                }
            }
            owner?.requestCanvasFallback()
            return EGL10.EGL_NO_CONTEXT
        }

        private fun tryCreate(
            egl: EGL10,
            display: EGLDisplay,
            config: EGLConfig,
            version: Int
        ): EGLContext? {
            val attributes = intArrayOf(
                EGL_CONTEXT_CLIENT_VERSION, version, EGL10.EGL_NONE
            )
            try {
                val context = egl.eglCreateContext(
                    display, config,
                    EGL10.EGL_NO_CONTEXT, attributes
                )
                if (context != null && context !== EGL10.EGL_NO_CONTEXT) {
                    return context
                }
            } catch (ignored: Throwable) {
            }
            return null
        }

        override fun destroyContext(egl: EGL10, display: EGLDisplay, context: EGLContext?) {
            if (context != null && context !== EGL10.EGL_NO_CONTEXT) {
                try {
                    egl.eglDestroyContext(display, context)
                } catch (ignored: Throwable) {
                }
            }
        }

        companion object {
            private const val EGL_CONTEXT_CLIENT_VERSION = 0x3098
            private const val EGL_RENDERABLE_TYPE_VALUE = 0x3040
            private const val EGL_ES2_BIT_VALUE = 0x0004
            private const val EGL_ES3_BIT_VALUE = 0x0040
        }
    }

    private class CanvasFxView(
        context: Context,
        private val state: EffectState
    ) : View(context), FxLayer {

        private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val path = Path()

        @Volatile
        private var disposed = false

        @Volatile
        private var lifecyclePaused = false
        private var lifecycleAction = LIFECYCLE_UNKNOWN
        private var redrawPending = false

        private val redraw = Runnable {
            redrawPending = false
            if (!disposed && !lifecyclePaused) {
                invalidate()
            }
        }

        init {
            setWillNotDraw(false)
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = false
            setBackgroundColor(Color.TRANSPARENT)
            trailPaint.style = Paint.Style.STROKE
            trailPaint.strokeCap = Paint.Cap.ROUND
            trailPaint.strokeJoin = Paint.Join.ROUND
            glowPaint.style = Paint.Style.STROKE
            glowPaint.strokeCap = Paint.Cap.ROUND
            glowPaint.strokeJoin = Paint.Join.ROUND
            particlePaint.style = Paint.Style.FILL
            whitePaint.style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (disposed || lifecyclePaused) {
                return
            }
            val now = SystemClock.uptimeMillis()
            val stillActive: Boolean
            synchronized(state) {
                for (i in state.tracks.indices) {
                    state.updateTrackColor(state.tracks[i], now)
                }
                drawTrails(canvas, now)
                drawRings(canvas, now)
                drawParticles(canvas, now)
                stillActive = state.active(now)
            }
            if (stillActive) {
                scheduleRedraw(state.recommendedFrameDelay(now))
            }
        }

        private fun drawTrails(canvas: Canvas, now: Long) {
            for (trackIndex in state.tracks.indices) {
                val track = state.tracks[trackIndex]
                if (track.count < 2) {
                    continue
                }
                val releaseAlpha = if (track.pointerDown) {
                    255
                } else {
                    (255.0f * EffectState.clamp(
                        1.0f - (now - track.releaseTime) / EffectState.RELEASE_FADE_MS.toFloat(),
                        0.0f, 1.0f
                    )).toInt()
                }
                val first = track.start
                val last = (track.start + track.count - 1) % EffectState.MAX_TRAIL_POINTS
                val tailWidth = EffectState.tailWidthProfile(0.0f)
                val tailAlpha = EffectState.tailAlphaProfile(0.0f)
                particlePaint.color = withAlpha(
                    track.currentColor,
                    (255.0f * tailAlpha * releaseAlpha / 255.0f).toInt()
                )
                canvas.drawCircle(
                    track.x[first], track.y[first],
                    track.strokeWidth * 0.5f * tailWidth, particlePaint
                )

                for (i in 0 until track.count - 1) {
                    val a = (track.start + i) % EffectState.MAX_TRAIL_POINTS
                    val b = (track.start + i + 1) % EffectState.MAX_TRAIL_POINTS
                    val positionA = i / Math.max(1, track.count - 1).toFloat()
                    val positionB = (i + 1) / Math.max(1, track.count - 1).toFloat()
                    val widthA = EffectState.tailWidthProfile(positionA)
                    val widthB = EffectState.tailWidthProfile(positionB)
                    val alphaProfileA = EffectState.tailAlphaProfile(positionA)
                    val alphaProfileB = EffectState.tailAlphaProfile(positionB)
                    val widthProfile = (widthA + widthB) * 0.5f
                    val alphaProfile = (alphaProfileA + alphaProfileB) * 0.5f
                    val alpha = (releaseAlpha * alphaProfile).toInt()

                    glowPaint.style = Paint.Style.STROKE
                    glowPaint.strokeWidth = (track.strokeWidth + state.density * 8.0f) * widthProfile
                    glowPaint.color = withAlpha(track.currentColor, (alpha * 0.24f).toInt())
                    canvas.drawLine(track.x[a], track.y[a], track.x[b], track.y[b], glowPaint)

                    trailPaint.style = Paint.Style.STROKE
                    trailPaint.strokeWidth = track.strokeWidth * widthProfile
                    trailPaint.color = withAlpha(track.currentColor, alpha)
                    canvas.drawLine(track.x[a], track.y[a], track.x[b], track.y[b], trailPaint)

                    whitePaint.style = Paint.Style.STROKE
                    whitePaint.strokeCap = Paint.Cap.ROUND
                    whitePaint.strokeJoin = Paint.Join.ROUND
                    whitePaint.strokeWidth = Math.max(
                        state.density * 0.28f,
                        track.strokeWidth * 0.16f * widthProfile
                    )
                    whitePaint.color = Color.argb((alpha * 0.34f).toInt(), 255, 255, 255)
                    canvas.drawLine(track.x[a], track.y[a], track.x[b], track.y[b], whitePaint)
                }

                particlePaint.style = Paint.Style.FILL
                particlePaint.color = withAlpha(track.currentColor, releaseAlpha)
                canvas.drawCircle(
                    track.x[last], track.y[last],
                    track.strokeWidth * 0.48f, particlePaint
                )
                whitePaint.style = Paint.Style.FILL
                whitePaint.color = Color.argb((releaseAlpha * 0.72f).toInt(), 255, 255, 255)
                canvas.drawCircle(
                    track.x[last], track.y[last],
                    Math.max(1.0f, track.strokeWidth * 0.15f), whitePaint
                )
            }
        }

        @Suppress("CyclomaticComplexMethod", "LoopWithTooManyJumpStatements")
        private fun drawRings(canvas: Canvas, now: Long) {
            for (i in 0 until EffectState.MAX_RINGS) {
                val start = state.ringStart[i]
                if (start <= 0L) {
                    continue
                }
                val t = (now - start) / EffectState.RING_LIFE_MS.toFloat()
                if (t < 0.0f || t >= 1.0f) {
                    continue
                }
                val variant = state.ringVariant[i]
                val color = state.ringColor[i]
                val innerColor = EffectState.RAINBOW_COLORS[
                    (state.findPaletteIndex(color) + 5) % EffectState.RAINBOW_COLORS.size
                ]
                val phase = state.ringPhase[i]
                val fade = (1.0f - t) * (1.0f - t * 0.18f)
                val eased = EffectState.easeOutCubic(t)
                val tapCanvasSave = canvas.save()
                canvas.scale(
                    EffectState.TAP_SIZE_SCALE, EffectState.TAP_SIZE_SCALE,
                    state.ringX[i], state.ringY[i]
                )

                try {
                    if (variant == EffectState.TAP_TWIN_RIPPLE) {
                        val radius = state.density * (11.0f + 62.0f * eased)
                        val width = state.density * (2.7f - 1.0f * t)
                        trailPaint.style = Paint.Style.STROKE
                        trailPaint.strokeWidth = width
                        trailPaint.color = withAlpha(color, (255.0f * fade * 0.92f).toInt())
                        rect.set(
                            state.ringX[i] - radius, state.ringY[i] - radius,
                            state.ringX[i] + radius, state.ringY[i] + radius
                        )
                        canvas.drawArc(
                            rect,
                            Math.toDegrees((phase - t * 1.4f).toDouble()).toFloat(),
                            Math.toDegrees(((Math.PI * 2.0).toFloat() * (1.0f - 0.12f * t)).toDouble()).toFloat(),
                            false, trailPaint
                        )
                        if (t >= 0.13f) {
                            val echoT = EffectState.clamp((t - 0.13f) / 0.87f, 0.0f, 1.0f)
                            val echoFade = (1.0f - echoT) * (1.0f - echoT * 0.12f)
                            val echoRadius = state.density * (8.0f + 56.0f * EffectState.easeOutCubic(echoT))
                            trailPaint.strokeWidth = width * 0.72f
                            trailPaint.color = withAlpha(innerColor, (255.0f * echoFade * 0.62f).toInt())
                            rect.set(
                                state.ringX[i] - echoRadius, state.ringY[i] - echoRadius,
                                state.ringX[i] + echoRadius, state.ringY[i] + echoRadius
                            )
                            canvas.drawArc(
                                rect,
                                Math.toDegrees((phase + 1.7f + echoT * 1.1f).toDouble()).toFloat(),
                                Math.toDegrees(
                                    ((Math.PI * 2.0).toFloat() * (1.0f - 0.16f * echoT)).toDouble()
                                ).toFloat(),
                                false, trailPaint
                            )
                        }
                        if (t < 0.20f) {
                            val p = t / 0.20f
                            particlePaint.style = Paint.Style.FILL
                            particlePaint.color = Color.argb(
                                (255.0f * (1.0f - p) * (1.0f - p) * 0.72f).toInt(),
                                255, 255, 255
                            )
                            canvas.drawCircle(
                                state.ringX[i], state.ringY[i],
                                state.density * (6.0f + 14.0f * p), particlePaint
                            )
                        }
                    } else if (variant == EffectState.TAP_PRISM_SWEEP) {
                        val radius = state.density * (14.0f + 59.0f * eased)
                        val width = state.density * (3.0f - 1.35f * t)
                        val sweepA = Math.PI.toFloat() * 0.92f * (1.0f - 0.18f * t)
                        val sweepB = Math.PI.toFloat() * 0.66f * (1.0f - 0.12f * t)
                        trailPaint.style = Paint.Style.STROKE
                        trailPaint.strokeWidth = width
                        trailPaint.color = withAlpha(color, (255.0f * fade * 0.98f).toInt())
                        rect.set(
                            state.ringX[i] - radius, state.ringY[i] - radius,
                            state.ringX[i] + radius, state.ringY[i] + radius
                        )
                        canvas.drawArc(
                            rect,
                            Math.toDegrees((phase + t * 4.8f).toDouble()).toFloat(),
                            Math.toDegrees(sweepA.toDouble()).toFloat(),
                            false, trailPaint
                        )
                        val radiusB = radius * 0.76f
                        trailPaint.strokeWidth = width * 0.78f
                        trailPaint.color = withAlpha(innerColor, (255.0f * fade * 0.78f).toInt())
                        rect.set(
                            state.ringX[i] - radiusB, state.ringY[i] - radiusB,
                            state.ringX[i] + radiusB, state.ringY[i] + radiusB
                        )
                        canvas.drawArc(
                            rect,
                            Math.toDegrees((phase + 2.35f - t * 3.7f).toDouble()).toFloat(),
                            Math.toDegrees(sweepB.toDouble()).toFloat(),
                            false, trailPaint
                        )
                        val radiusC = radius * 1.08f
                        trailPaint.strokeWidth = width * 0.42f
                        trailPaint.color = Color.argb((255.0f * fade * 0.48f).toInt(), 255, 255, 255)
                        rect.set(
                            state.ringX[i] - radiusC, state.ringY[i] - radiusC,
                            state.ringX[i] + radiusC, state.ringY[i] + radiusC
                        )
                        canvas.drawArc(
                            rect,
                            Math.toDegrees((phase + 4.20f + t * 2.2f).toDouble()).toFloat(),
                            Math.toDegrees((sweepB * 0.54f).toDouble()).toFloat(),
                            false, trailPaint
                        )
                        if (t < 0.18f) {
                            val p = t / 0.18f
                            particlePaint.style = Paint.Style.FILL
                            particlePaint.color = Color.argb(
                                (255.0f * (1.0f - p) * (1.0f - p) * 0.76f).toInt(),
                                255, 255, 255
                            )
                            canvas.drawCircle(
                                state.ringX[i], state.ringY[i],
                                state.density * (7.0f + 10.0f * p), particlePaint
                            )
                        }
                    } else if (variant == EffectState.TAP_ORBIT_HALO) {
                        val radius = state.density * (17.0f + 43.0f * eased)
                        val width = state.density * (3.2f - 1.25f * t)
                        trailPaint.style = Paint.Style.STROKE
                        trailPaint.strokeWidth = width
                        trailPaint.color = withAlpha(color, (255.0f * fade * 0.76f).toInt())
                        rect.set(
                            state.ringX[i] - radius, state.ringY[i] - radius,
                            state.ringX[i] + radius, state.ringY[i] + radius
                        )
                        canvas.drawArc(
                            rect,
                            Math.toDegrees((phase - t * 2.4f).toDouble()).toFloat(),
                            360.0f,
                            false,
                            trailPaint
                        )
                        val inner = radius * 0.66f
                        trailPaint.strokeWidth = width * 0.70f
                        trailPaint.color = withAlpha(innerColor, (255.0f * fade * 0.72f).toInt())
                        rect.set(
                            state.ringX[i] - inner, state.ringY[i] - inner,
                            state.ringX[i] + inner, state.ringY[i] + inner
                        )
                        canvas.drawArc(
                            rect,
                            Math.toDegrees((phase + t * 3.2f + 0.8f).toDouble()).toFloat(),
                            266.4f, false, trailPaint
                        )
                        val orbitAngle = phase + t * 5.1f
                        val orbitRadius = radius * 0.72f
                        val orbitX = state.ringX[i] + Math.cos(orbitAngle.toDouble()).toFloat() * orbitRadius
                        val orbitY = state.ringY[i] + Math.sin(orbitAngle.toDouble()).toFloat() * orbitRadius
                        particlePaint.style = Paint.Style.FILL
                        particlePaint.color = Color.argb((255.0f * fade * 0.72f).toInt(), 255, 255, 255)
                        canvas.drawCircle(
                            orbitX, orbitY,
                            state.density * (2.0f + 1.2f * (1.0f - t)), particlePaint
                        )
                        particlePaint.color = withAlpha(color, (255.0f * fade * 0.28f).toInt())
                        canvas.drawCircle(
                            state.ringX[i], state.ringY[i],
                            state.density * (5.0f + 4.0f * (1.0f - t)), particlePaint
                        )
                    } else if (variant == EffectState.TAP_TRIPLE_ECHO) {
                        for (echo in 0 until 3) {
                            val delay = echo * 0.105f
                            if (t < delay) {
                                continue
                            }
                            val echoT = EffectState.clamp((t - delay) / (1.0f - delay), 0.0f, 1.0f)
                            val radius = state.density * (9.0f + 65.0f * EffectState.easeOutCubic(echoT))
                            val echoFade = (1.0f - echoT) * (1.0f - echoT * 0.08f)
                            val echoColor = if (echo == 1) innerColor else color
                            trailPaint.style = Paint.Style.STROKE
                            trailPaint.strokeWidth = state.density * (2.5f - 1.0f * echoT)
                            trailPaint.color = withAlpha(
                                echoColor,
                                (255.0f * echoFade * (0.76f - echo * 0.12f)).toInt()
                            )
                            rect.set(
                                state.ringX[i] - radius, state.ringY[i] - radius,
                                state.ringX[i] + radius, state.ringY[i] + radius
                            )
                            canvas.drawArc(
                                rect,
                                Math.toDegrees((phase + echo * 0.72f).toDouble()).toFloat(),
                                Math.toDegrees(
                                    ((Math.PI * 2.0).toFloat() * (1.0f - 0.20f * echoT)).toDouble()
                                ).toFloat(),
                                false, trailPaint
                            )
                        }
                        if (t < 0.18f) {
                            val p = t / 0.18f
                            particlePaint.style = Paint.Style.FILL
                            particlePaint.color = Color.argb(
                                (255.0f * (1.0f - p) * (1.0f - p) * 0.64f).toInt(),
                                255, 255, 255
                            )
                            canvas.drawCircle(
                                state.ringX[i], state.ringY[i],
                                state.density * (5.0f + 12.0f * p), particlePaint
                            )
                        }
                    } else {
                        val radius = state.density * (15.0f + 66.0f * eased)
                        val width = state.density * (2.5f - 0.9f * t)
                        trailPaint.style = Paint.Style.STROKE
                        trailPaint.strokeWidth = width
                        trailPaint.color = withAlpha(color, (255.0f * fade * 0.92f).toInt())
                        rect.set(
                            state.ringX[i] - radius, state.ringY[i] - radius,
                            state.ringX[i] + radius, state.ringY[i] + radius
                        )
                        canvas.drawArc(
                            rect,
                            Math.toDegrees((-(phase + t * 1.75f)).toDouble()).toFloat(),
                            Math.toDegrees(((Math.PI * 2.0).toFloat() * (1.0f - t * 0.68f)).toDouble()).toFloat(),
                            false, trailPaint
                        )
                        val inner = radius * 0.69f
                        trailPaint.strokeWidth = width * 0.72f
                        trailPaint.color = withAlpha(innerColor, (255.0f * fade * 0.76f).toInt())
                        rect.set(
                            state.ringX[i] - inner, state.ringY[i] - inner,
                            state.ringX[i] + inner, state.ringY[i] + inner
                        )
                        canvas.drawArc(
                            rect,
                            Math.toDegrees(((phase + t * 1.75f) * 1.6f + 1.1f).toDouble()).toFloat(),
                            Math.toDegrees(
                                ((Math.PI * 2.0).toFloat() * (1.0f - t * 0.68f) * 0.78f).toDouble()
                            ).toFloat(),
                            false, trailPaint
                        )
                        if (t < 0.24f) {
                            val p = t / 0.24f
                            val popAlpha = (1.0f - p) * (1.0f - p)
                            particlePaint.style = Paint.Style.FILL
                            particlePaint.color = Color.argb(
                                (255.0f * popAlpha * 0.88f).toInt(),
                                255, 255, 255
                            )
                            canvas.drawCircle(
                                state.ringX[i], state.ringY[i],
                                state.density * (7.0f + 19.0f * p), particlePaint
                            )
                            trailPaint.strokeWidth = state.density * (2.8f * (1.0f - p) + 0.45f)
                            trailPaint.color = Color.argb(
                                (255.0f * popAlpha * 0.82f).toInt(),
                                255, 255, 255
                            )
                            val shock = state.density * (5.0f + 34.0f * p)
                            rect.set(
                                state.ringX[i] - shock, state.ringY[i] - shock,
                                state.ringX[i] + shock, state.ringY[i] + shock
                            )
                            canvas.drawArc(rect, 0.0f, 360.0f, false, trailPaint)
                        }
                    }
                } finally {
                    canvas.restoreToCount(tapCanvasSave)
                }
            }
            trailPaint.style = Paint.Style.STROKE
            particlePaint.style = Paint.Style.FILL
        }

        @Suppress("CyclomaticComplexMethod", "LoopWithTooManyJumpStatements")
        private fun drawParticles(canvas: Canvas, now: Long) {
            for (i in state.particles.indices) {
                val p = state.particles[i]
                if (!p.active) {
                    continue
                }
                val elapsedMs = now - p.startTime
                if (elapsedMs < 0L) {
                    continue
                }
                if (elapsedMs >= p.lifeTime) {
                    val bubbleExpired = p.type == FxParticle.BUBBLE && p.lifeTime > 600L &&
                        elapsedMs - p.lifeTime <= 120L
                    val endSeconds = p.lifeTime / 1000.0f
                    var endX = p.x + p.vx * endSeconds
                    val endY = p.y + p.vy * endSeconds
                    if (bubbleExpired) {
                        endX += Math.sin((endSeconds * p.wobbleFrequency + p.phase).toDouble())
                            .toFloat() * p.wobbleAmplitude
                    }
                    val endColor = p.color
                    p.clear()
                    if (bubbleExpired) {
                        state.spawnBubblePop(endX, endY, endColor, now)
                    }
                    continue
                }
                val progress = elapsedMs / p.lifeTime.toFloat()
                val seconds = elapsedMs / 1000.0f
                val fade = 1.0f - progress
                val alphaFade = if (p.type == FxParticle.SMOKE) fade else fade * fade
                val alpha = (p.alpha * alphaFade).toInt()
                var x = p.x + p.vx * seconds
                var y = p.y + p.vy * seconds
                if (p.type == FxParticle.SMOKE) {
                    val dampedTravel = (
                        1.0f - Math.exp((-3.0f * seconds).toDouble()).toFloat()
                    ) / 3.0f
                    x = p.x + p.vx * dampedTravel
                    y = p.y + p.vy * dampedTravel
                }
                if (p.type == FxParticle.BUBBLE) {
                    x += Math.sin((seconds * p.wobbleFrequency + p.phase).toDouble())
                        .toFloat() * p.wobbleAmplitude
                    val radius = p.size * (0.92f + 0.08f * Math.sin((progress * 6.0f).toDouble()).toFloat())
                    trailPaint.style = Paint.Style.STROKE
                    trailPaint.strokeWidth = state.density * 0.72f
                    trailPaint.color = withAlpha(p.color, (alpha * 0.72f).toInt())
                    canvas.drawCircle(x, y, radius, trailPaint)
                    particlePaint.color = Color.argb((alpha * 0.70f).toInt(), 255, 255, 255)
                    canvas.drawCircle(
                        x - radius * 0.30f, y - radius * 0.30f,
                        Math.max(state.density * 0.38f, radius * 0.19f), particlePaint
                    )
                } else if (p.type == FxParticle.SMOKE) {
                    val radius = p.size * (0.75f + progress * 0.95f)
                    particlePaint.color = withAlpha(p.color, (alpha * 0.23f).toInt())
                    canvas.drawCircle(x, y, radius, particlePaint)
                    particlePaint.color = withAlpha(p.color, (alpha * 0.16f).toInt())
                    canvas.drawCircle(x, y, radius * 0.52f, particlePaint)
                } else if (p.type == FxParticle.GLOW) {
                    val radius = p.size * (1.0f + progress * 0.70f)
                    particlePaint.color = withAlpha(p.color, (alpha * 0.16f).toInt())
                    canvas.drawCircle(x, y, radius, particlePaint)
                    trailPaint.style = Paint.Style.STROKE
                    trailPaint.strokeWidth = state.density * 0.85f
                    trailPaint.color = withAlpha(p.color, (alpha * 0.48f).toInt())
                    canvas.drawCircle(x, y, radius * 0.72f, trailPaint)
                } else if (p.type == FxParticle.SPECTRAL) {
                    val size = p.size * (1.0f - progress * 0.35f)
                    particlePaint.color = withAlpha(p.color, (alpha * 0.48f).toInt())
                    canvas.drawCircle(x, y, size, particlePaint)
                    particlePaint.color = withAlpha(p.secondaryColor, (alpha * 0.74f).toInt())
                    canvas.drawCircle(x, y, size * 0.42f, particlePaint)
                }
            }
            trailPaint.style = Paint.Style.STROKE
            particlePaint.style = Paint.Style.FILL
        }

        private fun withAlpha(color: Int, alpha: Int): Int {
            return Color.argb(
                EffectState.clampInt(alpha, 0, 255),
                Color.red(color), Color.green(color), Color.blue(color)
            )
        }

        private fun scheduleRedraw(delayMs: Long) {
            if (!redrawPending && !disposed && !lifecyclePaused) {
                redrawPending = true
                if (!postDelayed(redraw, Math.max(16L, delayMs))) {
                    redrawPending = false
                }
            }
        }

        override fun wake() {
            if (!disposed && !lifecyclePaused) {
                if (redrawPending) {
                    removeCallbacks(redraw)
                    redrawPending = false
                }
                invalidate()
            }
        }

        override fun pauseLayer() {
            synchronized(this) {
                if (disposed || lifecycleAction == LIFECYCLE_PAUSED) {
                    return
                }
                lifecycleAction = LIFECYCLE_PAUSED
                lifecyclePaused = true
            }
            removeCallbacks(redraw)
            redrawPending = false
            state.cancelActivePointers(SystemClock.uptimeMillis())
        }

        override fun resumeLayer() {
            synchronized(this) {
                if (disposed || lifecycleAction == LIFECYCLE_RESUMED) {
                    return
                }
                lifecycleAction = LIFECYCLE_RESUMED
                lifecyclePaused = false
            }
            wake()
        }

        override fun dispose() {
            synchronized(this) {
                if (disposed) {
                    return
                }
                disposed = true
                lifecyclePaused = true
                lifecycleAction = LIFECYCLE_PAUSED
            }
            redrawPending = false
            removeCallbacks(redraw)
        }
    }
}