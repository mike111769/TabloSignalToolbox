package com.tablotoolbox.signal

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.arthenica.ffmpegkit.FFmpegKit
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private enum class Screen { LOGIN, CHANNELS, MONITOR, DUAL }

    private lateinit var api: TabloApi
    private lateinit var worker: ExecutorService
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var statusText: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val tone = ToneEngine()
    private var screen = Screen.LOGIN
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
                updateMeter(currentMeter.sample())
                handler.postDelayed(this, 1_000L)
            } else if (screen == Screen.DUAL) {
                var anyRunning = false
                dualSlots.forEach { slot ->
                    if (slot.active && slot.meter != null) {
                        anyRunning = true
                        updateDualMeter(slot, slot.meter!!.sample())
                    }
                }
                if (anyRunning || dualSlots.any { it.pending }) handler.postDelayed(this, 1_000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xff101722.toInt()
        window.navigationBarColor = 0xff101722.toInt()
        api = TabloApi(applicationContext)
        worker = Executors.newSingleThreadExecutor()
        createBaseLayout()

        val savedSession = api.session
        if (savedSession == null) {
            renderLogin()
        } else {
            channels = loadCachedChannels()
            renderChannels(if (channels.isEmpty()) "Checking the saved Tablo sign-in…" else "Showing saved channel list; checking for updates…")
            worker.execute {
                try {
                    api.validateConnection()
                    val age = System.currentTimeMillis() - cachedGuideTime()
                    if (age > GUIDE_REFRESH_MS || channels.isEmpty()) {
                        try {
                            val refreshed = refreshGuideOnWorker()
                            runOnUiThread {
                                channels = refreshed
                                if (screen == Screen.CHANNELS) renderChannels("Connected to ${api.session?.deviceName ?: "Tablo"}; guide refreshed.")
                            }
                        } catch (guideError: Exception) {
                            runOnUiThread {
                                if (screen == Screen.CHANNELS) renderChannels("Tablo is reachable. Guide update failed; keeping the saved list: ${friendlyError(guideError)}")
                            }
                        }
                    } else {
                        runOnUiThread {
                            if (screen == Screen.CHANNELS) renderChannels("Connected to ${api.session?.deviceName ?: "Tablo"}. Saved guide is current.")
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (screen == Screen.CHANNELS) renderChannels("Saved sign-in could not reach the Tablo: ${friendlyError(e)}")
                    }
                }
            }
        }
    }

    private fun createBaseLayout() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(20), dp(28), dp(20))
            setBackgroundColor(0xff101722.toInt())
        }
        val title = TextView(this).apply {
            text = "TABLO SIGNAL TOOLBOX"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(0xfff2f6fc.toInt())
            typeface = Typeface.DEFAULT_BOLD
        }
        statusText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(0xffb8c6d9.toInt())
            setPadding(0, dp(8), 0, dp(12))
            text = "Ready"
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        root.addView(title)
        root.addView(statusText)
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun renderLogin(message: String = "Sign in with the email and password for your Tablo account.") {
        screen = Screen.LOGIN
        body.removeAllViews()
        setStatus(message)

        val email = EditText(this).apply {
            hint = "Tablo account email"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setSingleLine(true)
            textSize = 18f
            setTextColor(0xfff2f6fc.toInt())
            setHintTextColor(0xff8190a3.toInt())
        }
        val password = EditText(this).apply {
            hint = "Tablo password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            textSize = 18f
            setTextColor(0xfff2f6fc.toInt())
            setHintTextColor(0xff8190a3.toInt())
        }
        val signIn = makeButton("Sign in")
        signIn.setOnClickListener {
            val address = email.text.toString().trim()
            val secret = password.text.toString()
            if (address.isBlank() || secret.isBlank()) {
                setStatus("Enter both the account email and password.")
                return@setOnClickListener
            }
            signIn.isEnabled = false
            setStatus("Signing in to Tablo…")
            worker.execute {
                try {
                    api.login(address, secret)
                    val loaded = refreshGuideOnWorker()
                    runOnUiThread {
                        password.text.clear()
                        channels = loaded
                        renderChannels("Signed in. ${channels.size} OTA channels loaded.")
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        signIn.isEnabled = true
                        setStatus("Sign-in failed: ${friendlyError(e)}")
                    }
                }
            }
        }
        body.addView(email, matchWrap(dp(58)))
        body.addView(password, matchWrap(dp(58)))
        body.addView(signIn, wrap(dp(58)))
        val note = textView("Your password is used only for Tablo sign-in. The app stores the returned access tokens encrypted with Android Keystore.", 14f, 0xff91a1b5.toInt())
        note.setPadding(0, dp(18), 0, 0)
        body.addView(note)
        email.requestFocus()
    }

    private fun renderChannels(message: String) {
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
        val dualButton = makeButton("DUAL-TUNER TEST  ·  TWO CHANNELS SIDE BY SIDE")
        dualButton.setOnClickListener { renderDualScreen("Choose a channel independently for each tuner.") }
        body.addView(dualButton, matchWrap(dp(58)))

        val heading = textView("OTA CHANNELS", 16f, 0xffdfe9f6.toInt()).apply {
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
                button.setOnClickListener { requestChannelTest(channel) }
                list.addView(button, matchWrap(dp(58)))
            }
            scroll.addView(list)
            body.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            list.getChildAt(0)?.requestFocus()
        }
        body.addView(textView("OK = test channel     BACK = exit", 13f, 0xff8292a7.toInt()).apply {
            setPadding(0, dp(8), 0, 0)
        })
    }

    private fun refreshGuide() {
        if (api.session == null) return
        setStatus("Refreshing OTA channel guide…")
        worker.execute {
            try {
                val loaded = refreshGuideOnWorker()
                runOnUiThread {
                    channels = loaded
                    renderChannels("Guide refreshed: ${channels.size} OTA channels.")
                }
            } catch (e: Exception) {
                runOnUiThread { setStatus("Guide refresh failed; keeping the saved list: ${friendlyError(e)}") }
            }
        }
    }

    private fun refreshGuideOnWorker(): List<OtaChannel> {
        val loaded = api.fetchOtaChannels()
        if (loaded.isEmpty()) throw ApiException(0, "Tablo returned an empty OTA channel list.")
        saveCachedChannels(loaded)
        return loaded
    }

    private fun requestChannelTest(channel: OtaChannel) {
        // Match TabloView's "Try Anyway" path: make the watch request immediately.
        // Tablo itself is the authority on whether a physical tuner can be assigned.
        beginMeasurement(channel)
    }

    private fun beginMeasurement(channel: OtaChannel) {
        val generation = ++testGeneration
        pendingTune = true
        setStatus("Tuning ${channel.displayName}…")
        worker.execute {
            try {
                val stream = api.startWatch(channel)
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
        screen = Screen.DUAL
        body.removeAllViews()
        setStatus(message)
        val columns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        body.addView(columns, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dualSlots.forEachIndexed { index, slot ->
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(10))
                setBackgroundColor(if (index == 0) 0xff192434.toInt() else 0xff202c3d.toInt())
            }
            columns.addView(panel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                if (index == 0) marginEnd = dp(10) else marginStart = dp(10)
            })
            panel.addView(textView("TUNER ${slot.index}", 20f, 0xfff2f6fc.toInt()).apply {
                typeface = Typeface.DEFAULT_BOLD
            })
            slot.statusView = textView("READY  ·  SELECT A CHANNEL", 12f, 0xff9eb1c8.toInt()).apply {
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(4), 0, dp(8))
            }
            panel.addView(slot.statusView)
            slot.channelView = textView("No channel selected", 17f, 0xffdce6f3.toInt()).apply {
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(4), 0, dp(6))
            }
            panel.addView(slot.channelView)
            val meterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            slot.meterView = SignalMeterView(this).apply { setScore(null) }
            slot.scoreView = textView("—%", 34f, 0xfff2f6fc.toInt()).apply {
                typeface = Typeface.DEFAULT_BOLD
                minWidth = dp(92)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
            meterRow.addView(slot.meterView, LinearLayout.LayoutParams(0, dp(24), 1f).apply { marginEnd = dp(12) })
            meterRow.addView(slot.scoreView)
            panel.addView(meterRow, matchWrap(dp(46)))
            slot.detailView = textView("Choose a channel below to start measuring.", 12f, 0xffaebdd0.toInt()).apply {
                minLines = 2
                setPadding(0, 0, 0, dp(5))
            }
            panel.addView(slot.detailView)
            slot.toneButton = makeButton("TONE: ON").apply {
                textSize = 13f
                setOnClickListener {
                    slot.toneEnabled = !slot.toneEnabled
                    slot.tone.setEnabled(slot.toneEnabled)
                    text = if (slot.toneEnabled) "TONE: ON" else "TONE: OFF"
                }
            }
            slot.stopButton = makeButton("STOP TUNER ${slot.index}").apply {
                textSize = 13f
                isEnabled = false
                setOnClickListener { stopDualSlot(slot, "Stopped by user.") }
            }
            val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            controls.addView(slot.toneButton, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(6) })
            controls.addView(slot.stopButton, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(6) })
            panel.addView(controls, matchWrap(dp(46)))
            panel.addView(textView("CHANNEL LIST", 12f, 0xff8298b2.toInt()).apply {
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(6), 0, dp(4))
            })
            val scroll = ScrollView(this)
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            channels.forEach { channel ->
                val button = makeButton(channel.displayName + if (channel.network.isNotBlank()) "   ·   ${channel.network}" else "")
                button.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                button.textSize = 14f
                button.setOnClickListener { beginDualMeasurement(slot, channel) }
                list.addView(button, matchWrap(dp(48)))
            }
            scroll.addView(list)
            panel.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            if (index == 0) list.getChildAt(0)?.requestFocus()
        }
        body.addView(textView("Choose one channel in each column. Both measurements run independently. BACK stops both and returns to the main channel list.", 12f, 0xff8292a7.toInt()).apply {
            setPadding(0, dp(8), 0, 0)
        })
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
        worker.execute {
            try {
                val stream = api.startWatch(channel)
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
        val stream = slot.stream ?: return
        val safeUrl = stream.playlistUrl.replace("'", "'\\''")
        val command = "-hide_banner -loglevel info -stats -stats_period 1 " +
            "-protocol_whitelist file,http,https,tcp,tls,crypto -fflags +discardcorrupt " +
            "-i '$safeUrl' -map 0:v:0 -an -sn -dn -f null -"
        try {
            val session = FFmpegKit.executeAsync(
                command,
                { completed ->
                    runOnUiThread {
                        if (generation == slot.generation && slot.active) {
                            val detail = completed.failStackTrace ?: "FFmpeg ended (code ${completed.returnCode?.value})."
                            stopDualSlot(slot, "Tuner ${slot.index} stopped: ${detail.take(180)}")
                        }
                    }
                },
                { log -> slot.meter?.onLog(log.message ?: "") },
                null
            )
            slot.ffmpegSessionId = session.sessionId
        } catch (e: Exception) {
            stopDualSlot(slot, "Tuner ${slot.index}: couldn't start FFmpeg: ${friendlyError(e)}")
        }
    }

    private fun updateDualMeter(slot: DualSlot, report: ReceptionReport) {
        if (screen != Screen.DUAL) return
        val score = report.score
        slot.scoreView?.text = if (score == null) "—%" else "$score%"
        slot.scoreView?.setTextColor(scoreColor(score))
        slot.meterView?.setScore(score)
        slot.statusView?.text = report.state.replace('_', ' ').uppercase()
        slot.statusView?.setTextColor(scoreColor(score))
        slot.detailView?.text = report.detail
        slot.tone.update(report)
    }

    private fun stopDualSlot(slot: DualSlot, message: String?, refreshUi: Boolean = true) {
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
        if (stream != null) worker.execute { api.endWatch(stream.token) }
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
    }

    private fun isTunerBusy(error: Throwable): Boolean {
        if (error is ApiException && error.statusCode in setOf(409, 423, 503)) return true
        val message = error.message.orEmpty().lowercase()
        return listOf("no tuner", "tuner busy", "tuners busy", "tuner unavailable", "all tuners").any { it in message }
    }

    private fun launchFfmpeg(playlistUrl: String) {
        val generation = testGeneration
        val safeUrl = playlistUrl.replace("'", "'\\''")
        val command = "-hide_banner -loglevel info -stats -stats_period 1 " +
            "-protocol_whitelist file,http,https,tcp,tls,crypto -fflags +discardcorrupt " +
            "-i '$safeUrl' -map 0:v:0 -an -sn -dn -f null -"
        try {
            val ffmpegSession = FFmpegKit.executeAsync(
                command,
                { completed ->
                    runOnUiThread {
                        if (generation == testGeneration && testActive && !manualStop) {
                            val detail = completed.failStackTrace ?: "FFmpeg ended unexpectedly (code ${completed.returnCode?.value})."
                            stopTest(returnToChannels = true, message = "Measurement stopped: ${detail.take(220)}")
                        }
                    }
                },
                { log -> meter?.onLog(log.message ?: "") },
                null
            )
            ffmpegSessionId = ffmpegSession.sessionId
        } catch (e: Exception) {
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
    }

    private fun textView(value: String, size: Float, color: Int): TextView = TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
    }

    private fun setStatus(value: String) {
        statusText.text = value
    }

    private fun friendlyError(error: Throwable): String {
        val message = error.message?.trim().orEmpty()
        return if (message.isBlank()) error.javaClass.simpleName else message.take(350)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun matchWrap(height: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height).apply { bottomMargin = dp(8) }
    private fun wrap(height: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, height).apply { topMargin = dp(10) }

    override fun onBackPressed() {
        when (screen) {
            Screen.MONITOR -> stopTest(returnToChannels = true)
            Screen.DUAL -> {
                stopAllDual()
                renderChannels("Dual-tuner test stopped. Both tuner sessions were released.")
            }
            Screen.CHANNELS -> finish()
            Screen.LOGIN -> finish()
        }
    }

    override fun onStop() {
        // Do not leave a tuner reserved if the user switches away from the app.
        if (screen == Screen.DUAL) stopAllDual("Stopped because the app went into the background.", refreshUi = true)
        else if (testActive || activeStream != null || pendingTune) stopTest(returnToChannels = false)
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacks(sampleTask)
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
