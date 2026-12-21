package com.huynh.floatlauncher

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private data class CloneApp(val label: String, val pkg: String, val activity: String)

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val selectedPkgs = linkedSetOf<String>()
    private var cloneApps: List<CloneApp> = emptyList()
    private var useCustomFrame = true

    private lateinit var statusText: TextView
    private lateinit var modeBtn: Button
    private lateinit var overlayBtn: Button
    private lateinit var shizukuBtn: Button
    private lateinit var listContainer: LinearLayout

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        toast(if (grantResult == PackageManager.PERMISSION_GRANTED) "Da cap quyen Shizuku!" else "Tu choi quyen Shizuku")
        refreshStatus()
    }
    private val binderListener = Shizuku.OnBinderReceivedListener { mainHandler.post { refreshStatus() } }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { mainHandler.post { refreshStatus() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        buildUi()
        refreshStatus()
        loadClones()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        executor.shutdown()
        super.onDestroy()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#090E14"))
            setPadding(dp(14), dp(18), dp(14), dp(14))
        }

        val title = TextView(this).apply {
            text = "HUYNH FLOAT v2"
            setTextColor(Color.parseColor("#22D3EE"))
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
        }
        val subtitle = TextView(this).apply {
            text = "Khung cua so noi rieng (Den + Cyan) | Root & Shizuku"
            setTextColor(Color.parseColor("#7DD3FC"))
            textSize = 12f
            setPadding(0, dp(2), 0, dp(10))
        }

        statusText = TextView(this).apply {
            text = "Dang kiem tra..."
            setTextColor(Color.parseColor("#E0F2FE"))
            textSize = 12f
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = cardBg("#0B1623", "#06B6D4")
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        overlayBtn = makeBtn("Cap Overlay", "#0891B2") { openOverlaySettings() }
        shizukuBtn = makeBtn("Cap Shizuku", "#1E293B") { requestShizuku() }
        row1.addView(overlayBtn, weightParams(dp(8)))
        row1.addView(shizukuBtn, weightParams())

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        modeBtn = makeBtn("Che do: Khung rieng", "#0E7490") {
            useCustomFrame = !useCustomFrame
            modeBtn.text = if (useCustomFrame) "Che do: Khung rieng" else "Che do: Freeform"
        }
        val freeformFlagBtn = makeBtn("Bat Freeform", "#1E293B") { enableFreeformFlags() }
        row2.addView(modeBtn, weightParams(dp(8)))
        row2.addView(freeformFlagBtn, weightParams())

        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(10))
        }
        val openAllBtn = makeBtn("Mo tat ca (Xep o)", "#06B6D4", textColor = "#041016") { openSelected() }
        val closeAllBtn = makeBtn("Dong khung", "#3F1D24") { closeAllCustom() }
        row3.addView(openAllBtn, weightParams(dp(8)))
        row3.addView(closeAllBtn, weightParams())

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(6))
        }
        headerRow.addView(TextView(this).apply {
            text = "DANH SACH CLONE"
            setTextColor(Color.parseColor("#67E8F9"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(makeBtn("Quet lai", "#162230") {
            refreshStatus()
            loadClones()
        }.apply {
            textSize = 11f
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32))
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listContainer)

        root.addView(title)
        root.addView(subtitle)
        root.addView(statusText)
        root.addView(row1)
        root.addView(row2)
        root.addView(row3)
        root.addView(headerRow)
        root.addView(scroll)

        setContentView(root)
    }

    private fun refreshStatus() {
        executor.execute {
            val rootOk = PrivilegedShell.hasRoot()
            val szAlive = PrivilegedShell.isShizukuAlive()
            val szOk = PrivilegedShell.hasShizukuPermission()
            val ovOk = canDrawOverlay()
            mainHandler.post {
                val r = if (rootOk) "Root: OK" else "Root: Khong"
                val s = when {
                    szOk -> "Shizuku: OK"
                    szAlive -> "Shizuku: Chua cap"
                    else -> "Shizuku: Tat"
                }
                val o = if (ovOk) "Overlay: OK" else "Overlay: Chua cap"
                statusText.text = "$r   |   $s   |   $o"
                overlayBtn.alpha = if (ovOk) 0.55f else 1f
                shizukuBtn.alpha = if (szAlive && !szOk) 1f else 0.55f
            }
        }
    }

    private fun canDrawOverlay(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    private fun openOverlaySettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    private fun requestShizuku() {
        if (!PrivilegedShell.isShizukuAlive()) {
            toast("Hay mo Shizuku va bam Start truoc!")
            return
        }
        if (PrivilegedShell.hasShizukuPermission()) {
            toast("Da co quyen Shizuku!")
        } else {
            Shizuku.requestPermission(2002)
        }
    }

    private fun loadClones() {
        executor.execute {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = packageManager.queryIntentActivities(intent, 0)
            val items = resolved.mapNotNull { ri ->
                val pkg = ri.activityInfo.packageName
                val lbl = ri.loadLabel(packageManager).toString()
                val match = pkg.startsWith("com.huynhrbl.") ||
                    pkg.startsWith("com.android.sys.") ||
                    pkg.contains("roblox", ignoreCase = true) ||
                    pkg.contains("codex", ignoreCase = true) ||
                    pkg.contains("delta", ignoreCase = true) ||
                    pkg.contains("arceus", ignoreCase = true) ||
                    lbl.contains("Clone by huynh", ignoreCase = true) ||
                    lbl.contains("Roblox", ignoreCase = true)
                if (match && pkg != packageName) CloneApp(lbl, pkg, ri.activityInfo.name) else null
            }.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }

            mainHandler.post {
                cloneApps = items
                selectedPkgs.retainAll(items.map { it.pkg }.toSet())
                if (selectedPkgs.isEmpty()) selectedPkgs.addAll(items.map { it.pkg })
                renderList()
            }
        }
    }

    private fun renderList() {
        listContainer.removeAllViews()
        if (cloneApps.isEmpty()) {
            listContainer.addView(TextView(this).apply {
                text = "Khong tim thay clone nao."
                setTextColor(Color.parseColor("#64748B"))
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(32), dp(16), dp(32))
            })
            return
        }

        cloneApps.forEachIndexed { idx, app ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(10), dp(9))
                background = cardBg("#0B1623", "#164E63")
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(7) }
            }

            val cb = CheckBox(this).apply {
                isChecked = selectedPkgs.contains(app.pkg)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedPkgs.add(app.pkg) else selectedPkgs.remove(app.pkg)
                }
            }

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(4)
                    marginEnd = dp(8)
                }
            }
            info.addView(TextView(this).apply {
                text = app.label
                setTextColor(Color.parseColor("#E0F2FE"))
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
            })
            info.addView(TextView(this).apply {
                text = app.pkg
                setTextColor(Color.parseColor("#38BDF8"))
                textSize = 10f
            })

            val openBtn = makeBtn("Mo khung", "#06B6D4", textColor = "#041016") {
                launchOne(app, idx)
            }.apply {
                textSize = 11f
                setPadding(dp(10), dp(5), dp(10), dp(5))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))
            }

            row.addView(cb)
            row.addView(info)
            row.addView(openBtn)
            listContainer.addView(row)
        }
    }

    private fun launchOne(app: CloneApp, idx: Int) {
        if (useCustomFrame) {
            if (!canDrawOverlay()) {
                toast("Hay bam 'Cap Overlay' truoc!")
                openOverlaySettings()
                return
            }
            val dm = resources.displayMetrics
            val cols = if (dm.widthPixels >= dm.heightPixels) 2 else 1
            val winW = ((dm.widthPixels - dp(24)) / cols).coerceAtLeast(dp(240))
            val winH = (dm.heightPixels * 0.45f).toInt().coerceAtLeast(dp(180))
            val col = idx % cols
            val row = idx / cols
            val x = dp(8) + col * (winW + dp(6))
            val y = dp(20) + (row % 2) * (winH + dp(6))

            val i = Intent(this, FloatingWindowService::class.java).apply {
                action = FloatingWindowService.ACTION_OPEN
                putExtra(FloatingWindowService.EXTRA_PKG, app.pkg)
                putExtra(FloatingWindowService.EXTRA_LABEL, app.label)
                putExtra(FloatingWindowService.EXTRA_ACTIVITY, app.activity)
                putExtra(FloatingWindowService.EXTRA_POS_X, x)
                putExtra(FloatingWindowService.EXTRA_POS_Y, y)
                putExtra(FloatingWindowService.EXTRA_W, winW)
                putExtra(FloatingWindowService.EXTRA_H, winH)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
        } else {
            executor.execute {
                val ok = PrivilegedShell.exec(
                    "am start --windowingMode 5 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${app.pkg}/${app.activity}"
                )
                mainHandler.post {
                    toast(if (ok) "Dang mo Freeform: ${app.label}" else "Chua co Root/Shizuku!")
                }
            }
        }
    }

    private fun openSelected() {
        val targets = cloneApps.filter { selectedPkgs.contains(it.pkg) }
        if (targets.isEmpty()) {
            toast("Hay tick it nhat 1 clone!")
            return
        }
        targets.forEachIndexed { idx, app ->
            mainHandler.postDelayed({ launchOne(app, idx) }, idx * 800L)
        }
    }

    private fun closeAllCustom() {
        val i = Intent(this, FloatingWindowService::class.java).apply {
            action = FloatingWindowService.ACTION_CLOSE_ALL
        }
        startService(i)
    }

    private fun enableFreeformFlags() {
        executor.execute {
            val ok = PrivilegedShell.exec(
                "settings put global enable_freeform_support 1; " +
                    "settings put global force_resizable_activities 1; " +
                    "settings put global enable_non_resizable_multi_window 1"
            )
            mainHandler.post {
                toast(if (ok) "Da bat Freeform! Reboot may 1 lan." else "Chua co quyen Root/Shizuku!")
            }
        }
    }

    private fun makeBtn(label: String, bgHex: String, textColor: String = "#FFFFFF", onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor(textColor))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            background = cardBg(bgHex, bgHex, radius = dp(9).toFloat())
            setOnClickListener { onClick() }
        }
    }

    private fun cardBg(fillHex: String, strokeHex: String, radius: Float = dp(11).toFloat()): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = radius
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun weightParams(endMargin: Int = 0): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = endMargin }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
