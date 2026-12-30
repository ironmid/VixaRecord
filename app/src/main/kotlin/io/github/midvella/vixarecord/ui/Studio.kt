@file:Suppress("DEPRECATION")
package io.github.midvella.vixarecord.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.*
import android.widget.*
import android.window.*
import io.github.midvella.vixarecord.R
import io.github.midvella.vixarecord.capture.*
import io.github.midvella.vixarecord.storage.*
import java.util.concurrent.Executors

class Studio : Activity() {
    val preferences by lazy { Preferences(this) }
    var look = Look()
    lateinit var colors: Palette
    var timerText: TextView? = null
    var lastPlanKey: List<Any>? = null
    var lastPlan: io.github.midvella.vixarecord.domain.Encoding? = null
    private lateinit var root: FrameLayout
    private var scroll: ScrollView? = null
    private var navigation: LinearLayout? = null
    private var recolorTab: (() -> Unit)? = null
    var recolorSettings: (() -> Unit)? = null
    private var page = 0
    private var last = Status()
    private var back: Any? = null
    val chosen = linkedSetOf<Uri>()
    val io = Executors.newSingleThreadExecutor()
    var clips: List<Clip>? = null
    var loadFailed = false
    var firstClip = 0
    private var request = 0

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Preferences.localized(base))
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Live.status.phase == Phase.READY) QuietMode(this).restore()
        page = state?.getInt("page") ?: 0
        root = FrameLayout(this)
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { view, insets ->
                val padding = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(padding.left,padding.top,padding.right,padding.bottom)
                insets
            }
        }
        window.isNavigationBarContrastEnforced = false
        refresh()
        if (state == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (intent.action == "io.github.midvella.vixarecord.RECORD") {
            intent.action = null
            if (Live.status.phase == Phase.READY) startActivity(Intent(this, Consent::class.java))
            return
        }
        val uri = intent.data ?: return
        if (intent.action == DELETE && uri.authority == "media") {
            intent.data = null
            navigate(1)
            // Only expose files which the current install actually owns.
            io.execute {
                val owned = runCatching { Clips(this).list(Order.NEWEST).any { it.uri == uri } }.getOrDefault(false)
                runOnUiThread { if (owned && !isDestroyed) confirm(listOf(uri)) }
            }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putInt("page", page)
        super.onSaveInstanceState(out)
    }

    private val listener: (Status, Boolean) -> Unit = ::update
    private val armedListener = { if (page == 0) refresh() }

    override fun onStart() {
        super.onStart()
        Live.observers.add(listener)
        Overlay.armedChanged = armedListener
        update(Live.status)
        // The launcher may have been dismissed while the studio was in the background.
        armedListener()
        if (page == 1) load()
    }

    override fun onStop() {
        Live.observers.remove(listener)
        if (Overlay.armedChanged === armedListener) Overlay.armedChanged = null
        super.onStop()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    fun message(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()
    fun open(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { message(R.string.open_error) }
    }

    private fun update(state: Status, clipSaved: Boolean = false) {
        val changed = state.phase != last.phase || state.encoding != last.encoding
        last = state
        if (page == 0) {
            if (changed || state.phase == Phase.COUNTDOWN) refresh()
            else timerText?.text = duration(state.seconds)
        }
        if (page == 1 && (changed || clipSaved)) load()
    }

    fun load() {
        val ticket = ++request
        io.execute {
            val result = runCatching { Clips(this).list(preferences.sort) }
            runOnUiThread {
                if (ticket == request && !isDestroyed) {
                    loadFailed = result.isFailure
                    clips = result.getOrNull()
                    chosen.retainAll(clips.orEmpty().map { it.uri }.toSet())
                    if (page == 1) refresh()
                }
            }
        }
    }

    fun navigate(index: Int) {
        page = index
        chosen.clear()
        scroll = null
        refresh()
        if (page == 1) load()
    }

    // Used on API 29–32. Newer devices dispatch via installBack().
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() = goBack()

    private fun goBack() {
        when {
            chosen.isNotEmpty() -> { chosen.clear(); refresh() }
            page != 0 -> navigate(0)
            else -> super.onBackPressed()
        }
    }

    private fun installBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val dispatcher = onBackInvokedDispatcher
        (back as? OnBackInvokedCallback)?.let { dispatcher.unregisterOnBackInvokedCallback(it) }
        back = null
        if (page == 0) return
        val callback = if (Build.VERSION.SDK_INT >= 34 && look.predictive && chosen.isEmpty()) {
            object : OnBackAnimationCallback {
                private var previous: View? = null
                override fun onBackStarted(event: BackEvent) {
                    previous = frame(0)
                    root.addView(previous,0)
                }
                override fun onBackProgressed(event: BackEvent) {
                    val direction = if (event.swipeEdge == BackEvent.EDGE_LEFT) 1 else -1
                    root.getChildAt(root.childCount-1).translationX = root.width * event.progress * direction
                }
                override fun onBackCancelled() {
                    previous?.let { root.removeView(it) }
                    root.getChildAt(0)?.translationX = 0f
                }
                override fun onBackInvoked() = goBack()
            }
        } else OnBackInvokedCallback { goBack() }
        back = callback
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
    }

    fun refresh() {
        look = preferences.look
        colors = Palette(this,look)
        window.decorView.systemUiVisibility = if (colors.night) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        root.setBackgroundColor(colors.canvas)
        val offset = scroll?.scrollY ?: 0
        recolorSettings = null
        root.removeAllViews()
        root.addView(frame(page))
        // Restore the old position before the first draw, never on the following frame.
        if (offset > 0) scroll?.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, left: Int, top: Int, right: Int, bottom: Int,
                oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int) {
                v.removeOnLayoutChangeListener(this)
                v.scrollTo(0, offset)
            }
        })
        installBack()
    }

    private fun styleNavigation(bar: LinearLayout) {
        val gap = if (look.floating) dp(14) else 0
        bar.background = box(colors.card, if (look.floating) 32 else 0)
        bar.elevation = if (look.floating) dp(3).toFloat() else 0f
        bar.layoutParams = LinearLayout.LayoutParams(FULL,dp(76)).apply { setMargins(gap,0,gap,gap) }
    }

    fun updateSwitch(key: Option) {
        look = preferences.look
        when (key) {
            Option.FLOAT -> navigation?.let(::styleNavigation)
            Option.BACK -> installBack()
            Option.DYNAMIC -> {
                colors = Palette(this, look)
                recolorSettings?.invoke()
                recolorTab?.invoke()
            }
            else -> Unit
        }
    }

    private fun frame(index: Int) = stack().apply {
        background = box(colors.canvas, 0)
        val holder = FrameLayout(this@Studio)
        add(holder, FULL, 0, 1f)
        val content = if (index == 1) library() else ScrollView(this@Studio).apply {
            isVerticalScrollBarEnabled = false
            val panel = if (index == 0) console(Live.status) else settings()
            panel.setPadding(dp(20),dp(6),dp(20),dp(20))
            addView(panel)
            if (page == index) scroll = this
        }
        val width = minOf(resources.displayMetrics.widthPixels, dp(620))
        holder.addView(content, FrameLayout.LayoutParams(width,FULL,Gravity.CENTER_HORIZONTAL))
        val rail = stack(true).apply {
            val tabs = listOf(R.string.studio to Glyph.RECORD, R.string.library to Glyph.CLIPS,
                R.string.preferences to Glyph.OPTIONS)
            tabs.forEachIndexed { i, (title, symbol) ->
                val selected = index == i
                val tint = if (selected) colors.accent else colors.muted
                add(stack(center = true).apply {
                    isSelected = selected
                    val badge = stack(true,true).apply {
                        if (selected) background = box(colors.tint, 18)
                        add(icon(symbol,tint),dp(23),dp(23))
                    }
                    add(badge,dp(58),dp(32))
                    space(dp(4))
                    val caption = label(getString(title),12,tint,if (selected) 700 else 500,Gravity.CENTER)
                    add(caption)
                    if (selected && index == page) recolorTab = {
                        caption.setTextColor(colors.accent)
                        badge.background = box(colors.tint, 18)
                        badge.removeAllViews()
                        badge.add(icon(symbol, colors.accent), dp(23), dp(23))
                    }
                }.tap { navigate(i) },0,FULL,1f)
            }
        }
        if (index == page) navigation = rail
        styleNavigation(rail)
        addView(rail)
    }

    companion object { const val DELETE = "io.github.midvella.vixarecord.DELETE" }
}
