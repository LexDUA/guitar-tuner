package com.example.guitartuner

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

class MainActivity : Activity() {

    /** Струна: подпись на кнопке, название на экране, MIDI-номер ноты. */
    private data class GString(val button: String, val name: String, val midi: Int)

    // Стандартный строй E A D G B E (от 6-й к 1-й струне)
    private val strings = listOf(
        GString("6\nE", "E2", 40),
        GString("5\nA", "A2", 45),
        GString("4\nD", "D3", 50),
        GString("3\nG", "G3", 55),
        GString("2\nB", "B3", 59),
        GString("1\ne", "E4", 64),
    )

    private lateinit var tuner: TunerView
    private lateinit var a4Label: TextView
    private val buttons = mutableListOf<TextView>()

    private var selected = -1          // -1 = автоопределение струны
    private var autoIndex = -1         // какую струну нашёл автоопределитель
    private var a4 = 440

    @Volatile private var running = false
    private var worker: Thread? = null

    private val colBg = Color.parseColor("#14171C")
    private val colBtn = Color.parseColor("#232831")
    private val colBtnOn = Color.parseColor("#3DDC84")
    private val colBtnAuto = Color.parseColor("#2E5E45")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = colBg
        window.navigationBarColor = colBg

        val prefs = getPreferences(MODE_PRIVATE)
        a4 = prefs.getInt("a4", 440)
        selected = prefs.getInt("selected", -1)

        setContentView(buildUi())
        refreshButtons()
    }

    // ---------- Интерфейс ----------

    private fun buildUi(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colBg)
            setPadding(dp(12), dp(24), dp(12), dp(32))
            // Отступы от системных панелей (статус-бар сверху, кнопки навигации снизу)
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(
                    dp(12), dp(24) + insets.systemWindowInsetTop,
                    dp(12), dp(32) + insets.systemWindowInsetBottom
                )
                insets
            }
        }

        tuner = TunerView(this)
        root.addView(tuner, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Ряд выбора струны
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = listOf("Авто") + strings.map { it.button }
        labels.forEachIndexed { i, text ->
            val b = makeButton(text) { selectString(i - 1) }
            buttons += b
            row.addView(b, LinearLayout.LayoutParams(0, dp(64), 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        }
        root.addView(row)

        // Калибровка A4
        val calib = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        val minus = makeButton("−") { changeA4(-1) }
        val plus = makeButton("+") { changeA4(+1) }
        a4Label = TextView(this).apply {
            setTextColor(Color.parseColor("#ECEFF3"))
            textSize = 16f
            gravity = Gravity.CENTER
            setOnLongClickListener { a4 = 440; changeA4(0); true }
        }
        calib.addView(minus, LinearLayout.LayoutParams(dp(56), dp(48)))
        calib.addView(a4Label, LinearLayout.LayoutParams(dp(170), dp(48)))
        calib.addView(plus, LinearLayout.LayoutParams(dp(56), dp(48)))
        root.addView(calib)
        changeA4(0)

        return root
    }

    private fun makeButton(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 17f
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor("#ECEFF3"))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(colBtn)
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun selectString(index: Int) {
        selected = index
        autoIndex = -1
        getPreferences(MODE_PRIVATE).edit().putInt("selected", selected).apply()
        refreshButtons()
    }

    private fun changeA4(delta: Int) {
        a4 = (a4 + delta).coerceIn(430, 450)
        a4Label.text = "A4 = $a4 Гц"
        getPreferences(MODE_PRIVATE).edit().putInt("a4", a4).apply()
    }

    private fun refreshButtons() {
        buttons.forEachIndexed { i, b ->
            val idx = i - 1
            val color = when {
                idx == selected -> colBtnOn
                selected == -1 && idx == autoIndex -> colBtnAuto
                else -> colBtn
            }
            (b.background as GradientDrawable).setColor(color)
            b.setTextColor(if (idx == selected) colBg else Color.parseColor("#ECEFF3"))
        }
    }

    // ---------- Расчёты ----------

    private fun noteFreq(midi: Int) = a4 * 2.0.pow((midi - 69) / 12.0)

    private fun centsBetween(f: Double, target: Double) = 1200.0 * ln(f / target) / ln(2.0)

    private fun onPitch(f: Float) {
        val idx = if (selected >= 0) selected else {
            strings.indices.minBy { abs(centsBetween(f.toDouble(), noteFreq(strings[it].midi))) }
        }
        if (selected == -1 && idx != autoIndex) {
            autoIndex = idx
            refreshButtons()
        }
        val s = strings[idx]
        val c = centsBetween(f.toDouble(), noteFreq(s.midi)).toFloat()
        tuner.setReading(s.name, f, c)
    }

    // ---------- Микрофон ----------

    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startAudio()
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
    }

    override fun onPause() {
        super.onPause()
        stopAudio()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startAudio()
        } else {
            tuner.setMessage("Нужен доступ к микрофону")
        }
    }

    private fun startAudio() {
        if (running) return
        running = true
        tuner.setMessage("Сыграйте струну")
        worker = Thread({ audioLoop() }, "tuner-audio").also { it.start() }
    }

    private fun stopAudio() {
        running = false
        worker?.join(500)
        worker = null
    }

    private fun audioLoop() {
        val sampleRate = 44100
        val window = 4096
        val hop = 1024

        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT
        )
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, sampleRate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT,
                max(minBuf, window * 4 * 2)
            )
        } catch (e: Exception) {
            null
        }
        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            runOnUiThread { tuner.setMessage("Микрофон недоступен") }
            running = false
            return
        }

        val detector = PitchDetector(sampleRate, window)
        val buf = FloatArray(window)
        val chunk = FloatArray(hop)
        val history = ArrayDeque<Float>()

        recorder.startRecording()
        try {
            while (running) {
                val n = recorder.read(chunk, 0, hop, AudioRecord.READ_BLOCKING)
                if (n < 0) break
                if (n == 0) continue

                // Сдвигаем окно и дописываем новые отсчёты
                System.arraycopy(buf, n, buf, 0, window - n)
                System.arraycopy(chunk, 0, buf, window - n, n)

                // Порог громкости — не реагируем на тишину
                var sum = 0f
                for (v in buf) sum += v * v
                val rms = sqrt(sum / window)
                if (rms < 0.008f) {
                    history.clear()
                    continue
                }

                val f = detector.detect(buf)
                if (f <= 0f) continue

                // Медиана последних значений — убирает случайные скачки
                history.addLast(f)
                if (history.size > 5) history.removeFirst()
                val median = history.sorted()[history.size / 2]

                tuner.post { onPitch(median) }
            }
        } finally {
            recorder.stop()
            recorder.release()
        }
    }
}
