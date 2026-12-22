package io.github.jaewoneny.bae108

import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * 손목 가속도계로 절을 센다.
 *
 * 합장하고 선 자세의 손목 방향(중력 방향)을 기준으로 삼고,
 * 손이 바닥으로 내려가 방향이 크게 달라졌다가 다시 합장 자세로 돌아오면 1회로 센다.
 * 어느 손목에 차든, 시계를 어느 방향으로 차든 같은 방식으로 동작한다.
 */
class BowDetector {
    enum class State { SETTLING, UP, DOWN }
    enum class Event { NONE, READY, COUNT, RELEARN }

    var state = State.SETTLING
        private set
    var count = 0

    /** 기준 자세에서 이 각도만큼 벗어나면 손이 내려간 것으로 본다. 작을수록 예민하다. */
    var downDeg = 55f
    /** 켜면 기압 센서로 손목 높이를 봐서, 엎드린 뒤 똑바로 선 높이로 돌아왔을 때만 센다. */
    var useHeight = true
    val hasPressure get() = hasP
    /** 선 자세보다 손목이 얼마나 내려가 있는지(cm, 대략). */
    val dropCm get() = if (hasP && pRefSet) ((pSm - pRef) / HPA_PER_M * 100f).toInt() else 0

    private var pSm = 0f                   // 부드럽게 한 기압(hPa). 낮아질수록 높은 곳
    private var pRef = 0f                  // 합장하고 선 높이의 기압
    private var hasP = false
    private var pRefSet = false
    private var pAt = 0L
    private var maxDrop = 0f               // 이번 절에서 가장 많이 내려간 정도(hPa)

    private val upDeg = 30f          // 이 안쪽으로 돌아오면 다시 합장한 것(처음 버전과 같은 값)

    private val g = FloatArray(3)          // 저역 통과한 가속도 = 중력 방향
    private val ref = FloatArray(3)        // 합장 자세의 중력 방향(단위 벡터)
    private var hasG = false
    private var jitter = 0f                // 움직임 크기
    private var startAt = 0L
    private var stableSince = 0L
    private var farSince = 0L
    private var nearSince = 0L
    private var downAt = 0L
    private var calmSince = 0L
    private var lastCountAt = 0L

    /** 시작/재개: delayMs 동안은 손을 모을 시간을 준 뒤 기준 자세를 읽는다. */
    fun begin(nowMs: Long, delayMs: Long = SETTLE_DELAY_MS) {
        state = State.SETTLING
        hasG = false
        jitter = 0f
        startAt = nowMs + delayMs
        stableSince = 0L; farSince = 0L; nearSince = 0L
        hasP = false; pRefSet = false; maxDrop = 0f
    }

    fun onPressure(hPa: Float, t: Long) {
        if (!hasP) { pSm = hPa; hasP = true }
        else pSm += (1f - exp(-(t - pAt).coerceIn(1L, 2000L) / 300f)) * (hPa - pSm)
        pAt = t
    }

