package com.ovipaul.ovivoice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Environment
import android.os.Process
import android.widget.*
import android.graphics.Color
import android.view.Gravity
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class MainActivity : Activity() {
    private val sampleRate = 44100
    private var recorder: AudioRecord? = null
    @Volatile private var recording = false
    private val samples = ArrayList<Short>()
    private lateinit var status: TextView
    private lateinit var recordButton: Button
    private lateinit var shareButton: Button
    private lateinit var gain: SeekBar
    private lateinit var reverb: SeekBar
    private lateinit var echo: SeekBar
    private lateinit var bass: SeekBar
    private lateinit var lastFileLabel: TextView
    private var outputFile: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(11,15,23)
        window.navigationBarColor = Color.rgb(11,15,23)
        buildUi()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22,20,22,18); setBackgroundColor(Color.rgb(11,15,23)) }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val brand = TextView(this).apply { text = "OVI VOICE"; textSize = 27f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0,12,0,2); typeface = android.graphics.Typeface.DEFAULT_BOLD }
        content.addView(brand)
        content.addView(label("VOICE STUDIO  •  MONO ENGINE", 12, Color.rgb(57,214,176), true))
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18,18,18,18); setBackgroundColor(Color.rgb(25,33,47)) }
        status = label("READY TO RECORD", 15, Color.rgb(190,202,220), true).apply { gravity = Gravity.CENTER; setPadding(0,10,0,18) }
        panel.addView(status)
        recordButton = Button(this).apply { text = "●  START RECORDING"; setTextColor(Color.WHITE); setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(190,55,76))); setOnClickListener { if (recording) stopRecording() else startRecording() } }
        panel.addView(recordButton, LinearLayout.LayoutParams(-1,58))
        content.addView(panel, LinearLayout.LayoutParams(-1,-2).apply { topMargin = 20; bottomMargin = 20 })
        content.addView(label("VOICE EFFECTS", 17, Color.WHITE, true))
        gain = addSlider(content, "OUTPUT GAIN", 0, 200, 125, "%")
        reverb = addSlider(content, "ROOM REVERB", 0, 100, 55, "%")
        echo = addSlider(content, "ECHO", 0, 100, 15, "%")
        bass = addSlider(content, "BASS BOOST", 0, 100, 25, "%")
        content.addView(label("Compressor + peak limiter: ALWAYS ON", 13, Color.rgb(57,214,176), true).apply { setPadding(0,16,0,12) })
        content.addView(label("EXPORT", 17, Color.WHITE, true).apply { setPadding(0,18,0,8) })
        lastFileLabel = label("No recording yet", 13, Color.LTGRAY, false)
        content.addView(lastFileLabel)
        shareButton = Button(this).apply { text = "SHARE AUDIO  ↗"; isEnabled = false; setOnClickListener { shareAudio() } }
        content.addView(shareButton, LinearLayout.LayoutParams(-1,54).apply { topMargin = 10 })
        content.addView(label("Exports as mono WAV. Share the file to Messenger or WhatsApp. It may appear as an audio attachment rather than an in-app voice-note bubble.", 12, Color.rgb(145,158,179), false).apply { setPadding(0,14,0,12) })
        scroll.addView(content); root.addView(scroll); setContentView(root)
    }

    private fun label(text: String, size: Int, color: Int, bold: Boolean) = TextView(this).apply { this.text=text; textSize=size.toFloat(); setTextColor(color); if (bold) typeface=android.graphics.Typeface.DEFAULT_BOLD }

    private fun addSlider(parent: LinearLayout, title: String, minV: Int, maxV: Int, initial: Int, suffix: String): SeekBar {
        val row = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(0,12,0,0) }
        val name = label(title, 13, Color.rgb(210,220,235), true)
        val value = label("$initial$suffix", 13, Color.rgb(57,214,176), true).apply { gravity=Gravity.RIGHT }
        row.addView(name, LinearLayout.LayoutParams(0,-2,1f)); row.addView(value, LinearLayout.LayoutParams(70,-2)); parent.addView(row)
        val bar = SeekBar(this).apply { max=maxV-minV; progress=initial-minV; setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(s:SeekBar?, p:Int, user:Boolean) { value.text="${p+minV}$suffix" }; override fun onStartTrackingTouch(s:SeekBar?){}; override fun onStopTrackingTouch(s:SeekBar?){} }) }
        parent.addView(bar); return bar
    }

    private fun startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 77); return }
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) { status.text="MICROPHONE UNAVAILABLE"; return }
        val ar = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuffer, sampleRate/2))
        if (ar.state != AudioRecord.STATE_INITIALIZED) { status.text="MIC INIT FAILED"; ar.release(); return }
        samples.clear(); recorder=ar; recording=true; ar.startRecording()
        recordButton.text="■  STOP & PROCESS"; status.text="● RECORDING — SPEAK NOW"
        thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val buffer=ShortArray(2048)
            while(recording) { val n=ar.read(buffer,0,buffer.size); if(n>0) synchronized(samples) { for(i in 0 until n) samples.add(buffer[i]) } }
        }
    }

    private fun stopRecording() {
        recording=false
        try { recorder?.stop(); recorder?.release() } catch (_:Exception) {}
        recorder=null; recordButton.isEnabled=false; status.text="PROCESSING AUDIO…"
        thread {
            val raw=synchronized(samples) { samples.toShortArray() }
            val processed=process(raw, gain.progress, reverb.progress/100.0, echo.progress/100.0, bass.progress/100.0)
            val dir=getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
            val file=File(dir,"OVI_VOICE_${System.currentTimeMillis()}.wav")
            writeWav(file,processed,sampleRate)
            runOnUiThread { outputFile=file; lastFileLabel.text="Saved: ${file.name}\n${"%.1f".format(processed.size.toDouble()/sampleRate)} sec"; shareButton.isEnabled=true; recordButton.isEnabled=true; recordButton.text="●  START RECORDING"; status.text="PROCESSING COMPLETE ✓" }
        }
    }

    private fun process(input: ShortArray, gainPercent: Int, rv: Double, ec: Double, bassAmt: Double): ShortArray {
        if(input.isEmpty()) return input
        val out=ShortArray(input.size); val delay=(sampleRate*0.23).toInt(); val echoDelay=(sampleRate*0.16).toInt()
        var low=0.0
        for(i in input.indices) {
            val x=input[i].toDouble()/32768.0
            low += 0.055*(x-low)
            var y=x + low*bassAmt*0.9
            if(i>=echoDelay) y += out[i-echoDelay].toDouble()/32768.0*ec*0.38
            if(i>=delay) y += out[i-delay].toDouble()/32768.0*rv*0.48
            y *= gainPercent/100.0
            val a=abs(y)
            if(a>0.55) y=(if(y<0) -1 else 1)*(0.55+(a-0.55)*0.35)
            y=max(-0.94,min(0.94,y))
            out[i]=(y*32767).toInt().toShort()
        }
        return out
    }

    private fun writeWav(file: File, data: ShortArray, rate: Int) {
        val bytes=data.size*2
        FileOutputStream(file).use { s ->
            val h=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()); h.putInt(36+bytes); h.put("WAVE".toByteArray()); h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(1); h.putInt(rate); h.putInt(rate*2); h.putShort(2); h.putShort(16); h.put("data".toByteArray()); h.putInt(bytes); s.write(h.array())
            val b=ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
            for(v in data) { if(b.remaining()<2){s.write(b.array(),0,b.position()); b.clear()}; b.putShort(v) }
            if(b.position()>0)s.write(b.array(),0,b.position())
        }
    }

    private fun shareAudio() {
        val f=outputFile ?: return
        val uri=androidx.core.content.FileProvider.getUriForFile(this, "$packageName.provider", f)
        val intent=Intent(Intent.ACTION_SEND).apply { type="audio/wav"; putExtra(Intent.EXTRA_STREAM,uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        startActivity(Intent.createChooser(intent,"Share OVI VOICE recording"))
    }

    override fun onDestroy() { recording=false; try { recorder?.release() } catch (_:Exception) {}; super.onDestroy() }
}
