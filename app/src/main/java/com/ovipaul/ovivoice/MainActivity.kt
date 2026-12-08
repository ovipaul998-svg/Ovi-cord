package com.ovipaul.ovivoice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Environment
import android.os.Process
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class MainActivity : Activity() {
    private val sampleRate = 44100
    private var recorder: AudioRecord? = null
    @Volatile private var recording = false
    private val samples = ArrayList<Short>()
    private lateinit var status: TextView
    private lateinit var recordButton: TextView
    private lateinit var shareButton: TextView
    private lateinit var gain: SeekBar
    private lateinit var reverb: SeekBar
    private lateinit var echo: SeekBar
    private lateinit var bass: SeekBar
    private lateinit var lastFileLabel: TextView
    private var outputFile: File? = null
    private var player: MediaPlayer? = null
    private var playingFile: File? = null
    private lateinit var libraryList: LinearLayout
    private lateinit var playerStatus: TextView
    private lateinit var playerSeek: SeekBar
    private lateinit var playerButton: TextView
    private val playerHandler = Handler(Looper.getMainLooper())
    private val playerTicker = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (p.isPlaying) {
                playerSeek.progress = p.currentPosition
                playerStatus.text = (playingFile?.name ?: "PLAYING") + "  •  " + formatTime(p.currentPosition) + " / " + formatTime(p.duration)
            }
            playerHandler.postDelayed(this, 250)
        }
    }

    private val bg = Color.rgb(10, 14, 22)
    private val panel = Color.rgb(23, 31, 44)
    private val mint = Color.rgb(57, 214, 176)
    private val muted = Color.rgb(155, 169, 190)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        buildUi()
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(17), dp(18), dp(17))
        background = rounded(panel, 16)
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(bg)
        }
        val brand = TextView(this).apply {
            text = "OVI VOICE"
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(0, dp(10), 0, dp(2))
        }
        content.addView(brand)
        content.addView(label("VOICE STUDIO  •  MONO ENGINE", 13, mint, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        })

        val recorderCard = card()
        status = label("READY TO RECORD", 16, Color.rgb(210, 220, 235), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(15))
        }
        recorderCard.addView(status)
        recordButton = actionButton("●   START RECORDING", Color.rgb(190, 55, 76))
        recordButton.setOnClickListener { if (recording) stopRecording() else startRecording() }
        recorderCard.addView(recordButton, LinearLayout.LayoutParams(-1, dp(54)))
        content.addView(recorderCard, matchWrap().apply { bottomMargin = dp(22) })

        content.addView(label("VOICE EFFECTS", 19, Color.WHITE, true).apply {
            setPadding(0, 0, 0, dp(10))
        })
        val effectsCard = card()
        gain = addSlider(effectsCard, "OVI CORD-STYLE MIC BOOST", 100, 5000, 1200, "%")
        reverb = addSlider(effectsCard, "ROOM REVERB", 0, 100, 0, "%")
        echo = addSlider(effectsCard, "ECHO", 0, 100, 0, "%")
        bass = addSlider(effectsCard, "BASS BOOST", 0, 100, 0, "%")
        effectsCard.addView(label("EXTREME VOICE BOOST + 8:1 COMPRESSION + SOFT LIMITER", 12, mint, true).apply {
            setPadding(0, dp(16), 0, dp(2))
        })
        effectsCard.addView(label("Aggressive voice profile targets ≈ -10 dBFS RMS when headroom allows; peaks capped near -1 dBFS. Digital level, not dB SPL.", 12, muted, false).apply {
            setPadding(0, dp(5), 0, 0)
        })
        content.addView(effectsCard, matchWrap().apply { bottomMargin = dp(22) })

        content.addView(label("EXPORT", 19, Color.WHITE, true).apply {
            setPadding(0, 0, 0, dp(10))
        })
        val exportCard = card()
        lastFileLabel = label("No recording yet", 14, muted, false)
        exportCard.addView(lastFileLabel)
        shareButton = actionButton("SHARE AUDIO  ↗", Color.rgb(38, 139, 119)).apply {
            isEnabled = false
            alpha = 0.45f
            setOnClickListener { shareAudio() }
        }
        exportCard.addView(shareButton, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(14) })
        exportCard.addView(label("Share menu opens installed apps. Instagram may not accept standalone WAV audio; it generally needs a video for Stories or Reels.", 12, muted, false).apply {
            setPadding(0, dp(13), 0, 0)
        })
        content.addView(exportCard, matchWrap().apply { bottomMargin = dp(22) })

        content.addView(label("MY AUDIO LIBRARY", 19, Color.WHITE, true).apply {
            setPadding(0, 0, 0, dp(10))
        })
        val libraryCard = card()
        playerStatus = label("Select a recording to play", 12, muted, false)
        libraryCard.addView(playerStatus)
        playerSeek = SeekBar(this).apply {
            max = 1
            progress = 0
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                    if (user) try { player?.seekTo(p) } catch (_: Exception) {}
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        libraryCard.addView(playerSeek, LinearLayout.LayoutParams(-1, dp(42)))
        playerButton = actionButton("▶   PLAY", Color.rgb(38, 139, 119)).apply {
            setOnClickListener {
                val p = player
                if (p?.isPlaying == true) {
                    p.pause()
                    text = "▶   RESUME"
                } else if (p != null) {
                    try { p.start(); text = "Ⅱ   PAUSE"; playerHandler.post(playerTicker) } catch (_: Exception) {}
                }
            }
        }
        libraryCard.addView(playerButton, LinearLayout.LayoutParams(-1, dp(48)))
        libraryList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        libraryCard.addView(libraryList)
        libraryCard.addView(label("Recordings stay saved in this app until you delete them. Storage is limited only by your phone's free space.", 12, muted, false).apply {
            setPadding(0, dp(12), 0, 0)
        })
        content.addView(libraryCard, matchWrap())
        scroll.addView(content)
        setContentView(scroll)
        refreshLibrary()
    }

    private fun addSlider(parent: LinearLayout, title: String, minV: Int, maxV: Int, initial: Int, suffix: String): SeekBar {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9), 0, 0)
        }
        val name = label(title, 13, Color.rgb(210, 220, 235), true)
        val value = label("$initial$suffix", 14, mint, true).apply { gravity = Gravity.RIGHT }
        row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(value, LinearLayout.LayoutParams(dp(72), -2))
        parent.addView(row)
        val bar = SeekBar(this).apply {
            max = maxV - minV
            progress = initial - minV
            thumbTintList = android.content.res.ColorStateList.valueOf(mint)
            progressTintList = android.content.res.ColorStateList.valueOf(mint)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(65, 72, 85))
            setPadding(dp(2), dp(4), dp(2), dp(4))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { value.text = "${p + minV}$suffix" }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        parent.addView(bar, LinearLayout.LayoutParams(-1, dp(43)).apply { bottomMargin = dp(5) })
        return bar
    }

    private fun label(text: String, size: Int, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(color)
        includeFontPadding = true
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private fun actionButton(textValue: String, color: Int) = TextView(this).apply {
        text = textValue
        textSize = 16f
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        includeFontPadding = true
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = rounded(color, 10)
        isClickable = true
        isFocusable = true
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)

    private fun startRecording() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 77)
            return
        }
        try {
            val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuffer <= 0) { status.text = "MICROPHONE UNAVAILABLE"; return }
            val ar = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, max(minBuffer, sampleRate))
            if (ar.state != AudioRecord.STATE_INITIALIZED) {
                status.text = "MIC INIT FAILED"
                ar.release()
                return
            }
            synchronized(samples) { samples.clear() }
            recorder = ar
            ar.startRecording()
            recording = true
            recordButton.text = "■   STOP & PROCESS"
            status.text = "● RECORDING — SPEAK NOW"
            thread {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val buffer = ShortArray(2048)
                while (recording) {
                    val n = ar.read(buffer, 0, buffer.size)
                    if (n > 0) synchronized(samples) { for (i in 0 until n) samples.add(buffer[i]) }
                    else if (n < 0) break
                }
            }
        } catch (e: Exception) {
            recording = false
            status.text = "MIC ERROR: ${e.message ?: "CHECK PERMISSION"}"
            try { recorder?.release() } catch (_: Exception) {}
            recorder = null
        }
    }

    private fun stopRecording() {
        recording = false
        val ar = recorder
        recorder = null
        try { ar?.stop() } catch (_: Exception) {}
        try { ar?.release() } catch (_: Exception) {}
        recordButton.isEnabled = false
        status.text = "PROCESSING AUDIO…"
        thread {
            val raw = synchronized(samples) { samples.toShortArray() }
            val processed = process(raw, gain.progress + 100, reverb.progress / 100.0, echo.progress / 100.0, bass.progress / 100.0)
            val dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
            val file = File(dir, "OVI_VOICE_${System.currentTimeMillis()}.wav")
            writeWav(file, processed, sampleRate)
            runOnUiThread {
                outputFile = file
                lastFileLabel.text = if (processed.isEmpty()) "No audio captured. Check microphone permission and try again."
                    else "Saved: ${file.name}\n${"%.1f".format(processed.size.toDouble() / sampleRate)} sec"
                shareButton.isEnabled = processed.isNotEmpty()
                shareButton.alpha = if (processed.isNotEmpty()) 1f else 0.45f
                recordButton.isEnabled = true
                recordButton.text = "●   START RECORDING"
                status.text = if (processed.isNotEmpty()) "PROCESSING COMPLETE ✓" else "NO AUDIO CAPTURED"
                refreshLibrary()
            }
        }
    }

    private fun process(input: ShortArray, gainPercent: Int, rv: Double, ec: Double, bassAmt: Double): ShortArray {
        if (input.isEmpty()) return input
        var sumSquares = 0.0
        for (s in input) { val v = s / 32768.0; sumSquares += v * v }
        val rms = sqrt(sumSquares / input.size)
        // Strong automatic makeup gain for quiet speech plus a wide manual boost range.
        // Final normalization maximizes usable peak without exceeding -1 dBFS.
        val autoGain = if (rms > 0.0005) min(12.0, 0.18 / rms) else 1.0
        val manualGain = gainPercent / 100.0
        val work = FloatArray(input.size)
        val out = ShortArray(input.size)
        val echoDelay = (sampleRate * 0.17).toInt()
        val reverbDelay1 = (sampleRate * 0.075).toInt()
        val reverbDelay2 = (sampleRate * 0.115).toInt()
        var low = 0.0
        for (i in input.indices) {
            val x = input[i].toDouble() / 32768.0
            low += 0.055 * (x - low)
            var y = x + low * bassAmt * 1.1
            if (i >= echoDelay) y += (input[i - echoDelay] / 32768.0) * ec * 0.62
            if (i >= reverbDelay1) y += (input[i - reverbDelay1] / 32768.0) * rv * 0.30
            if (i >= reverbDelay2) y += (input[i - reverbDelay2] / 32768.0) * rv * 0.18
            y *= autoGain * manualGain
            // OVI CORD-style aggressive voice compression reduces crest factor
            // before makeup gain instead of relying on uncontrolled clipping.
            val a = abs(y)
            if (a > 0.10) {
                val compressed = 0.10 + (a - 0.10) / 8.0
                y = if (y < 0) -compressed else compressed
            }
            // Gentle saturation rounds transients while preserving speech clarity.
            y = kotlin.math.tanh(y * 2.2) / kotlin.math.tanh(2.2)
            work[i] = y.toFloat()
        }
        // Loudness normalization: raise average voice energy, not just the loudest peak.
        // Measure active audio above -45 dBFS so leading/trailing silence is not amplified.
        var activeSquares = 0.0
        var activeCount = 0
        for (v in work) {
            val a = abs(v.toDouble())
            if (a > 0.00562) {
                activeSquares += v.toDouble() * v.toDouble()
                activeCount++
            }
        }
        val activeRms = if (activeCount > 0) sqrt(activeSquares / activeCount) else 0.0
        // Aggressive OVI CORD-inspired average-level target. This is dBFS,
        // not acoustic dB SPL. Cap makeup gain to avoid amplifying room noise endlessly.
        val loudnessGain = if (activeRms > 0.000001) min(24.0, 0.316 / activeRms) else 1.0
        var peak = 0.0
        for (v in work) peak = max(peak, abs(v.toDouble() * loudnessGain))
        val peakGuard = if (peak > 0.891) 0.891 / peak else 1.0
        for (i in work.indices) {
            var y = work[i].toDouble() * loudnessGain * peakGuard
            // Smooth soft-knee peak control keeps loud syllables from hard clipping.
            val a = abs(y)
            if (a > 0.72) {
                val limited = 0.72 + (a - 0.72) / (1.0 + (a - 0.72) * 8.0)
                y = if (y < 0) -limited else limited
            }
            y = max(-0.891, min(0.891, y))
            out[i] = (y * 32767.0).toInt().toShort()
        }
        return out
    }

    private fun writeWav(file: File, data: ShortArray, rate: Int) {
        val bytes = data.size * 2
        FileOutputStream(file).use { s ->
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()); h.putInt(36 + bytes); h.put("WAVE".toByteArray())
            h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(1)
            h.putInt(rate); h.putInt(rate * 2); h.putShort(2); h.putShort(16)
            h.put("data".toByteArray()); h.putInt(bytes); s.write(h.array())
            val b = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
            for (v in data) {
                if (b.remaining() < 2) { s.write(b.array(), 0, b.position()); b.clear() }
                b.putShort(v)
            }
            if (b.position() > 0) s.write(b.array(), 0, b.position())
        }
    }

    private fun audioDirectory(): File =
        getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir

    private fun refreshLibrary() {
        if (!::libraryList.isInitialized) return
        libraryList.removeAllViews()
        val files = audioDirectory().listFiles()
            ?.filter { it.isFile && it.extension.equals("wav", true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
        if (files.isEmpty()) {
            libraryList.addView(label("No saved recordings yet.", 13, muted, false).apply {
                setPadding(0, dp(14), 0, dp(4))
            })
            return
        }
        files.forEach { file ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(8))
            }
            val info = label(file.nameWithoutExtension, 12, Color.WHITE, true)
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            val play = TextView(this).apply {
                text = if (playingFile == file && player?.isPlaying == true) "Ⅱ" else "▶"
                textSize = 18f
                setTextColor(mint)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener { playFile(file) }
            }
            val delete = TextView(this).apply {
                text = "✕"
                textSize = 17f
                setTextColor(Color.rgb(235, 100, 115))
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(4), dp(8))
                setOnClickListener {
                    if (playingFile == file) stopPlayback()
                    if (file.delete()) {
                        if (outputFile == file) {
                            outputFile = null
                            shareButton.isEnabled = false
                            shareButton.alpha = 0.45f
                            lastFileLabel.text = "Recording deleted"
                        }
                        refreshLibrary()
                    } else Toast.makeText(this@MainActivity, "Could not delete recording", Toast.LENGTH_SHORT).show()
                }
            }
            val share = TextView(this).apply {
                text = "↗"
                textSize = 18f
                setTextColor(mint)
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener { shareFile(file) }
            }
            row.addView(play)
            row.addView(share)
            row.addView(delete)
            libraryList.addView(row)
            libraryList.addView(View(this).apply { setBackgroundColor(Color.rgb(48, 58, 72)) },
                LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun playFile(file: File) {
        stopPlayback()
        try {
            val mp = MediaPlayer()
            player = mp
            playingFile = file
            playerStatus.text = "LOADING " + file.name + "…"
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { ready ->
                ready.start()
                playerButton.text = "Ⅱ   PAUSE"
                playerSeek.max = max(1, ready.duration)
                playerSeek.progress = 0
                playerStatus.text = file.name + "  •  0:00 / " + formatTime(ready.duration)
                playerHandler.removeCallbacks(playerTicker)
                playerHandler.post(playerTicker)
                refreshLibrary()
            }
            mp.setOnCompletionListener {
                playerButton.text = "▶   PLAY"
                playerSeek.progress = 0
                playerStatus.text = "Finished • " + file.name
                playerHandler.removeCallbacks(playerTicker)
                refreshLibrary()
            }
            mp.setOnErrorListener { _, _, _ ->
                playerStatus.text = "Could not play this audio"
                stopPlayback()
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            playerStatus.text = "Playback error: " + (e.message ?: "unknown")
            stopPlayback()
        }
    }

    private fun stopPlayback() {
        playerHandler.removeCallbacks(playerTicker)
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
        playingFile = null
        if (::playerButton.isInitialized) playerButton.text = "▶   PLAY"
        if (::playerSeek.isInitialized) playerSeek.progress = 0
    }

    private fun formatTime(milliseconds: Int): String {
        val total = milliseconds.coerceAtLeast(0) / 1000
        return "%d:%02d".format(total / 60, total % 60)
    }

    private fun shareAudio() {
        val f = outputFile ?: return
        shareFile(f)
    }

    private fun shareFile(f: File) {
        if (!f.exists()) return
        val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.provider", f)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share OVI VOICE recording"))
    }

    override fun onDestroy() {
        recording = false
        stopPlayback()
        try { recorder?.stop() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        super.onDestroy()
    }
}
