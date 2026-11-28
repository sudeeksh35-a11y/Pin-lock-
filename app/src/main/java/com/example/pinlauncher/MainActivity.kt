package com.example.pinlauncher

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.admin.DevicePolicyManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.*
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Apps shown on the home screen (name under the icon, partial match is fine)
val ALLOWED_LABELS = listOf("Allen", "Knox Remote Support")

class MainActivity : Activity() {

    private val prefs by lazy { getSharedPreferences("lock", MODE_PRIVATE) }
    private var torchOn = false
    private val ink = Color.parseColor("#222222")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterLockTaskIfOwner()
        build()
        if (prefs.getString("pin", null) == null) askNewPin("Create a PIN (4+ digits)") {}
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); build() }

    @Deprecated("Back is disabled")
    override fun onBackPressed() {}

    // ---------- helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
    private fun hash(s: String) = MessageDigest.getInstance("SHA-256")
        .digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun bg(color: Int, radius: Float = 0f, oval: Boolean = false) = GradientDrawable().apply {
        if (oval) shape = GradientDrawable.OVAL else cornerRadius = radius
        setColor(color)
    }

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

    private fun enterLockTaskIfOwner() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!dpm.isDeviceOwnerApp(packageName)) return
        val admin = ComponentName(this, AdminReceiver::class.java)
        val pkgs = allowedApps().map { it.activityInfo.packageName } + packageName
        dpm.setLockTaskPackages(admin, pkgs.toTypedArray())
        // keep Home button (returns to this screen) and status bar info; block recents/notifications
        dpm.setLockTaskFeatures(admin,
            DevicePolicyManager.LOCK_TASK_FEATURE_HOME or DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO)
        // make this app the permanent home screen
        val home = android.content.IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
        }
        dpm.addPersistentPreferredActivity(admin, home, ComponentName(this, MainActivity::class.java))
        startLockTask()
    }

    // Used by "Exit Kiosk": removes the lock completely, no factory reset needed
    private fun releaseDeviceOwner() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!dpm.isDeviceOwnerApp(packageName)) return
        try { stopLockTask() } catch (_: Exception) {}
        try {
            dpm.clearPackagePersistentPreferredActivities(
                ComponentName(this, AdminReceiver::class.java), packageName)
        } catch (_: Exception) {}
        dpm.clearDeviceOwnerApp(packageName)
    }

    // ---------- home screen (dark, clock top-left, icons left, (i) bottom-left) ----------
    private fun build() {
        val pm = packageManager
        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#16181B")) }

        root.addView(TextClock(this).apply {
            format24Hour = "HH:mm  EEE, d MMM"; format12Hour = "HH:mm  EEE, d MMM"
            textSize = 13f; setTextColor(Color.WHITE)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(dp(20), dp(16), 0, 0)
        })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val apps = allowedApps()
        if (apps.isEmpty()) toast("Apps not found - check ALLOWED_LABELS")
        apps.forEach { ri ->
            col.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, 0, 0, dp(20))
                addView(ImageView(context).apply { setImageDrawable(ri.loadIcon(pm)) },
                    LinearLayout.LayoutParams(dp(56), dp(56)))
                addView(TextView(context).apply {
                    text = ri.loadLabel(pm); textSize = 10f; setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0)
                })
                setOnClickListener {
                    pm.getLaunchIntentForPackage(ri.activityInfo.packageName)?.let { startActivity(it) }
                }
            }, LinearLayout.LayoutParams(dp(120), -2))
        }
        root.addView(col, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(dp(24), dp(80), 0, 0)
        })

        root.addView(TextView(this).apply {
            text = "i"; textSize = 18f; setTextColor(ink); gravity = Gravity.CENTER
            setTypeface(Typeface.SERIF, Typeface.BOLD_ITALIC)
            background = bg(Color.WHITE, oval = true)
            setOnClickListener { showKioskMenu() }
        }, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(20), 0, 0, dp(20))
        })
        setContentView(root)
    }

    // ---------- white rounded dialog ----------
    private fun divider() = View(this).apply {
        setBackgroundColor(Color.parseColor("#D8D8D8"))
        layoutParams = LinearLayout.LayoutParams(-1, dp(1))
    }

    private fun cardDialog(title: String, body: LinearLayout.(Dialog) -> Unit): Dialog {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg(Color.parseColor("#F6F6F6"), dp(28).toFloat())
            setPadding(dp(26), dp(22), dp(26), dp(12))
            addView(TextView(context).apply {
                text = title; textSize = 16f; setTextColor(ink); setPadding(0, 0, 0, dp(12))
            })
            addView(divider())
            body(d)
            addView(divider())
            addView(TextView(context).apply {
                text = "Done"; textSize = 16f; typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER; setTextColor(ink); setPadding(0, dp(16), 0, dp(8))
                setOnClickListener { d.dismiss() }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        d.setContentView(card)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.window?.setLayout(dp(340), ViewGroup.LayoutParams.WRAP_CONTENT)
        d.show()
        return d
    }

    private fun viewRow(label: String, click: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(15), 0, dp(15))
        addView(TextView(context).apply { text = label; textSize = 15f; setTextColor(ink) },
            LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(context).apply {
            text = "View"; textSize = 14f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#1A5FD0"))
        })
        setOnClickListener { click() }
    }

    private fun infoRow(label: String, value: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, dp(10))
        addView(TextView(context).apply { text = label; textSize = 15f; setTextColor(ink) })
        addView(TextView(context).apply {
            text = value; textSize = 13f; setTextColor(Color.parseColor("#777777"))
        })
    }

    private fun simple(title: String, msg: String) =
        AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show()

    private fun showKioskMenu() {
        val pi = packageManager.getPackageInfo(packageName, 0)
        val date = SimpleDateFormat("yyMMdd", Locale.US).format(Date(pi.firstInstallTime))
        cardDialog("Kiosk") {
            addView(viewRow("Settings") { showSettingsPanel() })
            addView(viewRow("Exit Kiosk") {
                checkPin {
                    releaseDeviceOwner()
                    startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
                }
            })
            addView(viewRow("Change PIN") { checkPin { askNewPin("New PIN (4+ digits)") {} } })
            addView(viewRow("Support") { simple("Support", "Please contact your ALLEN centre.") })
            addView(viewRow("Open source") {
                simple("Open source", "This app uses no third-party open-source libraries.")
            })
            addView(divider())
            addView(infoRow("Version", pi.versionName ?: ""))
            addView(infoRow("Installed date", date))
        }
    }

    // ---------- Settings panel (Wi-Fi, Bluetooth, Mobile data, Flash light, Auto-rotate, Display) ----------
    private fun settingRow(label: String, state: String?, click: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(10), 0, dp(10))
        addView(View(context).apply { background = bg(Color.parseColor("#1A5FD0"), oval = true) },
            LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(16) })
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = label; textSize = 15f; setTextColor(ink) })
            if (state != null) addView(TextView(context).apply {
                text = state; textSize = 12f; setTextColor(Color.parseColor("#1A5FD0"))
            })
        }
        addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(context).apply { text = "›"; textSize = 22f; setTextColor(Color.GRAY) })
        setOnClickListener { try { click() } catch (e: Exception) { toast("Not available on this tablet") } }
    }

    private fun showSettingsPanel() {
        val wifi = try {
            (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
        } catch (e: Exception) { false }
        val bt = try { BluetoothAdapter.getDefaultAdapter()?.isEnabled == true } catch (e: Exception) { false }
        val rot = Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1
        cardDialog("Settings") { d ->
            addView(settingRow("Wi-Fi", if (wifi) "On" else "Off") {
                if (Build.VERSION.SDK_INT >= 29)
                    startActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
                else startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            })
            addView(settingRow("Bluetooth", if (bt) "On" else "Off") {
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            })
            addView(settingRow("Mobile data", null) {
                startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            })
            addView(settingRow("Flash light", if (torchOn) "On" else "Off") {
                toggleTorch(); d.dismiss(); showSettingsPanel()
            })
            addView(settingRow("Auto-rotate", if (rot) "On" else "Off") {
                toggleRotate(); d.dismiss(); showSettingsPanel()
            })
            addView(settingRow("Display", null) {
                startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
            })
        }
    }

    private fun toggleTorch() {
        val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            cm.setTorchMode(cm.cameraIdList[0], !torchOn)
            torchOn = !torchOn
        } catch (e: Exception) { toast("No flash light on this tablet") }
    }

    private fun toggleRotate() {
        if (Settings.System.canWrite(this)) {
            val cur = Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1)
            Settings.System.putInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1 - cur)
        } else {
            toast("Allow 'Modify system settings' for this app, then try again")
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    // ---------- PIN ----------
    private fun askPin(title: String, ok: (String) -> Unit) {
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "PIN"
        }
        AlertDialog.Builder(this).setTitle(title).setView(et)
            .setPositiveButton("OK") { _, _ -> ok(et.text.toString()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun askNewPin(title: String, done: () -> Unit) {
        askPin(title) { p1 ->
            if (p1.length < 4) { toast("At least 4 digits"); askNewPin(title, done); return@askPin }
            askPin("Confirm PIN") { p2 ->
                if (p1 == p2) { prefs.edit().putString("pin", hash(p1)).apply(); toast("PIN saved"); done() }
                else { toast("PINs didn't match"); askNewPin(title, done) }
            }
        }
    }

    private fun checkPin(ok: () -> Unit) {
        if (prefs.getString("pin", null) == null) { askNewPin("Create a PIN (4+ digits)") {}; return }
        askPin("Enter PIN") {
            if (hash(it) == prefs.getString("pin", null)) ok() else toast("Wrong PIN")
        }
    }
}
