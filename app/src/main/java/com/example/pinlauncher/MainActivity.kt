package com.example.pinlauncher

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import java.security.MessageDigest

// ====== EDIT THIS: your apps, by the name shown under their icon (partial match is fine) ======
val ALLOWED_LABELS = listOf("Allen", "Knox Remote Support")
// ================================================================================================

class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private val prefs by lazy { getSharedPreferences("lock", MODE_PRIVATE) }
    private var entered = ""
    private var firstPin: String? = null

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = showLock()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#101418")) }
        setContentView(root)
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        enterLockTaskIfOwner()
        showLock()
    }

    // Pressing Home relaunches this activity -> back to the PIN screen
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        showLock()
    }

    override fun onDestroy() {
        unregisterReceiver(screenOff)
        super.onDestroy()
    }

    @Deprecated("Back is disabled")
    override fun onBackPressed() {}

    // ---------- helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun hash(s: String) = MessageDigest.getInstance("SHA-256")
        .digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    private fun allowedApps(): List<ResolveInfo> {
        val pm = packageManager
        val all = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        return ALLOWED_LABELS.mapNotNull { want ->
            all.firstOrNull {
                it.loadLabel(pm).toString().contains(want, ignoreCase = true) &&
                    it.activityInfo.packageName != packageName
            }
        }
    }

    // Only works after the one-time adb "set-device-owner" step (see README)
    private fun enterLockTaskIfOwner() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!dpm.isDeviceOwnerApp(packageName)) return
        val admin = ComponentName(this, AdminReceiver::class.java)
        val pkgs = allowedApps().map { it.activityInfo.packageName } + packageName
        dpm.setLockTaskPackages(admin, pkgs.toTypedArray())
        startLockTask()
    }

    // ---------- PIN screen ----------
    private fun showLock() {
        entered = ""
        firstPin = null
        drawPad()
    }

    private fun drawPad() {
        val saved = prefs.getString("pin", null)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        col.addView(TextView(this).apply {
            text = when {
                saved == null && firstPin == null -> "Create a PIN (4+ digits)"
                saved == null -> "Confirm your PIN"
                else -> "Enter PIN"
            }
            textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        })
        col.addView(TextView(this).apply {
            text = if (entered.isEmpty()) " " else "●".repeat(entered.length)
            textSize = 30f; setTextColor(Color.parseColor("#6CB6FF")); gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(16))
        })

        val keys = listOf("1","2","3","4","5","6","7","8","9","⌫","0","✓")
        val grid = GridLayout(this).apply { columnCount = 3 }
        keys.forEach { k ->
            grid.addView(Button(this).apply {
                text = k; textSize = 26f; setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#1F2933"))
                }
                layoutParams = GridLayout.LayoutParams().apply {
                    width = dp(88); height = dp(88); setMargins(dp(8), dp(8), dp(8), dp(8))
                }
                setOnClickListener {
                    when (k) {
                        "⌫" -> entered = entered.dropLast(1)
                        "✓" -> { submit(); return@setOnClickListener }
                        else -> if (entered.length < 8) entered += k
                    }
                    drawPad()
                }
            })
        }
        col.addView(grid)
        root.removeAllViews()
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    private fun submit() {
        val saved = prefs.getString("pin", null)
        if (saved == null) {
            if (entered.length < 4) { toast("At least 4 digits"); return }
            if (firstPin == null) { firstPin = entered; entered = ""; drawPad() }
            else if (firstPin == entered) {
                prefs.edit().putString("pin", hash(entered)).apply()
                entered = ""; showApps()
            } else { toast("PINs didn't match"); showLock() }
        } else if (hash(entered) == saved) {
            entered = ""; showApps()
        } else {
            toast("Wrong PIN"); entered = ""; drawPad()
        }
    }

    // ---------- unlocked screen: just the allowed apps ----------
    private fun showApps() {
        val pm = packageManager
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
        }
        val apps = allowedApps()
        if (apps.isEmpty()) toast("No matching apps found - check ALLOWED_LABELS")
        apps.forEach { ri ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(24), dp(24), dp(24), dp(24))
                addView(ImageView(context).apply {
                    setImageDrawable(ri.loadIcon(pm))
                    layoutParams = LinearLayout.LayoutParams(dp(88), dp(88))
                })
                addView(TextView(context).apply {
                    text = ri.loadLabel(pm); setTextColor(Color.WHITE)
                    textSize = 16f; gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, 0)
                })
                setOnClickListener {
                    pm.getLaunchIntentForPackage(ri.activityInfo.packageName)
                        ?.let { startActivity(it) }
                }
            }
            row.addView(tile)
        }
        col.addView(row)
        col.addView(Button(this).apply {
            text = "Lock"
            setOnClickListener { showLock() }
            // Long-press = admin escape: leaves lock-task mode and opens Settings
            setOnLongClickListener {
                try { stopLockTask() } catch (_: Exception) {}
                startActivity(Intent(Settings.ACTION_SETTINGS)); true
            }
        })
        root.removeAllViews()
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
    }
}