    fun onAccel(x: Float, y: Float, z: Float, t: Long): Event {
        if (!hasG) { g[0] = x; g[1] = y; g[2] = z; hasG = true }
        val dx = x - g[0]; val dy = y - g[1]; val dz = z - g[2]
        jitter += 0.1f * (sqrt(dx * dx + dy * dy + dz * dz) - jitter)
        g[0] += LP * dx; g[1] += LP * dy; g[2] += LP * dz
        val n = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])
        if (n < 1f) return Event.NONE
        val ux = g[0] / n; val uy = g[1] / n; val uz = g[2] / n

        if (state == State.SETTLING) {
            if (t < startAt) return Event.NONE
            if (jitter < STILL) {
                if (stableSince == 0L) stableSince = t
                if (t - stableSince >= STILL_MS) {
                    ref[0] = ux; ref[1] = uy; ref[2] = uz
                    if (hasP) { pRef = pSm; pRefSet = true }
                    state = State.UP
                    farSince = 0L; nearSince = 0L
                    lastCountAt = t - MIN_CYCLE_MS
                    return Event.READY
                }
            } else stableSince = 0L
            return Event.NONE
        }

        val dot = (ux * ref[0] + uy * ref[1] + uz * ref[2]).coerceIn(-1f, 1f)
        val angle = Math.toDegrees(acos(dot).toDouble()).toFloat()

        if (hasP && !pRefSet) { pRef = pSm; pRefSet = true }
        val still = angle < ADAPT_DEG && jitter < STILL

        if (state == State.UP) {
            if (pRefSet) {                                       // 선 높이 = 가장 높은 곳. 더 높아지면 바로, 낮아지면 아주 천천히 따라간다
                if (pSm < pRef) pRef += 0.2f * (pSm - pRef)
                else if (still) pRef += 0.002f * (pSm - pRef)
            }
            if (angle > downDeg) {
                if (farSince == 0L) farSince = t
                if (t - farSince >= HOLD_DOWN_MS) { state = State.DOWN; downAt = t; nearSince = 0L; maxDrop = 0f; calmSince = 0L }
            } else {
                farSince = 0L
                if (angle < ADAPT_DEG && jitter < STILL) {      // 합장 자세가 조금씩 달라지는 것을 따라간다
                    ref[0] += 0.01f * (ux - ref[0]); ref[1] += 0.01f * (uy - ref[1]); ref[2] += 0.01f * (uz - ref[2])
                    val rn = sqrt(ref[0] * ref[0] + ref[1] * ref[1] + ref[2] * ref[2])
                    if (rn > 0f) { ref[0] /= rn; ref[1] /= rn; ref[2] /= rn }
                }
            }
        } else {
            if (pRefSet && pSm - pRef > maxDrop) maxDrop = pSm - pRef
            // 고두례처럼 엎드린 채 합장하는 것은 세지 않는다: 충분히 내려갔다가 선 높이로 돌아와야 한다
            val heightOk = !useHeight || !pRefSet || (maxDrop > DESCENT_HPA && pSm - pRef < STAND_HPA)
            if (angle < upDeg) {
                if (nearSince == 0L) nearSince = t
                if (heightOk && t - nearSince >= HOLD_MS && t - lastCountAt >= MIN_CYCLE_MS) {
                    state = State.UP; farSince = 0L; lastCountAt = t
                    count++
                    return Event.COUNT
                }
            } else {
                nearSince = 0L
                // 시작 버튼을 누르던 자세가 기준으로 잡힌 경우를 바로잡는다:
                // 내려간 적 없이 선 높이에서 가만히 있으면 지금 자세가 합장 자세다(세지는 않는다).
                if (jitter < STILL) { if (calmSince == 0L) calmSince = t } else calmSince = 0L
                val standingStill = calmSince != 0L &&
                    (if (pRefSet) maxDrop < STAND_HPA * 0.6f && t - calmSince >= REBASE_MS else t - calmSince >= 2500L)
                if (standingStill) {
                    ref[0] = ux; ref[1] = uy; ref[2] = uz
                    if (pRefSet) pRef = pSm
                    state = State.UP; farSince = 0L
                    return Event.READY
                }
                if (t - downAt > RELEARN_MS) {                  // 너무 오래 돌아오지 않으면 기준 자세를 다시 읽는다
                    begin(t, 0L)
                    return Event.RELEARN
                }
            }
        }
        return Event.NONE
    }

    companion object {
        const val SETTLE_DELAY_MS = 300L       // 시작 버튼을 누른 손의 흔들림만 건너뛴다
        private const val LP = 0.15f          // 50Hz 기준 약 0.13초
        private const val STILL = 1.5f        // m/s^2, 이보다 흔들림이 작으면 가만히 있는 것
        private const val STILL_MS = 500L
        private const val REBASE_MS = 1500L     // 선 높이에서 이만큼 가만히 있으면 그 자세를 합장 자세로 다시 잡는다
        private const val ADAPT_DEG = 20f
        private const val HOLD_MS = 300L
        private const val HOLD_DOWN_MS = 300L // 손이 내려간 상태가 이만큼 이어져야 엎드림으로 본다
        private const val MIN_CYCLE_MS = 1500L
        private const val RELEARN_MS = 15000L
        private const val HPA_PER_M = 0.12f     // 높이 1m에 기압 약 0.12hPa
        private const val STAND_HPA = 0.05f     // 선 높이에서 약 40cm 안쪽이면 일어선 것
        private const val DESCENT_HPA = 0.08f   // 약 65cm 넘게 내려갔어야 절로 친다
    }
}
