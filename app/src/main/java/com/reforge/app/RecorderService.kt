package com.reforge.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class RecorderService : AccessibilityService() {
    companion object { @Volatile var instance: RecorderService? = null }

    private val h = Handler(Looper.getMainLooper())
    private var overlay: View? = null
    private var counter: TextView? = null
    private var lastHash = 0
    private var lastContentSnap = 0L
    private var screen = ""

    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onInterrupt() {}
    override fun onDestroy() { instance = null; hideOverlay(); super.onDestroy() }

    private fun short(c: CharSequence?) = c?.toString()?.substringAfterLast('.')
    private fun texts(n: AccessibilityNodeInfo?, depth: Int = 0): String {
        if (n == null || depth > 3) return ""
        val own = n.text?.toString() ?: ""
        if (own.isNotEmpty()) return own
        val sb = ArrayList<String>()
        for (i in 0 until minOf(n.childCount, 8)) texts(n.getChild(i), depth + 1).takeIf { it.isNotEmpty() }?.let { sb.add(it) }
        return sb.joinToString(" | ")
    }

    private fun add(s: Session, e: Evt) {
        s.events.add(e); Recorder.evtCount = s.events.size
        val line = "${e.type} ${e.id ?: e.text ?: e.desc ?: e.cls ?: ""}".take(80)
        Recorder.last.add(0, line); while (Recorder.last.size > 8) Recorder.last.removeAt(Recorder.last.size - 1)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null) return
        val s = Recorder.current ?: return
        val pkg = e.packageName?.toString() ?: return
        if (pkg != s.pkg) return
        val t = System.currentTimeMillis() - s.startedAt
        try {
            when (e.eventType) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    val cn = e.className?.toString() ?: ""
                    screen = cn
                    add(s, Evt(t, "SCREEN", cn, null, e.text.joinToString(" ").ifEmpty { null }, null, cn))
                    h.postDelayed({ snapshot(s) }, 600)
                }
                AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                    val n = e.source
                    val type = if (e.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) "CLICK" else "LONG_CLICK"
                    val txt = (if (n != null) texts(n) else e.text.joinToString(" ")).ifEmpty { null }
                    add(s, Evt(t, type, screen, n?.viewIdResourceName, txt, (n?.contentDescription ?: e.contentDescription)?.toString(), (n?.className ?: e.className)?.toString()))
                    h.postDelayed({ snapshot(s) }, 700)
                }
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                    val n = e.source
                    val v = if (e.isPassword || n?.isPassword == true) "•••" else e.text.joinToString("")
                    add(s, Evt(t, "INPUT", screen, n?.viewIdResourceName, v.take(120), n?.hintText?.toString(), e.className?.toString()))
                }
                AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                    val n = e.source
                    val last = s.events.lastOrNull()
                    if (!(last != null && last.type == "SCROLL" && last.id == n?.viewIdResourceName)) add(s, Evt(t, "SCROLL", screen, n?.viewIdResourceName, null, null, e.className?.toString()))
                }
                AccessibilityEvent.TYPE_VIEW_FOCUSED, AccessibilityEvent.TYPE_VIEW_SELECTED -> {
                    val n = e.source
                    add(s, Evt(t, if (e.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) "FOCUS" else "SELECT", screen, n?.viewIdResourceName, e.text.joinToString(" ").ifEmpty { null }, null, e.className?.toString()))
                }
                AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED ->
                    add(s, Evt(t, "TOAST_OR_NOTIFICATION", screen, null, e.text.joinToString(" ").ifEmpty { null }, null, e.className?.toString()))
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                    val now = System.currentTimeMillis()
                    if (now - lastContentSnap > 2000) { lastContentSnap = now; h.postDelayed({ snapshot(s) }, 400) }
                }
            }
        } catch (ex: Throwable) { }
    }

    private fun snapshot(s: Session) {
        if (Recorder.current !== s) return
        try {
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != s.pkg) return
            val lines = ArrayList<String>()
            fun walk(n: AccessibilityNodeInfo?, d: Int) {
                if (n == null || lines.size >= 400 || d > 30) return
                val r = Rect(); n.getBoundsInScreen(r)
                val fl = ArrayList<String>()
                if (n.isClickable) fl.add("click"); if (n.isEditable) fl.add("edit"); if (n.isCheckable) fl.add(if (n.isChecked) "checked" else "check")
                if (n.isScrollable) fl.add("scroll"); if (n.isPassword) fl.add("password"); if (n.isFocused) fl.add("focused")
                val sb = StringBuilder("  ".repeat(d)).append(short(n.className) ?: "View")
                n.viewIdResourceName?.let { sb.append(" #").append(it.substringAfter(":id/")) }
                n.text?.let { if (it.isNotEmpty() && !n.isPassword) sb.append(" \"").append(it.toString().take(80)).append("\"") }
                n.contentDescription?.let { if (it.isNotEmpty()) sb.append(" desc=\"").append(it.toString().take(60)).append("\"") }
                if (fl.isNotEmpty()) sb.append(" ").append(fl)
                sb.append(" [${r.left},${r.top},${r.right},${r.bottom}]")
                lines.add(sb.toString())
                for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
            }
            walk(root, 0)
            val hsh = lines.hashCode()
            if (hsh == lastHash) return
            lastHash = hsh
            s.snaps.add(Snap(System.currentTimeMillis() - s.startedAt, screen, lines))
            Recorder.snapCount = s.snaps.size
        } catch (ex: Throwable) { }
    }

    fun showOverlay() {
        if (overlay != null) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dp = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable().apply { setColor(0xF2000000.toInt()); cornerRadius = 40 * dp; setStroke((1 * dp).toInt(), 0xFFFF5C5C.toInt()) }
        }
        val tv = TextView(this).apply { setTextColor(0xFFFFFFFF.toInt()); textSize = 13f; text = "● REC  0" }
        val btn = TextView(this).apply {
            text = "STOP"; setTextColor(0xFF000000.toInt()); textSize = 12f
            setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt())
            background = GradientDrawable().apply { setColor(0xFFFF5C5C.toInt()); cornerRadius = 30 * dp }
            setOnClickListener { stopRecording() }
        }
        row.addView(tv)
        row.addView(btn, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (12 * dp).toInt() })
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = (12 * dp).toInt(); y = (90 * dp).toInt() }
        try { wm.addView(row, lp) } catch (e: Throwable) { return }
        overlay = row; counter = tv
        tick()
    }

    private fun tick() {
        if (overlay == null) return
        if (Recorder.current == null) { hideOverlay(); return }
        counter?.text = "● REC  ${Recorder.evtCount} ev · ${Recorder.snapCount} scr"
        h.postDelayed({ tick() }, 1000)
    }

    fun hideOverlay() {
        overlay?.let { try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } catch (e: Throwable) { } }
        overlay = null; counter = null
    }

    private fun stopRecording() {
        val s = Recorder.stop(this)
        hideOverlay()
        Toast.makeText(this, "Saved: ${s?.events?.size ?: 0} events, ${s?.snaps?.size ?: 0} screens", Toast.LENGTH_LONG).show()
        try {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (e: Throwable) { }
    }
}
