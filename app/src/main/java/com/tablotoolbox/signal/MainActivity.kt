package com.tablotoolbox.signal

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.arthenica.ffmpegkit.FFmpegKit
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private enum class Screen { LOGIN, CHANNELS, MONITOR, DUAL, DIAGNOSTICS }

    private lateinit var api: TabloApi
    private lateinit var worker: ExecutorService
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var statusText: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val tone = ToneEngine()
    private var screen = Screen.LOGIN
    private var loginInProgress = false
    private var channels: List<OtaChannel> = emptyList()
    private var activeChannel: OtaChannel? = null
    private var activeStream: TabloWatchStream? = null
    private var meter: ReceptionMeter? = null
    private var ffmpegSessionId: Long? = null
    private var testActive = false
    private var manualStop = false
    @Volatile private var testGeneration = 0L
    @Volatile private var pendingTune = false
    private var toneEnabled = true
    private var selectedChannelSlot = 0
    private var tunerSnapshot: TunerSnapshot? = null
    private var tunerSnapshotMessage = "Checking physical tuner status…"
    private var centralScoreText: TextView? = null
    private var centralMeterView: SignalMeterView? = null
    private var centralStateText: TextView? = null
    private var occupancyViews = mutableListOf<TextView>()
    private var centralToneButton: Button? = null
    private var nativeReportText: TextView? = null
    private var nativeReportRequested = false
    private val dualSlots = listOf(DualSlot(1), DualSlot(2))

    private var scoreText: TextView? = null
    private var stateText: TextView? = null
    private var detailText: TextView? = null
    private var meterBar: SignalMeterView? = null
    private var toneButton: Button? = null
    private var stopButton: Button? = null

    private class DualSlot(val index: Int) {
        val tone = ToneEngine()
        var channel: OtaChannel? = null
        var stream: TabloWatchStream? = null
        var meter: ReceptionMeter? = null
        var ffmpegSessionId: Long? = null
        var active = false
        var pending = false
        var generation = 0L
        var toneEnabled = true
        var latestReport: ReceptionReport? = null
        var occupancyView: TextView? = null
        var statusView: TextView? = null
        var channelView: TextView? = null
        var scoreView: TextView? = null
        var meterView: SignalMeterView? = null
        var detailView: TextView? = null
        var toneButton: Button? = null
        var stopButton: Button? = null
    }

    private val sampleTask = object : Runnable {
        override fun run() {
            if (screen == Screen.MONITOR) {
                val currentMeter = meter
                if (!testActive || currentMeter == null) return
                val report = currentMeter.sample()
                DiagnosticLogger.log(
                    "METER",
                    "SAMPLE",
                    "score=${report.score ?: "unknown"} state=${report.state} detail=${report.detail}"
                )
                updateMeter(report)
                handler.postDelayed(this, 1_000L)
            } else if (screen == Screen.DUAL || screen == Screen.CHANNELS || screen == Screen.DIAGNOSTICS) {
                var anyRunning = false
                dualSlots.forEach { slot ->
                    if (slot.active && slot.meter != null) {
                        anyRunning = true
                        val report = slot.meter!!.sample()
                        DiagnosticLogger.log(
                            "METER",
                            "DUAL_SAMPLE",
                            "slot=${slot.index} score=${report.score ?: "unknown"} " +
                                "state=${report.state} detail=${report.detail}"
                        )
                        updateDualMeter(slot, report)
                    }
                }
                updateCentralPictureQuality()
                if (anyRunning || dualSlots.any { it.pending }) handler.postDelayed(this, 1_000L)
            }
        }
    }

    private val tunerSnapshotTask = object : Runnable {
        override fun run() {
            if (screen == Screen.DUAL || screen == Screen.CHANNELS || screen == Screen.DIAGNOSTICS) {
                refreshTunerSnapshot()
                handler.postDelayed(this, 5_000L)
            }
        }
    }

    private fun requestNativeCodecReport() {
        refreshNativeCodecReport()
    }

    private fun refreshNativeCodecReport() {
        runOnUiThread {
            nativeReportText?.text = "Refreshing live native-library report…"
        }

        Thread({
            try {
                val report = NativeCodecDetector.writeReport(applicationContext)
                val contents = report.readText()

                DiagnosticLogger.log(
                    "NATIVE",
                    "LIVE_REPORT_REFRESHED",
                    report.absolutePath
                )

                runOnUiThread {
                    nativeReportText?.text = contents
                }
            } catch (e: Exception) {
                DiagnosticLogger.error("NATIVE", "LIVE_REPORT_FAILED", e)
                runOnUiThread {
                    nativeReportText?.text =
                        "REPORT GENERATION FAILED\n\n${e.javaClass.simpleName}: ${e.message}"
                }
            }
        }, "LiveNativeCodecReport").apply { isDaemon = true; start() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagnosticLogger.initialize(applicationContext)
        DiagnosticLogger.installCrashHandler()
        DiagnosticLogger.log(
            "APP",
            "ON_CREATE",
            "sdk=${android.os.Build.VERSION.SDK_INT} " +
                "abis=${android.os.Build.SUPPORTED_ABIS.joinToString(",")}"
        )
        window.statusBarColor = 0xff101722.toInt()
        window.navigationBarColor = 0xff101722.toInt()
        api = TabloApi(applicationContext)
        worker = Executors.newSingleThreadExecutor()
        createBaseLayout()

        val savedSession = api.session
        DiagnosticLogger.log(
            "APP",
            "SESSION_CHECK",
            "savedSessionPresent=${savedSession != null} cachedChannels=${channels.size}"
        )
        if (savedSession == null) {
            renderLogin()
        } else {
            channels = loadCachedChannels()
            renderDualScreen(if (channels.isEmpty()) "Checking the saved Tablo sign-in…" else "Connected session found. Preparing dashboard…")
            worker.execute {
                try {
                    api.validateConnection()
                    val age = System.currentTimeMillis() - cachedGuideTime()
                    if (age > GUIDE_REFRESH_MS || channels.isEmpty()) {
                        try {
                            val refreshed = refreshGuideOnWorker()
                            runOnUiThread {
                                channels = refreshed
                                if (screen == Screen.DUAL) renderDualScreen("Connected to ${api.session?.deviceName ?: "Tablo"}; guide refreshed.")
                            }
                        } catch (guideError: Exception) {
                            runOnUiThread {
                                if (screen == Screen.DUAL) renderDualScreen("Tablo is reachable. Guide update failed; keeping the saved list: ${friendlyError(guideError)}")
                            }
                        }
                    } else {
                        runOnUiThread {
                            if (screen == Screen.DUAL) renderDualScreen("Connected to ${api.session?.deviceName ?: "Tablo"}. Saved guide is current.")
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (screen == Screen.DUAL) renderDualScreen("Saved sign-in could not reach the Tablo: ${friendlyError(e)}")
                    }
                }
            }
        }
    }

    private fun createBaseLayout() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(10))
            setBackgroundColor(0xff0b1220.toInt())
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = roundedBackground(0xff172538.toInt(), 0xff334b68.toInt())
        }

        val titleColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val title = textView("TABLO SIGNAL TOOLBOX", 22f, 0xfff2f6fc.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
        }
        titleColumn.addView(title)
        titleColumn.addView(textView("DUAL-TUNER PICTURE INTEGRITY MONITOR", 10f, 0xff8fa8c5.toInt()))

        header.addView(titleColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(textView("2-TUNER SYSTEM", 12f, 0xff75b8ff.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })

        statusText = textView("Ready", 13f, 0xffb8c6d9.toInt()).apply {
            setPadding(dp(8), dp(9), dp(8), dp(7))
            gravity = Gravity.CENTER_VERTICAL
        }

        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, 0)
        }

        root.addView(header, matchWrap(dp(58)))
        root.addView(statusText, matchWrap(dp(38)))
        root.addView(body, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
    }

    private fun renderLogin(message: String = "Sign in with your Tablo account.") {
        DiagnosticLogger.log("UI", "SCREEN_LOGIN", message)
        screen = Screen.LOGIN
        loginInProgress = false
        body.removeAllViews()
        setStatus(message)

        val savedCredentials = CredentialStore.loadLoginCredentials(this)

        val email = EditText(this).apply {
            id = View.generateViewId()
            hint = "Tablo account email"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            imeOptions = EditorInfo.IME_ACTION_NEXT
            setSingleLine(true)
            setText(savedCredentials?.email.orEmpty())
            textSize = 18f
            setTextColor(0xfff2f6fc.toInt())
            setHintTextColor(0xff8190a3.toInt())
        }

        val password = EditText(this).apply {
            id = View.generateViewId()
            hint = "Tablo password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            imeOptions = EditorInfo.IME_ACTION_GO
            setSingleLine(true)
            setText(savedCredentials?.password.orEmpty())
            textSize = 18f
            setTextColor(0xfff2f6fc.toInt())
            setHintTextColor(0xff8190a3.toInt())
        }

        val signIn = makeButton("Sign in").apply {
            id = View.generateViewId()
            isEnabled = true
        }

        val remember = CheckBox(this).apply {
            id = View.generateViewId()
            text = "Remember my Tablo email and password on this ONN"
            textSize = 15f
            setTextColor(0xffd7e1ee.toInt())
            buttonTintList = android.content.res.ColorStateList.valueOf(0xff55b4ff.toInt())
            isFocusable = true
            isChecked = true
        }

        email.nextFocusDownId = password.id
        password.nextFocusDownId = signIn.id
        signIn.nextFocusUpId = password.id
        signIn.nextFocusDownId = remember.id
        remember.nextFocusUpId = signIn.id

        email.setOnEditorActionListener { _, actionId, event ->
            val enterPressed = event?.keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_DOWN

            if (actionId == EditorInfo.IME_ACTION_NEXT || enterPressed) {
                password.requestFocus()
                true
            } else {
                false
            }
        }

        password.setOnEditorActionListener { _, actionId, event ->
            val enterPressed = event?.keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_DOWN

            if (
                actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                enterPressed
            ) {
                signIn.performClick()
                true
            } else {
                false
            }
        }

        signIn.setOnClickListener {
            if (loginInProgress) return@setOnClickListener

            val address = email.text.toString().trim()
            val secret = password.text.toString()

            if (address.isBlank() || secret.isBlank()) {
                setStatus("Enter both your Tablo email and password.")
                if (address.isBlank()) email.requestFocus() else password.requestFocus()
                return@setOnClickListener
            }

            loginInProgress = true
            signIn.text = "Signing in…"
            signIn.isEnabled = true
            setStatus("Logging you in to Tablo…")

            val rememberCredentials = remember.isChecked

            worker.execute {
                try {
                    api.login(address, secret) { stage ->
                        runOnUiThread {
                            if (screen == Screen.LOGIN && !isFinishing) {
                                setStatus(stage)
                            }
                        }
                    }

                    var rememberWarning: String? = null
                    try {
                        if (rememberCredentials) {
                            CredentialStore.saveLoginCredentials(
                                applicationContext,
                                address,
                                secret
                            )
                        } else {
                            CredentialStore.clearLoginCredentials(applicationContext)
                        }
                    } catch (storageError: Exception) {
                        rememberWarning =
                            "The sign-in succeeded, but remembered credentials could not be saved: " +
                            friendlyError(storageError)
                    }

                    runOnUiThread {
                        if (screen == Screen.LOGIN && !isFinishing) {
                            setStatus("Signed in. Downloading the OTA channel guide…")
                        }
                    }

                    val loaded = refreshGuideOnWorker()

                    runOnUiThread {
                        loginInProgress = false
                        password.text.clear()
                        channels = loaded

                        val suffix = rememberWarning?.let { " $it" }.orEmpty()
                        renderDualScreen("Signed in. ${channels.size} OTA channels loaded.$suffix")
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        loginInProgress = false
                        signIn.text = "Sign in"
                        signIn.isEnabled = true

                        if (api.session != null) {
                            // Authentication succeeded; only the guide download failed.
                            channels = loadCachedChannels()
                            renderDualScreen("Signed in, but the channel guide could not be downloaded: " + friendlyError(e))
                        } else {
                            val message = when (e) {
                                is InvalidCredentialsException ->
                                    "Incorrect Tablo email or password. Check both and try again."
                                else ->
                                    "Could not sign in to Tablo: ${friendlyError(e)}"
                            }

                            setStatus(message)
                            password.requestFocus()
                        }
                    }
                }
            }
        }

        body.addView(email, matchWrap(dp(58)))
        body.addView(password, matchWrap(dp(58)))
        body.addView(signIn, wrap(dp(58)))
        body.addView(remember, matchWrap(dp(48)))

        val note = textView(
            "Remembered credentials are encrypted with Android Keystore on this ONN device. " +
            "Sign Out clears the saved credentials and session.",
            14f,
            0xff91a1b5.toInt()
        )
        note.setPadding(0, dp(12), 0, 0)
        body.addView(note)

        email.requestFocus()
    }

    private fun renderChannels(message: String) {
        DiagnosticLogger.log(
            "UI",
            "SCREEN_CHANNELS",
            "channelCount=${channels.size} message=$message"
        )
        screen = Screen.CHANNELS
        body.removeAllViews()
        setStatus(message)

        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val refresh = makeButton("Refresh guide")
        val signOut = makeButton("Sign out")
        refresh.setOnClickListener { refreshGuide() }
        signOut.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Sign out of Tablo?")
                .setMessage("The saved access tokens and cached channel list will be removed from this app.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Sign out") { _, _ ->
                    stopAllDual("Signed out.", refreshUi = false)
                    api.signOut()
                    channels = emptyList()
                    clearGuideCache()
                    renderLogin("Signed out.")
                }
                .show()
        }
        toolbar.addView(refresh, LinearLayout.LayoutParams(0, dp(54), 1f))
        toolbar.addView(signOut, LinearLayout.LayoutParams(0, dp(54), 1f))
        body.addView(toolbar)
        val targetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        dualSlots.forEachIndexed { index, slot ->
            val target = makeButton(if (selectedChannelSlot == index) "✓ TUNER ${slot.index}" else "TUNER ${slot.index}")
            target.textSize = 14f
            target.setOnClickListener {
                selectedChannelSlot = index
                renderChannels("Select a channel for Tuner ${slot.index}.")
            }
            targetRow.addView(target, LinearLayout.LayoutParams(0, dp(50), 1f).apply {
                if (index == 0) marginEnd = dp(6) else marginStart = dp(6)
            })
        }
        body.addView(targetRow, matchWrap(dp(50)))

        val heading = textView("OTA CHANNELS  ·  ASSIGN TO TUNER ${selectedChannelSlot + 1}", 16f, 0xffdfe9f6.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(15), 0, dp(8))
        }
        body.addView(heading)

        if (channels.isEmpty()) {
            body.addView(textView("No cached OTA channels are available yet. Use Refresh guide after connecting to Tablo.", 16f, 0xffbac8da.toInt()))
        } else {
            val scroll = ScrollView(this)
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            channels.forEach { channel ->
                val button = makeButton(channel.displayName + if (channel.network.isNotBlank()) "   ·   ${channel.network}" else "")
                button.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                button.setOnClickListener { beginDualMeasurement(dualSlots[selectedChannelSlot], channel); renderDualScreen("Tuning ${channel.displayName} on Tuner ${selectedChannelSlot + 1}…") }
                list.addView(button, matchWrap(dp(58)))
            }
            scroll.addView(list)
            body.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            list.getChildAt(0)?.requestFocus()
        }
        body.addView(textView("Choose a tuner above, then select a channel.", 13f, 0xff8292a7.toInt()).apply {
            setPadding(0, dp(8), 0, 0)
        })
        addBottomNavigation("CHANNELS")
        handler.removeCallbacks(tunerSnapshotTask)
        handler.postDelayed(tunerSnapshotTask, 5_000L)
    }

    private fun refreshGuide() {
        DiagnosticLogger.log("GUIDE", "REFRESH_REQUESTED")
        if (api.session == null) {
            DiagnosticLogger.warn("GUIDE", "REFRESH_SKIPPED", "No active Tablo session")
            return
        }
        setStatus("Refreshing OTA channel guide…")
        worker.execute {
            try {
                val loaded = refreshGuideOnWorker()
                runOnUiThread {
                    channels = loaded
                    renderChannels("Guide refreshed: ${channels.size} OTA channels.")
                }
            } catch (e: Exception) {
                DiagnosticLogger.error("GUIDE", "REFRESH_FAILED", e)
                runOnUiThread { setStatus("Guide refresh failed; keeping the saved list: ${friendlyError(e)}") }
            }
        }
    }

    private fun refreshGuideOnWorker(): List<OtaChannel> {
        val startedAt = System.nanoTime()
        DiagnosticLogger.log("GUIDE", "FETCH_START")
        val loaded = api.fetchOtaChannels()
        if (loaded.isEmpty()) {
            DiagnosticLogger.warn("GUIDE", "FETCH_EMPTY")
            throw ApiException(0, "Tablo returned an empty OTA channel list.")
        }
        saveCachedChannels(loaded)
        DiagnosticLogger.log(
            "GUIDE",
            "FETCH_COMPLETE",
            "channels=${loaded.size} durationMs=${(System.nanoTime() - startedAt) / 1_000_000}"
        )
        return loaded
    }

    private fun requestChannelTest(channel: OtaChannel) {
        DiagnosticLogger.log(
            "TUNER",
            "CHANNEL_SELECTED",
            "channel=${channel.displayName} identifier=${channel.identifier}"
        )
        // Match TabloView's "Try Anyway" path: make the watch request immediately.
        // Tablo itself is the authority on whether a physical tuner can be assigned.
        beginMeasurement(channel)
    }

    private fun beginMeasurement(channel: OtaChannel) {
        val generation = ++testGeneration
        pendingTune = true
        setStatus("Tuning ${channel.displayName}…")
        DiagnosticLogger.log("TUNER", "WATCH_REQUEST_QUEUED", "channel=${channel.displayName}")
        worker.execute {
            val watchStartedAt = System.nanoTime()
            try {
                DiagnosticLogger.log("TUNER", "WATCH_REQUEST_START", "channel=${channel.displayName}")
                val stream = api.startWatch(channel)
                DiagnosticLogger.log(
                    "TUNER",
                    "WATCH_SESSION_CREATED",
                    "channel=${channel.displayName} durationMs=${(System.nanoTime() - watchStartedAt) / 1_000_000} " +
                        "playlist=${DiagnosticLogger.safeEndpoint(stream.playlistUrl)} " +
                        "tokenPresent=${stream.token.isNotBlank()}"
                )
                if (generation != testGeneration) {
                    api.endWatch(stream.token)
                    return@execute
                }
                runOnUiThread {
                    if (generation != testGeneration || isFinishing || isDestroyed) {
                        Thread { api.endWatch(stream.token) }.start()
                        return@runOnUiThread
                    }
                    pendingTune = false
                    activeChannel = channel
                    activeStream = stream
                    meter = ReceptionMeter()
                    testActive = true
                    manualStop = false
                    renderMonitor()
                    launchFfmpeg(stream.playlistUrl)
                    handler.removeCallbacks(sampleTask)
                    handler.postDelayed(sampleTask, 1_000L)
                }
            } catch (e: Exception) {
                DiagnosticLogger.error("TUNER", "WATCH_REQUEST_FAILED", e)
                runOnUiThread {
                    if (generation == testGeneration) {
                        pendingTune = false
                        val reason = if (isTunerBusy(e)) "Both OTA tuners are busy. Please wait for one to be released." else friendlyError(e)
                        renderChannels("Couldn't tune ${channel.displayName}: $reason")
                    }
                }
            }
        }
    }

    private fun renderMonitor() {
        DiagnosticLogger.log(
            "UI",
            "SCREEN_MONITOR",
            "channel=${activeChannel?.displayName ?: "unknown"}"
        )
        screen = Screen.MONITOR
        body.removeAllViews()
        val channel = activeChannel
        setStatus("LIVE RECEPTION ANALYSIS  ·  FFmpeg picture-integrity measurement")

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(20))
            setBackgroundColor(0xff192434.toInt())
        }
        body.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        panel.addView(textView("${channel?.displayName ?: "CHANNEL"}", 26f, 0xfff2f6fc.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(16))
        })
        val meterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scoreText = textView("—%", 54f, 0xfff2f6fc.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(150)
        }
        meterBar = SignalMeterView(this).apply { setScore(null) }
        meterRow.addView(meterBar, LinearLayout.LayoutParams(0, dp(30), 1f).apply { marginEnd = dp(24) })
        meterRow.addView(scoreText)
        panel.addView(meterRow, matchWrap(dp(72)))
        stateText = textView("ACQUIRING SIGNAL", 20f, 0xfff3c95b.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(10), 0, dp(4))
        }
        panel.addView(stateText)
        detailText = textView("Waiting for FFmpeg to identify the incoming broadcast video…", 16f, 0xffb8c6d9.toInt()).apply {
            setPadding(0, dp(6), 0, dp(18))
        }
        panel.addView(detailText)
        panel.addView(textView("PICTURE INTEGRITY", 12f, 0xff8497ae.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(10), 0, dp(5))
        })
        panel.addView(textView("Red  ·  damaged frames        Yellow  ·  degraded        Green  ·  clean picture", 13f, 0xffaebdd0.toInt()))
        panel.addView(textView("This measures intact decoded picture frames—not raw RF strength, antenna voltage, or dBm.", 13f, 0xff8292a7.toInt()).apply {
            setPadding(0, dp(16), 0, dp(12))
        })

        toneButton = makeButton("TONE: ON")
        toneButton?.setOnClickListener {
            toneEnabled = !toneEnabled
            tone.setEnabled(toneEnabled)
            toneButton?.text = if (toneEnabled) "TONE: ON" else "TONE: OFF"
        }
        stopButton = makeButton("STOP TEST  ·  RELEASE TUNER")
        stopButton?.setOnClickListener { stopTest(returnToChannels = true) }
        panel.addView(toneButton, matchWrap(dp(54)))
        panel.addView(stopButton, matchWrap(dp(58)))
        body.addView(textView("BACK stops the measurement and asks Tablo to release the tuner.", 13f, 0xff8292a7.toInt()).apply {
            setPadding(0, dp(10), 0, 0)
        })
        scoreText?.requestFocus()
        tone.start()
    }

    private fun renderDualScreen(message: String) {
        DiagnosticLogger.log("UI", "SCREEN_DASHBOARD", message)
        screen = Screen.DUAL
        body.removeAllViews()
        occupancyViews.clear()
        setStatus(message)

        val occupancy = textView(tunerSnapshotMessage, 12f, 0xffaebdd0.toInt()).apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(2), dp(4), dp(5))
        }
        body.addView(occupancy, matchWrap(dp(30)))
        occupancyViews.add(occupancy)

        val columns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        body.addView(columns, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        dualSlots.forEachIndexed { index, slot ->
            val accent = if (index == 0) 0xff268bff.toInt() else 0xffad83ff.toInt()
            val panelFill = if (index == 0) 0xff122b47.toInt() else 0xff251d3d.toInt()
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(12), dp(14), dp(12), dp(12))
                background = roundedBackground(panelFill, accent)
            }

            columns.addView(panel, LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
            ).apply {
                if (index == 0) marginEnd = dp(8) else marginStart = dp(8)
            })

            panel.addView(textView("TUNER ${slot.index}", 20f, accent).apply {
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            })
            slot.statusView = textView("READY · SELECT A CHANNEL", 12f, 0xffc4d2e4.toInt()).apply {
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dp(5), 0, dp(8))
            }
            panel.addView(slot.statusView)

            panel.addView(textView("TABLO TUNER STATUS", 10f, 0xff8fa8c5.toInt()).apply {
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
            })
            slot.occupancyView = textView("CHECKING…", 12f, 0xffb8c6d9.toInt()).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, dp(8))
            }
            panel.addView(slot.occupancyView)

            panel.addView(textView("SELECTED CHANNEL", 10f, 0xff8fa8c5.toInt()).apply {
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
            })
            slot.channelView = textView("No channel selected", 17f, 0xfff2f6fc.toInt()).apply {
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dp(5), 0, dp(10))
            }
            panel.addView(slot.channelView)

            panel.addView(textView("PICTURE QUALITY", 11f, 0xffaebdd0.toInt()).apply {
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
            })

            slot.scoreView = textView("—%", 42f, 0xfff2f6fc.toInt()).apply {
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            panel.addView(slot.scoreView, matchWrap(dp(58)))

            slot.meterView = SignalMeterView(this).apply { setScore(null) }
            panel.addView(slot.meterView, matchWrap(dp(24)))

            slot.detailView = textView(
                "Choose a channel to begin measuring.",
                12f,
                0xffb9c8dc.toInt()
            ).apply {
                gravity = Gravity.CENTER
                minLines = 2
                setPadding(dp(3), dp(8), dp(3), dp(8))
            }
            panel.addView(slot.detailView, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ))

            slot.statusView?.text = when {
                slot.pending -> "TUNING…"
                slot.active -> "MONITORING LIVE"
                else -> "READY · SELECT A CHANNEL"
            }
            slot.channelView?.text = slot.channel?.displayName ?: "No channel selected"

            val currentScore = slot.latestReport?.score
            slot.scoreView?.text = if (currentScore == null) "—%" else "$currentScore%"
            slot.scoreView?.setTextColor(scoreColor(currentScore))
            slot.meterView?.setScore(currentScore)
            slot.detailView?.text = slot.latestReport?.detail
                ?: "Choose a channel to begin measuring."

            slot.stopButton = makeButton("STOP TUNER ${slot.index}").apply {
                textSize = 12f
                isEnabled = slot.active || slot.pending
                setOnClickListener { stopDualSlot(slot, "Stopped by user.") }
            }
            panel.addView(slot.stopButton, matchWrap(dp(44)))

            val choose = makeButton("CHOOSE CHANNEL").apply {
                textSize = 12f
                setOnClickListener {
                    selectedChannelSlot = index
                    renderChannels("Choose a channel for Tuner ${slot.index}.")
                }
            }
            panel.addView(choose, matchWrap(dp(44)))
        }

        val central = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = roundedBackground(0xff172538.toInt(), 0xff557da8.toInt())
        }
        columns.addView(central, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1.2f
        ).apply {
            marginStart = dp(8)
            marginEnd = dp(8)
        })

        central.addView(textView("LIVE PICTURE", 13f, 0xffa9c7e8.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        central.addView(textView("QUALITY", 13f, 0xffa9c7e8.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })

        centralScoreText = textView("—%", 64f, 0xfff2f6fc.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        central.addView(centralScoreText, matchWrap(dp(88)))

        centralMeterView = SignalMeterView(this).apply { setScore(null) }
        central.addView(centralMeterView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(30)
        ))

        centralStateText = textView("WAITING FOR PICTURE", 12f, 0xffaebdd0.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(8))
        }
        central.addView(centralStateText)

        central.addView(textView(
            "Follows the lowest valid score from either active tuner.",
            11f,
            0xff9fb1c8.toInt()
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(6), dp(4), dp(12))
        })

        central.addView(textView("AUDIO FEEDBACK", 11f, 0xffa9c7e8.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })

        centralToneButton = makeButton(
            if (toneEnabled) "TONE: ON" else "TONE: OFF"
        ).apply {
            textSize = 13f
            setOnClickListener {
                toneEnabled = !toneEnabled
                tone.setEnabled(toneEnabled)
                text = if (toneEnabled) "TONE: ON" else "TONE: OFF"
            }
        }
        central.addView(centralToneButton, matchWrap(dp(48)))

        body.addView(textView(
            "Decoded picture integrity · Green = clean · Yellow = degraded · Red = damaged",
            11f,
            0xff8292a7.toInt()
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(3))
        })

        addBottomNavigation("DASHBOARD")
        updateCentralPictureQuality()
        refreshTunerSnapshot()
        handler.removeCallbacks(tunerSnapshotTask)
        handler.postDelayed(tunerSnapshotTask, 5_000L)
        tone.start()
    }

    private fun addBottomNavigation(selected: String) {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, 0)
        }

        val items = listOf(
            "HOME",
            "SIGNAL INFO",
            "FAVORITES",
            "GUIDE",
            "SETTINGS",
            "ABOUT"
        )

        val current = when (selected) {
            "DASHBOARD" -> "HOME"
            "DIAGNOSTICS" -> "SIGNAL INFO"
            "CHANNELS" -> "GUIDE"
            else -> selected
        }

        items.forEach { item ->
            val button = makeButton(item)
            button.textSize = 10f
            button.isAllCaps = false
            button.text = item
            button.setTextColor(
                if (item == current) 0xff75b8ff.toInt()
                else 0xffdce6f3.toInt()
            )
            button.background = roundedBackground(
                if (item == current) 0xff203b59.toInt() else 0xff172538.toInt(),
                if (item == current) 0xff4b9ce8.toInt() else 0xff334b68.toInt()
            )

            button.setOnClickListener {
                when (item) {
                    "HOME" -> renderDualScreen("Dashboard")
                    "SIGNAL INFO" -> renderDiagnostics()
                    "GUIDE" -> renderChannels("Choose a tuner, then select a channel.")
                    else -> android.widget.Toast.makeText(
                        this,
                        "$item is planned for a future update.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }

            nav.addView(button, LinearLayout.LayoutParams(
                0, dp(46), 1f
            ).apply {
                if (item != items.first()) marginStart = dp(4)
                if (item != items.last()) marginEnd = dp(4)
            })
        }

        body.addView(nav)
    }

    private fun updateCentralPictureQuality() {
        val activeReports: List<Pair<DualSlot, Int>> = dualSlots.mapNotNull { slot: DualSlot ->
            if (!slot.active) null else slot.latestReport?.score?.let { score: Int -> slot to score }
        }
        val worst = activeReports.minByOrNull { it.second }
        val score = worst?.second
        centralScoreText?.text = if (score == null) "—%" else "$score%"
        centralScoreText?.setTextColor(scoreColor(score))
        centralMeterView?.setScore(score)
        centralStateText?.text = when {
            activeReports.isEmpty() -> "WAITING FOR PICTURE"
            else -> "LOWEST ACTIVE TUNER · ${worst!!.first.index}"
        }
        centralStateText?.setTextColor(scoreColor(score))
        tone.update(if (score == null) ReceptionReport(null, "starting", "Waiting for active tuner measurement") else
            ReceptionReport(score, "measuring", "Lowest valid active tuner score"))
    }

    private fun refreshTunerSnapshot() {
        if (api.session == null || screen == Screen.LOGIN) return
        worker.execute {
            try {
                val snapshot = api.getTunerSnapshot()
                runOnUiThread {
                    tunerSnapshot = snapshot
                    tunerSnapshotMessage = "TABLO TUNERS  ·  ${snapshot.busy} IN USE  ·  ${snapshot.free} AVAILABLE  ·  ${snapshot.recording} RECORDING"
                    updateTunerOccupancyViews()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tunerSnapshotMessage = "TABLO TUNER STATUS UNAVAILABLE"
                    updateTunerOccupancyViews()
                    DiagnosticLogger.warn("TUNER", "SNAPSHOT_UI_FAILED", throwable = e)
                }
            }
        }
    }

    private fun updateTunerOccupancyViews() {
        occupancyViews.forEach { it.text = tunerSnapshotMessage }
        dualSlots.forEach { slot ->
            val physical = tunerSnapshot?.slots?.firstOrNull { it.index == slot.index }
            slot.occupancyView?.text = when {
                physical == null -> "TABLO STATUS UNKNOWN"
                physical.recording -> "TABLO: RECORDING"
                physical.inUse -> "TABLO: IN USE"
                else -> "TABLO: AVAILABLE"
            }
        }
    }

    private fun renderDiagnostics() {
        screen = Screen.DIAGNOSTICS
        body.removeAllViews()
        setStatus("Runtime native-library diagnostics")
        body.addView(textView("FFmpeg / NEON RUNTIME REPORT", 18f, 0xfff2f6fc.toInt()).apply {
            typeface = Typeface.DEFAULT_BOLD
        })
        nativeReportText = textView("The report is generated after FFmpeg starts. Start a channel measurement, then return here.", 13f, 0xffb8c6d9.toInt())
        val scroll = ScrollView(this)
        scroll.addView(nativeReportText)
        body.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val reload = makeButton("REFRESH REPORT")
        reload.setOnClickListener { refreshNativeCodecReport() }
        body.addView(reload, matchWrap(dp(46)))
        addBottomNavigation("DIAGNOSTICS")
        handler.removeCallbacks(tunerSnapshotTask)
        handler.postDelayed(tunerSnapshotTask, 5_000L)
        refreshNativeCodecReport()
    }

    private fun loadNativeReportText() {
        val file = java.io.File(filesDir, "diagnostics/native-codec-report.txt")
        nativeReportText?.text = if (file.exists()) file.readText() else
            "No runtime report exists yet. Start a channel measurement from the dashboard, wait a few seconds, then refresh."
    }

    private fun beginDualMeasurement(slot: DualSlot, channel: OtaChannel) {
        stopDualSlot(slot, null, refreshUi = false)
        val generation = ++slot.generation
        slot.pending = true
        slot.channel = channel
        slot.statusView?.text = "TUNING  ·  ${channel.displayName}"
        slot.channelView?.text = channel.displayName
        slot.detailView?.text = "Requesting a Tablo live session…"
        slot.scoreView?.text = "—%"
        slot.meterView?.setScore(null)
        slot.stopButton?.isEnabled = true
        setStatus("Tuning ${channel.displayName} on tuner ${slot.index}…")
        DiagnosticLogger.log(
            "TUNER",
            "DUAL_WATCH_REQUEST_START",
            "slot=${slot.index} channel=${channel.displayName}"
        )
        worker.execute {
            val watchStartedAt = System.nanoTime()
            try {
                val stream = api.startWatch(channel)
                DiagnosticLogger.log(
                    "TUNER",
                    "DUAL_WATCH_SESSION_CREATED",
                    "slot=${slot.index} channel=${channel.displayName} " +
                        "durationMs=${(System.nanoTime() - watchStartedAt) / 1_000_000} " +
                        "playlist=${DiagnosticLogger.safeEndpoint(stream.playlistUrl)}"
                )
                if (generation != slot.generation) {
                    api.endWatch(stream.token)
                    return@execute
                }
                runOnUiThread {
                    if (generation != slot.generation || isFinishing || isDestroyed) {
                        Thread { api.endWatch(stream.token) }.start()
                        return@runOnUiThread
                    }
                    slot.pending = false
                    slot.stream = stream
                    slot.meter = ReceptionMeter()
                    slot.active = true
                    slot.statusView?.text = "MONITORING LIVE"
                    slot.detailView?.text = "Waiting for incoming video frames…"
                    slot.stopButton?.isEnabled = true
                    launchDualFfmpeg(slot)
                    handler.removeCallbacks(sampleTask)
                    handler.postDelayed(sampleTask, 1_000L)
                }
            } catch (e: Exception) {
                DiagnosticLogger.error("TUNER", "DUAL_WATCH_REQUEST_FAILED", e)
                runOnUiThread {
                    if (generation == slot.generation) {
                        slot.pending = false
                        slot.active = false
                        val reason = if (isTunerBusy(e)) {
                            "TABLO SAYS BOTH TUNERS ARE BUSY. Wait for a tuner to be released."
                        } else "Couldn't tune: ${friendlyError(e)}"
                        slot.statusView?.text = "UNAVAILABLE"
                        slot.detailView?.text = reason
                        slot.stopButton?.isEnabled = false
                        setStatus("Tuner ${slot.index}: $reason")
                    }
                }
            }
        }
    }

    private fun launchDualFfmpeg(slot: DualSlot) {
        val generation = slot.generation
        val stream = slot.stream ?: run {
            DiagnosticLogger.warn("FFMPEG", "DUAL_START_SKIPPED", "slot=${slot.index} stream missing")
            return
        }

        val safeUrl = stream.playlistUrl.replace("'", "'\\''")
        val command = "-hide_banner -loglevel verbose -stats -stats_period 1 " +
            "-protocol_whitelist file,http,https,tcp,tls,crypto -fflags +discardcorrupt " +
            "-i '$safeUrl' -map 0:v:0 -an -sn -dn -f null -"

        DiagnosticLogger.log(
            "FFMPEG",
            "DUAL_START_REQUEST",
            "slot=${slot.index} channel=${slot.channel?.displayName} " +
                "input=${DiagnosticLogger.safeEndpoint(stream.playlistUrl)} " +
                "logLevel=verbose"
        )

        try {
            val session = FFmpegKit.executeAsync(
                command,
                { completed ->
                    DiagnosticLogger.log(
                        "FFMPEG",
                        "DUAL_SESSION_COMPLETED",
                        "slot=${slot.index} sessionId=${completed.sessionId} " +
                            "returnCode=${completed.returnCode?.value} " +
                            "failure=${completed.failStackTrace?.take(700).orEmpty()}"
                    )
                    runOnUiThread {
                        if (generation == slot.generation && slot.active) {
                            val detail = completed.failStackTrace
                                ?: "FFmpeg ended (code ${completed.returnCode?.value})."
                            stopDualSlot(slot, "Tuner ${slot.index} stopped: ${detail.take(180)}")
                        }
                    }
                },
                { ffmpegLog ->
                    val message = ffmpegLog.message.orEmpty()
                    DiagnosticLogger.log("FFMPEG", "DUAL_OUTPUT", "slot=${slot.index} $message")
                    slot.meter?.onLog(message)
                },
                null
            )

            slot.ffmpegSessionId = session.sessionId
            DiagnosticLogger.log(
                "FFMPEG",
                "DUAL_SESSION_STARTED",
                "slot=${slot.index} sessionId=${session.sessionId}"
            )
            requestNativeCodecReport()
        } catch (e: Exception) {
            DiagnosticLogger.error("FFMPEG", "DUAL_START_FAILED", e)
            stopDualSlot(slot, "Tuner ${slot.index}: couldn't start FFmpeg: ${friendlyError(e)}")
        }
    }

    private fun updateDualMeter(slot: DualSlot, report: ReceptionReport) {
        slot.latestReport = report
        if (screen == Screen.DUAL) {
            val score = report.score
            slot.scoreView?.text = if (score == null) "—%" else "$score%"
            slot.scoreView?.setTextColor(scoreColor(score))
            slot.meterView?.setScore(score)
            slot.statusView?.text = report.state.replace('_', ' ').uppercase()
            slot.statusView?.setTextColor(scoreColor(score))
            slot.detailView?.text = report.detail
        }
        updateCentralPictureQuality()
    }

    private fun stopDualSlot(slot: DualSlot, message: String?, refreshUi: Boolean = true) {
        DiagnosticLogger.log(
            "TUNER",
            "DUAL_SLOT_STOP",
            "slot=${slot.index} active=${slot.active} pending=${slot.pending} " +
                "hadStream=${slot.stream != null} hadFfmpeg=${slot.ffmpegSessionId != null} message=${message.orEmpty()}"
        )
        slot.generation++
        slot.pending = false
        slot.active = false
        slot.tone.stop()
        val ffmpegId = slot.ffmpegSessionId
        slot.ffmpegSessionId = null
        if (ffmpegId != null) {
            try { FFmpegKit.cancel(ffmpegId) } catch (_: Exception) { }
        }
        val stream = slot.stream
        slot.stream = null
        slot.meter = null
        slot.channel = null
        slot.latestReport = null
        if (stream != null) worker.execute { api.endWatch(stream.token) }
        updateCentralPictureQuality()
        if (refreshUi && screen == Screen.DUAL) {
            slot.statusView?.text = if (message == null) "READY  ·  SELECT A CHANNEL" else "STOPPED"
            slot.channelView?.text = "No channel selected"
            slot.scoreView?.text = "—%"
            slot.scoreView?.setTextColor(0xfff2f6fc.toInt())
            slot.meterView?.setScore(null)
            slot.detailView?.text = message ?: "Choose a channel below to start measuring."
            slot.stopButton?.isEnabled = false
            if (message != null) setStatus(message)
        }
    }

    private fun stopAllDual(message: String? = null, refreshUi: Boolean = false) {
        dualSlots.forEach { stopDualSlot(it, message, refreshUi = refreshUi) }
        handler.removeCallbacks(sampleTask)
        tone.stop()
    }

    private fun isTunerBusy(error: Throwable): Boolean {
        if (error is ApiException && error.statusCode in setOf(409, 423, 503)) return true
        val message = error.message.orEmpty().lowercase()
        return listOf("no tuner", "tuner busy", "tuners busy", "tuner unavailable", "all tuners").any { it in message }
    }

    private fun launchFfmpeg(playlistUrl: String) {
        val generation = testGeneration
        val safeUrl = playlistUrl.replace("'", "'\\''")
        val command = "-hide_banner -loglevel verbose -stats -stats_period 1 " +
            "-protocol_whitelist file,http,https,tcp,tls,crypto -fflags +discardcorrupt " +
            "-i '$safeUrl' -map 0:v:0 -an -sn -dn -f null -"

        DiagnosticLogger.log(
            "FFMPEG",
            "START_REQUEST",
            "channel=${activeChannel?.displayName} " +
                "input=${DiagnosticLogger.safeEndpoint(playlistUrl)} logLevel=verbose"
        )

        try {
            val ffmpegSession = FFmpegKit.executeAsync(
                command,
                { completed ->
                    DiagnosticLogger.log(
                        "FFMPEG",
                        "SESSION_COMPLETED",
                        "sessionId=${completed.sessionId} returnCode=${completed.returnCode?.value} " +
                            "failure=${completed.failStackTrace?.take(1000).orEmpty()}"
                    )
                    runOnUiThread {
                        if (generation == testGeneration && testActive && !manualStop) {
                            val detail = completed.failStackTrace
                                ?: "FFmpeg ended unexpectedly (code ${completed.returnCode?.value})."
                            stopTest(returnToChannels = true, message = "Measurement stopped: ${detail.take(220)}")
                        }
                    }
                },
                { ffmpegLog ->
                    val message = ffmpegLog.message.orEmpty()
                    DiagnosticLogger.log("FFMPEG", "OUTPUT", message)
                    meter?.onLog(message)
                },
                null
            )

            ffmpegSessionId = ffmpegSession.sessionId
            DiagnosticLogger.log(
                "FFMPEG",
                "SESSION_STARTED",
                "sessionId=${ffmpegSession.sessionId}"
            )
            requestNativeCodecReport()
        } catch (e: Exception) {
            DiagnosticLogger.error("FFMPEG", "START_FAILED", e)
            stopTest(returnToChannels = true, message = "Could not start FFmpeg: ${friendlyError(e)}")
        }
    }

    private fun updateMeter(report: ReceptionReport) {
        if (screen != Screen.MONITOR) return
        val score = report.score
        scoreText?.text = if (score == null) "—%" else "$score%"
        meterBar?.setScore(score)
        val color = scoreColor(score)
        scoreText?.setTextColor(color)
        stateText?.text = report.state.replace('_', ' ').uppercase()
        stateText?.setTextColor(color)
        detailText?.text = report.detail
        tone.update(report)
    }

    private fun scoreColor(score: Int?): Int = when {
        score == null -> 0xfff3c95b.toInt()
        score >= 90 -> 0xff35c879.toInt()
        score >= 50 -> 0xffffca45.toInt()
        else -> 0xffef6258.toInt()
    }

    private fun stopTest(returnToChannels: Boolean, message: String? = null) {
        DiagnosticLogger.log(
            "TUNER",
            "SINGLE_TEST_STOP",
            "active=$testActive pending=$pendingTune hadStream=${activeStream != null} " +
                "hadFfmpeg=${ffmpegSessionId != null} message=${message.orEmpty()}"
        )
        if (!testActive && activeStream == null) {
            if (pendingTune) {
                testGeneration++
                pendingTune = false
            }
            if (returnToChannels && screen == Screen.MONITOR) renderChannels(message ?: "Test stopped.")
            return
        }
        testGeneration++
        pendingTune = false
        testActive = false
        manualStop = true
        handler.removeCallbacks(sampleTask)
        handler.removeCallbacks(tunerSnapshotTask)
        tone.stop()
        val sessionId = ffmpegSessionId
        ffmpegSessionId = null
        if (sessionId != null) {
            try { FFmpegKit.cancel(sessionId) } catch (_: Exception) { }
        }
        val stream = activeStream
        activeStream = null
        activeChannel = null
        meter = null
        if (stream != null) {
            worker.execute { api.endWatch(stream.token) }
        }
        if (returnToChannels && !isFinishing) {
            renderChannels(message ?: "Test stopped. Tablo tuner release requested.")
        }
    }

    private fun saveCachedChannels(list: List<OtaChannel>) {
        val array = org.json.JSONArray()
        list.forEach { channel ->
            array.put(org.json.JSONObject().apply {
                put("identifier", channel.identifier)
                put("major", channel.major)
                put("minor", channel.minor)
                put("callSign", channel.callSign)
                put("network", channel.network)
            })
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_CHANNELS, array.toString())
            .putLong(KEY_GUIDE_TIME, System.currentTimeMillis())
            .apply()
    }

    private fun loadCachedChannels(): List<OtaChannel> {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val savedAt = prefs.getLong(KEY_GUIDE_TIME, 0L)
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > GUIDE_RETENTION_MS) {
            clearGuideCache()
            return emptyList()
        }
        return try {
            val array = org.json.JSONArray(prefs.getString(KEY_CHANNELS, "[]"))
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    add(OtaChannel(
                        identifier = item.getString("identifier"),
                        major = item.optInt("major"),
                        minor = item.optInt("minor"),
                        callSign = item.optString("callSign"),
                        network = item.optString("network")
                    ))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun cachedGuideTime(): Long = getSharedPreferences(PREFS, MODE_PRIVATE).getLong(KEY_GUIDE_TIME, 0L)

    private fun clearGuideCache() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .remove(KEY_CHANNELS).remove(KEY_GUIDE_TIME).apply()
    }

    private fun makeButton(label: String): Button = Button(this).apply {
        text = label
        textSize = 17f
        isAllCaps = false
        isFocusable = true
        isFocusableInTouchMode = true
        setTextColor(0xfff4f7fc.toInt())
        val states = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                roundedBackground(0xff315b86.toInt(), 0xffa9d2ff.toInt())
            )
            addState(
                intArrayOf(android.R.attr.state_pressed),
                roundedBackground(0xff294766.toInt(), 0xff75b8ff.toInt())
            )
            addState(
                intArrayOf(),
                roundedBackground(0xff203149.toInt(), 0xff405a78.toInt())
            )
        }
        background = states
    }

    private fun roundedBackground(fill: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun textView(value: String, size: Float, color: Int): TextView = TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
    }

    private fun setStatus(value: String) {
        statusText.text = value
        DiagnosticLogger.log("UI", "STATUS", value)
    }

    private fun friendlyError(error: Throwable): String {
        val message = error.message?.trim().orEmpty()
        return if (message.isBlank()) error.javaClass.simpleName else message.take(350)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun matchWrap(height: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height).apply { bottomMargin = dp(8) }
    private fun wrap(height: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, height).apply { topMargin = dp(10) }

    override fun onBackPressed() {
        DiagnosticLogger.log("APP", "BACK_PRESSED", "screen=$screen")
        when (screen) {
            Screen.MONITOR -> stopTest(returnToChannels = true)
            Screen.DUAL -> {
                stopAllDual()
                finish()  // Return to Android TV launcher from top-level dashboard screen
            }
            Screen.CHANNELS, Screen.DIAGNOSTICS -> renderDualScreen("Dashboard")
            Screen.LOGIN -> finish()
        }
    }

    override fun onStop() {
        DiagnosticLogger.log(
            "APP",
            "ON_STOP",
            "screen=$screen active=$testActive pending=$pendingTune"
        )
        // Do not leave a tuner reserved if the user switches away from the app.
        handler.removeCallbacks(tunerSnapshotTask)
        if (dualSlots.any { it.active || it.pending }) stopAllDual("Stopped because the app went into the background.", refreshUi = true)
        else if (testActive || activeStream != null || pendingTune) stopTest(returnToChannels = false)
        tone.stop()
        super.onStop()
    }

    override fun onDestroy() {
        DiagnosticLogger.log("APP", "ON_DESTROY", "screen=$screen")
        handler.removeCallbacks(sampleTask)
        handler.removeCallbacks(tunerSnapshotTask)
        tone.stop()
        stopAllDual()
        dualSlots.forEach { it.tone.stop() }
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val PREFS = "tablo_signal_toolbox"
        private const val KEY_CHANNELS = "ota_channels"
        private const val KEY_GUIDE_TIME = "ota_channels_saved_at"
        private const val GUIDE_REFRESH_MS = 24L * 60L * 60L * 1000L
        private const val GUIDE_RETENTION_MS = 7L * GUIDE_REFRESH_MS
    }
}
