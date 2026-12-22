package io.github.jaewoneny.bae108

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity(), SensorEventListener {

    private enum class Phase { IDLE, RUN, PAUSE, DONE }

    private var target = 108
    private val targetPresets = intArrayOf(21, 54, 108, 300, 500, 1000, 3000)
    private val detector = BowDetector()
    private var phase = Phase.IDLE
    private var runMs = 0L
    private var runFrom = 0L
    private var voice = true
    private var heightCheck = true
    private var vibe = true                                // 한 번 셀 때마다 울리는 진동
    private var level = 3                                  // 민감도 1(둔함) ~ 5(예민)
    private val levelDeg = floatArrayOf(65f, 60f, 55f, 50f, 45f)
    private val prefs by lazy { getSharedPreferences("bae108", Context.MODE_PRIVATE) }

    private lateinit var sensors: SensorManager
    private lateinit var vibrator: Vibrator
    private var wakeLock: PowerManager.WakeLock? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var statusView: TextView
    private lateinit var countView: TextView
    private lateinit var timeView: TextView
    private lateinit var mainBtn: TextView
    private lateinit var voiceBtn: TextView
    private lateinit var levelBtn: TextView
    private lateinit var heightBtn: TextView
    private lateinit var targetBtn: TextView
    private lateinit var vibeBtn: TextView

    private val ink = Color.parseColor("#171412")
    private val hanji = Color.parseColor("#EFE6D6")
    private val muted = Color.parseColor("#A69A89")
    private val dancheong = Color.parseColor("#D4553A")
    private val line = Color.parseColor("#3B332D")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        @Suppress("DEPRECATION")
        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bae108:count")
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale.KOREAN)
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
        voice = prefs.getBoolean("voice", true)
        level = prefs.getInt("level", 3).coerceIn(1, 5)
        detector.downDeg = levelDeg[level - 1]
        target = prefs.getInt("target", 108).coerceIn(1, 9999)
        vibe = prefs.getBoolean("vibe", true)
        heightCheck = prefs.getBoolean("height", true)
        detector.useHeight = heightCheck
        setContentView(buildUi())
        render()
    }

    // ---------- 화면 ----------
    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun label(text: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(text: String, fill: Int?, onTap: () -> Unit) = label(text, 14f, hanji, fill != null).apply {
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            if (fill != null) setColor(fill) else { setColor(Color.TRANSPARENT); setStroke(dp(1), line) }
        }
        setPadding(dp(10), dp(9), dp(10), dp(9))
        isClickable = true
        setOnClickListener { onTap() }
    }

    private fun buildUi(): View {
        val side = (resources.displayMetrics.widthPixels * 0.13f).toInt()   // 둥근 화면 가장자리를 피한다
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(side, dp(26), side, dp(40))
        }
        statusView = label("", 12f, muted)
        countView = label("0", 58f, hanji, true)
        timeView = label("", 12f, muted)
        mainBtn = button("시작", dancheong) { onMain() }
        voiceBtn = button("", null) { voice = !voice; prefs.edit().putBoolean("voice", voice).apply(); render() }
        // 목표 횟수: 가운데를 누르면 자주 쓰는 값으로 넘어가고, 양옆 −/+ 로 1씩(길게 누르면 10씩) 바꾼다
        targetBtn = button("", null) {
            setTarget(targetPresets.firstOrNull { it > target } ?: targetPresets[0])
        }
        val tMinus = button("−", null) { setTarget(target - 1) }.apply { setOnLongClickListener { setTarget(target - 10); true } }
        val tPlus = button("+", null) { setTarget(target + 1) }.apply { setOnLongClickListener { setTarget(target + 10); true } }
        val targetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        targetRow.addView(tMinus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        targetRow.addView(targetBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2.4f).apply { marginEnd = dp(6) })
        targetRow.addView(tPlus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        vibeBtn = button("", null) { vibe = !vibe; prefs.edit().putBoolean("vibe", vibe).apply(); render() }
        heightBtn = button("", null) {
            heightCheck = !heightCheck
            detector.useHeight = heightCheck
            prefs.edit().putBoolean("height", heightCheck).apply()
            render()
        }
        levelBtn = button("", null) {
            level = if (level >= 5) 1 else level + 1
            detector.downDeg = levelDeg[level - 1]
            prefs.edit().putInt("level", level).apply()
            render()
        }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val minus = button("−1", null) { adjust(-1) }
        val plus = button("+1", null) { adjust(1) }
        row.addView(minus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        row.addView(plus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val reset = button("처음부터", null) { resetAll() }

        val wide = { top: Int ->
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
        }
        col.addView(statusView, wide(0))
        col.addView(countView, wide(0))
        col.addView(timeView, wide(0))
        col.addView(mainBtn, wide(8))
        col.addView(row, wide(8))
        col.addView(targetRow, wide(8))
        col.addView(levelBtn, wide(8))
        col.addView(heightBtn, wide(8))
        col.addView(vibeBtn, wide(8))
        col.addView(voiceBtn, wide(8))
        col.addView(reset, wide(8))

        return ScrollView(this).apply {
            setBackgroundColor(ink)
            isVerticalScrollBarEnabled = false
            addView(col)
        }
    }

    private fun render() {
        countView.text = detector.count.toString()
        mainBtn.text = when (phase) {
            Phase.IDLE -> "시작"
            Phase.RUN -> "잠시 멈춤"
            Phase.PAUSE -> "계속"
            Phase.DONE -> "다시 하기"
        }
        voiceBtn.text = if (voice) "소리 켬" else "소리 끔"
        vibeBtn.text = if (vibe) "진동 켬" else "진동 끔"
        levelBtn.text = "민감도 $level / 5"
        targetBtn.text = "목표 $target"
        heightBtn.text = if (heightCheck) "서야 세기 켬" else "서야 세기 끔"
        statusView.text = when (phase) {
            Phase.IDLE -> "시작 누르고 합장"
            Phase.PAUSE -> "잠시 멈춤"
            Phase.DONE -> "${target}배를 마쳤습니다"
            Phase.RUN -> when (detector.state) {
                BowDetector.State.SETTLING -> "합장하고 서 주세요"
                BowDetector.State.UP -> "세는 중 · 합장"
                BowDetector.State.DOWN ->
                    if (detector.hasPressure) "엎드림 · ${-detector.dropCm}cm" else "세는 중 · 엎드림"
            }
        }
        val s = elapsedMs() / 1000
        timeView.text = String.format(Locale.US, "%02d:%02d · 남은 %d", s / 60, s % 60, maxOf(0, target - detector.count))
    }

    private fun elapsedMs() = runMs + if (phase == Phase.RUN) SystemClock.elapsedRealtime() - runFrom else 0L

    private val tick = object : Runnable {
        override fun run() {
            if (phase == Phase.RUN) { render(); ui.postDelayed(this, 500) }
        }
    }

    // ---------- 조작 ----------
    private fun onMain() {
        when (phase) {
            Phase.IDLE, Phase.PAUSE -> startRun()
            Phase.RUN -> pauseRun()
            Phase.DONE -> { resetAll(); startRun() }
        }
    }

    private fun startRun() {
        val acc = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (acc == null) { statusView.text = "가속도 센서가 없습니다"; return }
        phase = Phase.RUN
        runFrom = SystemClock.elapsedRealtime()
        detector.begin(SystemClock.elapsedRealtime())
        sensors.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME)
        sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        wakeLock?.let { if (!it.isHeld) it.acquire(2 * 60 * 60 * 1000L) }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buzz(40)
        ui.removeCallbacks(tick); ui.post(tick)
        render()
    }

    private fun stopSensing() {
        sensors.unregisterListener(this)
        wakeLock?.let { if (it.isHeld) it.release() }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ui.removeCallbacks(tick)
    }

    private fun pauseRun() {
        runMs = elapsedMs()
        phase = Phase.PAUSE
        stopSensing()
        render()
    }

    private fun resetAll() {
        stopSensing()
        phase = Phase.IDLE
        runMs = 0L
        detector.count = 0
        tts?.stop()
        render()
    }

    private fun setTarget(n: Int) {
        target = n.coerceIn(1, 9999)
        prefs.edit().putInt("target", target).apply()
        render()
    }

    private fun adjust(delta: Int) {
        detector.count = maxOf(0, detector.count + delta)
        render()
    }

    private fun finish108() {
        runMs = elapsedMs()
        phase = Phase.DONE
        stopSensing()
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400, 200, 800), -1))
        say("${koNum(target)}배를 마쳤습니다")
        render()
    }

    // ---------- 센서 ----------
    override fun onSensorChanged(e: SensorEvent) {
        if (phase != Phase.RUN) return
        if (e.sensor.type == Sensor.TYPE_PRESSURE) {
            detector.onPressure(e.values[0], e.timestamp / 1_000_000L)
            return
        }
        val before = detector.state
        when (detector.onAccel(e.values[0], e.values[1], e.values[2], e.timestamp / 1_000_000L)) {
            BowDetector.Event.READY -> {
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 70, 90, 70), -1))
                say("시작합니다")
                render()
            }
            BowDetector.Event.COUNT -> {
                if (detector.count >= target) finish108()
                else {
                    if (vibe) buzz(if (detector.count % 10 == 0) 250 else 60)
                    say(koNum(detector.count))
                    render()
                }
            }
            BowDetector.Event.RELEARN -> { buzz(150); render() }
            BowDetector.Event.NONE -> if (before != detector.state) render()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ---------- 진동과 소리 ----------
    private fun buzz(ms: Long) = vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))

    private fun say(text: String) {
        if (voice && ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "bae108")
    }

    private fun koNum(n: Int): String {
        val ones = arrayOf("", "하나", "둘", "셋", "넷", "다섯", "여섯", "일곱", "여덟", "아홉")
        val tens = arrayOf("", "열", "스물", "서른", "마흔", "쉰", "예순", "일흔", "여든", "아흔")
        if (n <= 0 || n >= 200) return n.toString()
        val r = n % 100
        return (if (n >= 100) "백" else "") + tens[r / 10] + ones[r % 10]
    }

    override fun onDestroy() {
        stopSensing()
        tts?.shutdown()
        super.onDestroy()
    }
}
