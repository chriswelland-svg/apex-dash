package com.apexdash.service

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.apexdash.ApexApp
import com.apexdash.data.AutoApps
import com.apexdash.data.InstalledApp
import com.apexdash.data.StripSize
import com.apexdash.ui.MainActivity
import com.apexdash.ui.screens.ApexStrip
import com.apexdash.ui.screens.STRIP_CLOSE
import com.apexdash.ui.theme.ApexOverlayTheme
import com.apexdash.ui.theme.Skins
import com.apexdash.ui.theme.overlayScale
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Opens the head unit's own Android Auto app, and keeps a small strip of Apex on top of it: your G and speed,
 * and the way back. It's opened just as its icon would open it, and nothing else is done to it. Main thread.
 */
class AutoStrip(private val app: ApexApp) {
    private val windows = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var shown: Window? = null
    /** Android Auto was just opened from Apex, so the strip goes up as Apex leaves the screen. */
    private var due = false

    /** Whether Android lets Apex show over other apps. */
    val allowed: Boolean get() = Settings.canDrawOverlays(app)

    /** Every app with an icon, the likely ones first. */
    fun apps(): List<InstalledApp> {
        val pm = app.packageManager
        val found = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map {
            InstalledApp(ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToString(), it.loadLabel(pm).toString())
        }
        return AutoApps.order(found, self = app.packageName)
    }

    /** Opens the chosen app. False if it isn't there any more. */
    fun open(): Boolean {
        val name = app.settings.value.autoApp.component?.let { ComponentName.unflattenFromString(it) } ?: return false
        return try {
            app.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            )
            due = true
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Opens Android's page for allowing the strip. False if this head unit hasn't got one. */
    fun askPermission(): Boolean = try {
        app.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }

    /** Apex has come back to the screen. */
    fun apexShown() {
        due = false
        hide()
    }

    /** Something else has the screen now. If that's Android Auto, opened from here, the strip goes on top. */
    fun apexHidden() {
        if (!due) return
        due = false
        if (shown != null || !allowed || app.settings.value.autoApp.strip == StripSize.OFF) return
        val w = Window()
        try {
            windows.addView(w, w.place)
            w.began()
            shown = w
        } catch (e: Exception) {
            // Not allowed after all. Android Auto is open either way.
            w.ended()
        }
    }

    fun hide() {
        val w = shown ?: return
        shown = null
        w.ended()
        try {
            windows.removeView(w)
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun backToApex() {
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    /**
     * The strip's own little window. Tap it for Apex, tap its cross to put it away until next time, or drag it
     * anywhere. Touches are handled here by their place on the screen, as the window moves under the finger.
     */
    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private inner class Window : FrameLayout(app), SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        private val screen = DisplayMetrics().also {
            @Suppress("DEPRECATION")
            windows.defaultDisplay.getRealMetrics(it)
        }
        private val slop = ViewConfiguration.get(app).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var fromX = 0
        private var fromY = 0
        private var dragging = false

        val place = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Keys and typing stay with the app underneath, and so do touches anywhere else.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }

        init {
            saved.performRestore(null)
            setViewTreeLifecycleOwner(this)
            setViewTreeSavedStateRegistryOwner(this)
            addView(ComposeView(app).apply {
                setContent {
                    val state by app.host.state.collectAsStateWithLifecycle()
                    val night by app.host.night.collectAsStateWithLifecycle()
                    val s by app.settings.state.collectAsStateWithLifecycle()
                    ApexOverlayTheme(night, Skins.of(s.skin), large = s.autoApp.strip == StripSize.LARGE) { ApexStrip(state, s.units, s.gHold) }
                }
            })
            // Its size isn't known until it's drawn, and where it goes depends on that: not seen until it's there.
            alpha = 0f
            addOnLayoutChangeListener(View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) post { settle() }
            })
        }

        fun began() {
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun ended() {
            registry.currentState = if (registry.currentState == Lifecycle.State.INITIALIZED) Lifecycle.State.INITIALIZED else Lifecycle.State.DESTROYED
        }

        private val roomX: Int get() = (screen.widthPixels - width).coerceAtLeast(0)
        private val roomY: Int get() = (screen.heightPixels - height).coerceAtLeast(0)

        private fun settle() {
            if (dragging) return
            val a = app.settings.value.autoApp
            moveTo((a.x * roomX).roundToInt(), (a.y * roomY).roundToInt())
            alpha = 1f
        }

        private fun moveTo(x: Int, y: Int) {
            place.x = x.coerceIn(0, roomX)
            place.y = y.coerceIn(0, roomY)
            if (isAttachedToWindow) windows.updateViewLayout(this, place)
        }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean = true

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    fromX = place.x
                    fromY = place.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && hypot(e.rawX - downX, e.rawY - downY) > slop * 2) dragging = true
                    if (dragging) moveTo(fromX + (e.rawX - downX).roundToInt(), fromY + (e.rawY - downY).roundToInt())
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        dragging = false
                        val x = if (roomX == 0) 0f else place.x.toFloat() / roomX
                        val y = if (roomY == 0) 0f else place.y.toFloat() / roomY
                        app.settings.update { it.copy(autoApp = it.autoApp.copy(x = x, y = y)) }
                    } else {
                        val a = app.settings.value.autoApp
                        val close = STRIP_CLOSE * overlayScale(resources.configuration, a.strip == StripSize.LARGE) * resources.displayMetrics.density
                        if (e.x > width - close) hide() else backToApex()
                    }
                }
                MotionEvent.ACTION_CANCEL -> dragging = false
            }
            return true
        }
    }
}
