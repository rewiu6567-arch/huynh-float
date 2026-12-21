package com.huynh.floatlauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

class FloatingWindowService : Service() {

    companion object {
        const val ACTION_OPEN = "com.huynh.floatlauncher.OPEN"
        const val ACTION_CLOSE_ALL = "com.huynh.floatlauncher.CLOSE_ALL"
        const val EXTRA_LABEL = "label"
        const val EXTRA_PKG = "pkg"
        const val EXTRA_ACTIVITY = "activity"
        const val EXTRA_POS_X = "pos_x"
        const val EXTRA_POS_Y = "pos_y"
        const val EXTRA_W = "win_w"
        const val EXTRA_H = "win_h"
        private const val CH_ID = "huynh_float_ch"
        private const val NOTIF_ID = 77
    }

    private class WindowEntry(
        val pkg: String,
        val label: String,
        val activity: String,
        val container: LinearLayout,
        val bodyWrapper: FrameLayout,
        val bubblePill: TextView,
        val statsText: TextView,
        val params: WindowManager.LayoutParams,
        val bubbleParams: WindowManager.LayoutParams,
        var virtualDisplay: VirtualDisplay? = null,
        var surface: Surface? = null,
        var minimized: Boolean = false,
        var maximized: Boolean = false,
        var savedX: Int = 0,
        var savedY: Int = 0,
        var savedW: Int = 0,
        var savedH: Int = 0,
        var vdW: Int = 480,
        var vdH: Int = 270
    )

    private lateinit var wm: WindowManager
    private lateinit var displayManager: DisplayManager
    private val windows = linkedMapOf<String, WindowEntry>()
    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastCpuTotal = 0L
    private var lastCpuIdle = 0L
    private var cachedStats = "RAM -- | CPU --"

    private val statsRunnable = object : Runnable {
        override fun run() {
            executor.execute {
                val s = readStats()
                cachedStats = s
                mainHandler.post {
                    windows.values.forEach { it.statsText.text = s }
                }
            }
            mainHandler.postDelayed(this, 3000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        startForegroundNotif()
        mainHandler.post(statsRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CLOSE_ALL -> {
                closeAll()
                stopSelf()
            }
            ACTION_OPEN -> {
                val pkg = intent.getStringExtra(EXTRA_PKG) ?: return START_STICKY
                val label = intent.getStringExtra(EXTRA_LABEL) ?: pkg
                val activity = intent.getStringExtra(EXTRA_ACTIVITY) ?: ""
                val x = intent.getIntExtra(EXTRA_POS_X, dp(16))
                val y = intent.getIntExtra(EXTRA_POS_Y, dp(24))
                val w = intent.getIntExtra(EXTRA_W, dp(300))
                val h = intent.getIntExtra(EXTRA_H, dp(200))
                openWindow(pkg, label, activity, x, y, w, h)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(statsRunnable)
        closeAll()
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundNotif() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CH_ID, "HuynhFloat", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CH_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notif = builder
            .setContentTitle("HuynhFloat dang chay")
            .setContentText("Quan ly khung noi mau Den + Cyan")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .build()
        startForeground(NOTIF_ID, notif)
    }

    private fun openWindow(
        pkg: String,
        label: String,
        activity: String,
        x: Int,
        y: Int,
        w: Int,
        h: Int
    ) {
        if (windows.containsKey(pkg)) {
            val existing = windows[pkg]!!
            if (existing.minimized) restoreWindow(existing)
            return
        }

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val titleH = dp(30)
        val params = WindowManager.LayoutParams(
            w,
            h,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }

        val bubbleParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = dp(12)
            this.y = dp(48) + (windows.size * dp(42))
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#090E14"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(2), Color.parseColor("#06B6D4"))
            }
            clipToOutline = true
        }

        val titleBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B1623"))
            setPadding(dp(8), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, titleH)
        }

        val titleDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#22D3EE"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply {
                marginEnd = dp(6)
            }
        }

        val titleText = TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#E0F2FE"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val statsText = TextView(this).apply {
            text = cachedStats
            setTextColor(Color.parseColor("#22D3EE"))
            textSize = 9f
            setPadding(dp(5), dp(2), dp(5), dp(2))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#083344"))
                cornerRadius = dp(4).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(4) }
        }

        val minBtn = titleActionBtn("—", "#94A3B8")
        val maxBtn = titleActionBtn("□", "#38BDF8")
        val closeBtn = titleActionBtn("×", "#F87171")

        titleBar.addView(titleDot)
        titleBar.addView(titleText)
        titleBar.addView(statsText)
        titleBar.addView(minBtn)
        titleBar.addView(maxBtn)
        titleBar.addView(closeBtn)

        val divider = View(this).apply {
            setBackgroundColor(Color.parseColor("#06B6D4"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        }

        val bodyWrapper = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setBackgroundColor(Color.parseColor("#05090E"))
        }

        val textureView = TextureView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val hintText = TextView(this).apply {
            text = "Dang khoi tao khung $label..."
            setTextColor(Color.parseColor("#67E8F9"))
            textSize = 11f
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val resizeGrip = TextView(this).apply {
            text = "◢"
            setTextColor(Color.parseColor("#22D3EE"))
            textSize = 13f
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.BOTTOM or Gravity.END)
        }

        bodyWrapper.addView(textureView)
        bodyWrapper.addView(hintText)
        bodyWrapper.addView(resizeGrip)

        container.addView(titleBar)
        container.addView(divider)
        container.addView(bodyWrapper)

        val bubblePill = TextView(this).apply {
            text = "● $label"
            setTextColor(Color.parseColor("#E0F2FE"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0B1623"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#22D3EE"))
            }
            visibility = View.GONE
        }

        val entry = WindowEntry(
            pkg = pkg,
            label = label,
            activity = activity,
            container = container,
            bodyWrapper = bodyWrapper,
            bubblePill = bubblePill,
            statsText = statsText,
            params = params,
            bubbleParams = bubbleParams,
            vdW = w.coerceAtLeast(320),
            vdH = (h - titleH).coerceAtLeast(180)
        )

        titleBar.setOnTouchListener(object : View.OnTouchListener {
            var startX = 0
            var startY = 0
            var touchX = 0f
            var touchY = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                if (entry.maximized) return false
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = entry.params.x
                        startY = entry.params.y
                        touchX = e.rawX
                        touchY = e.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        entry.params.x = startX + (e.rawX - touchX).toInt()
                        entry.params.y = startY + (e.rawY - touchY).toInt()
                        try { wm.updateViewLayout(entry.container, entry.params) } catch (_: Throwable) {}
                        return true
                    }
                }
                return false
            }
        })

        resizeGrip.setOnTouchListener(object : View.OnTouchListener {
            var startW = 0
            var startH = 0
            var touchX = 0f
            var touchY = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startW = entry.params.width
                        startH = entry.params.height
                        touchX = e.rawX
                        touchY = e.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val nw = (startW + (e.rawX - touchX).toInt()).coerceAtLeast(dp(180))
                        val nh = (startH + (e.rawY - touchY).toInt()).coerceAtLeast(dp(130))
                        entry.params.width = nw
                        entry.params.height = nh
                        try { wm.updateViewLayout(entry.container, entry.params) } catch (_: Throwable) {}
                        return true
                    }
                }
                return false
            }
        })

        textureView.setOnTouchListener(object : View.OnTouchListener {
            var downX = 0f
            var downY = 0f
            var downTime = 0L
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                val vd = entry.virtualDisplay ?: return false
                val displayId = vd.display.displayId
                if (v.width <= 0 || v.height <= 0) return false
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.x
                        downY = e.y
                        downTime = System.currentTimeMillis()
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        val sx = (downX * entry.vdW / v.width).toInt().coerceIn(0, entry.vdW - 1)
                        val sy = (downY * entry.vdH / v.height).toInt().coerceIn(0, entry.vdH - 1)
                        val ex = (e.x * entry.vdW / v.width).toInt().coerceIn(0, entry.vdW - 1)
                        val ey = (e.y * entry.vdH / v.height).toInt().coerceIn(0, entry.vdH - 1)
                        val dur = (System.currentTimeMillis() - downTime).coerceIn(50, 1200)
                        executor.execute {
                            if (abs(ex - sx) < 12 && abs(ey - sy) < 12 && dur < 350) {
                                PrivilegedShell.exec("input -d $displayId tap $ex $ey")
                            } else {
                                PrivilegedShell.exec("input -d $displayId swipe $sx $sy $ex $ey $dur")
                            }
                        }
                        return true
                    }
                }
                return false
            }
        })

        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                val vdW = width.coerceAtLeast(320)
                val vdH = height.coerceAtLeast(180)
                entry.vdW = vdW
                entry.vdH = vdH
                st.setDefaultBufferSize(vdW, vdH)
                val surf = Surface(st)
                entry.surface = surf
                try {
                    val densityDpi = DisplayMetrics.DENSITY_MEDIUM
                    val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                    val vd = displayManager.createVirtualDisplay(
                        "HuynhVD_$pkg",
                        vdW,
                        vdH,
                        densityDpi,
                        surf,
                        flags
                    )
                    entry.virtualDisplay = vd
                    val displayId = vd.display.displayId
                    hintText.text = "Dang mo $label..."
                    executor.execute {
                        val comp = if (activity.isNotBlank()) "-n $pkg/$activity" else ""
                        val ok = PrivilegedShell.exec(
                            "am start --display $displayId -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $comp"
                        )
                        mainHandler.post {
                            if (ok) {
                                hintText.visibility = View.GONE
                            } else {
                                hintText.text = "ROM chan VirtualDisplay.\\nChuyen sang che do Freeform trong app."
                            }
                        }
                    }
                } catch (e: Throwable) {
                    hintText.text = "Loi VirtualDisplay: ${e.message}"
                }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                st.setDefaultBufferSize(width.coerceAtLeast(320), height.coerceAtLeast(180))
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                try { entry.virtualDisplay?.release() } catch (_: Throwable) {}
                entry.virtualDisplay = null
                try { entry.surface?.release() } catch (_: Throwable) {}
                entry.surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }

        minBtn.setOnClickListener { minimizeWindow(entry) }
        maxBtn.setOnClickListener { toggleMaximize(entry) }
        closeBtn.setOnClickListener { closeWindow(entry.pkg) }

        bubblePill.setOnTouchListener(object : View.OnTouchListener {
            var startX = 0
            var startY = 0
            var touchX = 0f
            var touchY = 0f
            var moved = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = entry.bubbleParams.x
                        startY = entry.bubbleParams.y
                        touchX = e.rawX
                        touchY = e.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - touchX).toInt()
                        val dy = (e.rawY - touchY).toInt()
                        if (abs(dx) > 8 || abs(dy) > 8) moved = true
                        entry.bubbleParams.x = startX + dx
                        entry.bubbleParams.y = startY + dy
                        try { wm.updateViewLayout(entry.bubblePill, entry.bubbleParams) } catch (_: Throwable) {}
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) restoreWindow(entry)
                        return true
                    }
                }
                return false
            }
        })

        try {
            wm.addView(container, params)
            wm.addView(bubblePill, bubbleParams)
            windows[pkg] = entry
        } catch (e: Throwable) {
            Toast.makeText(this, "Loi mo khung: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun minimizeWindow(entry: WindowEntry) {
        entry.minimized = true
        entry.container.visibility = View.GONE
        entry.bubblePill.visibility = View.VISIBLE
    }

    private fun restoreWindow(entry: WindowEntry) {
        entry.minimized = false
        entry.bubblePill.visibility = View.GONE
        entry.container.visibility = View.VISIBLE
    }

    private fun toggleMaximize(entry: WindowEntry) {
        val dm = resources.displayMetrics
        if (!entry.maximized) {
            entry.savedX = entry.params.x
            entry.savedY = entry.params.y
            entry.savedW = entry.params.width
            entry.savedH = entry.params.height
            entry.params.x = 0
            entry.params.y = 0
            entry.params.width = dm.widthPixels
            entry.params.height = dm.heightPixels
            entry.maximized = true
        } else {
            entry.params.x = entry.savedX
            entry.params.y = entry.savedY
            entry.params.width = entry.savedW
            entry.params.height = entry.savedH
            entry.maximized = false
        }
        try { wm.updateViewLayout(entry.container, entry.params) } catch (_: Throwable) {}
    }

    private fun closeWindow(pkg: String) {
        val entry = windows.remove(pkg) ?: return
        try { entry.virtualDisplay?.release() } catch (_: Throwable) {}
        try { entry.surface?.release() } catch (_: Throwable) {}
        try { wm.removeView(entry.container) } catch (_: Throwable) {}
        try { wm.removeView(entry.bubblePill) } catch (_: Throwable) {}
        if (windows.isEmpty()) stopSelf()
    }

    private fun closeAll() {
        val keys = windows.keys.toList()
        keys.forEach { closeWindow(it) }
    }

    private fun readStats(): String {
        val ramPct = try {
            var total = 0L
            var avail = 0L
            File("/proc/meminfo").forEachLine { line ->
                if (line.startsWith("MemTotal:")) total = line.replace(Regex("[^0-9]"), "").toLongOrNull() ?: 0L
                if (line.startsWith("MemAvailable:")) avail = line.replace(Regex("[^0-9]"), "").toLongOrNull() ?: 0L
            }
            if (total > 0) ((total - avail) * 100 / total).toInt() else -1
        } catch (_: Throwable) { -1 }

        val cpuPct = try {
            val raw = PrivilegedShell.execOutput("head -n1 /proc/stat")
            val parts = raw.trim().split(Regex("\\s+"))
            if (parts.size >= 5) {
                val u = parts[1].toLong()
                val n = parts[2].toLong()
                val s = parts[3].toLong()
                val idle = parts[4].toLong()
                val total = u + n + s + idle
                val dt = total - lastCpuTotal
                val di = idle - lastCpuIdle
                lastCpuTotal = total
                lastCpuIdle = idle
                if (dt > 0) ((dt - di) * 100 / dt).toInt().coerceIn(0, 100) else -1
            } else -1
        } catch (_: Throwable) { -1 }

        val r = if (ramPct >= 0) "${ramPct}%" else "--"
        val c = if (cpuPct >= 0) "${cpuPct}%" else "--"
        return "R $r | C $c"
    }

    private fun titleActionBtn(symbol: String, colorHex: String): TextView {
        return TextView(this).apply {
            text = symbol
            setTextColor(Color.parseColor(colorHex))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
