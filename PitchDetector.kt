package com.example.guitartuner

import kotlin.math.abs
import kotlin.math.min

/**
 * Определение основной частоты алгоритмом YIN
 * (de Cheveigné & Kawahara, 2002) с защитой от октавных ошибок.
 *
 * @param sampleRate частота дискретизации, Гц
 * @param windowSize размер окна анализа (отсчётов)
 * @param minFreq    нижняя граница поиска, Гц
 * @param maxFreq    верхняя граница поиска, Гц
 */
class PitchDetector(
    private val sampleRate: Int,
    windowSize: Int,
    minFreq: Float = 60f,
    maxFreq: Float = 1000f,
    private val threshold: Float = 0.15f
) {
    private val half = windowSize / 2
    private val tauMin = (sampleRate / maxFreq).toInt().coerceAtLeast(2)
    private val tauMax = min(half - 2, (sampleRate / minFreq).toInt())
    private val diff = FloatArray(tauMax + 2)

    init {
        require(half + tauMax + 1 <= windowSize) { "Окно слишком маленькое для minFreq" }
    }

    /**
     * Возвращает частоту в Гц или -1, если тон не найден.
     * [lo]/[hi] — необязательное сужение диапазона поиска (Гц),
     * когда известно, какая струна настраивается.
     */
    fun detect(x: FloatArray, lo: Float = 0f, hi: Float = 0f): Float {
        // 1. Разностная функция
        for (tau in 1..tauMax + 1) {
            var sum = 0f
            for (i in 0 until half) {
                val d = x[i] - x[i + tau]
                sum += d * d
            }
            diff[tau] = sum
        }

        // 2. Кумулятивная нормированная разностная функция
        diff[0] = 1f
        var running = 0f
        for (tau in 1..tauMax + 1) {
            running += diff[tau]
            diff[tau] = if (running > 0f) diff[tau] * tau / running else 1f
        }

        val a = if (hi > 0f) (sampleRate / hi).toInt().coerceIn(tauMin, tauMax) else tauMin
        val b = if (lo > 0f) ((sampleRate / lo).toInt() + 1).coerceIn(a, tauMax) else tauMax

        // 3. Первый провал ниже порога + спуск к локальному минимуму
        var tau = -1
        var t = a
        while (t <= b) {
            if (diff[t] < threshold) {
                while (t + 1 <= b && diff[t + 1] < diff[t]) t++
                tau = t
                break
            }
            t++
        }
        // Если порог не пройден — берём глобальный минимум, если он достаточно чёткий
        if (tau < 0) {
            var best = a
            for (k in a..b) if (diff[k] < diff[best]) best = k
            if (diff[best] < 0.35f) tau = best else return -1f
        }

        // 4. Защита от октавной ошибки: у толстых струн в микрофоне телефона
        //    основной тон слабый, и алгоритм может «услышать» октаву выше.
        //    Если на двойном периоде провал заметно глубже — берём его.
        val t2 = tau * 2
        if (t2 + 2 <= tauMax) {
            var m = t2 - 2
            for (k in t2 - 2..t2 + 2) if (diff[k] < diff[m]) m = k
            val inRange = lo <= 0f || sampleRate.toFloat() / m >= lo * 0.94f
            if (diff[m] < diff[tau] * 0.6f && inRange) tau = m
        }
        if (tau < 1 || tau + 1 > tauMax + 1) return sampleRate.toFloat() / tau

        // 5. Параболическая интерполяция для точности долей отсчёта
        val s0 = diff[tau - 1]
        val s1 = diff[tau]
        val s2 = diff[tau + 1]
        val denom = s0 - 2f * s1 + s2
        val betterTau = if (abs(denom) > 1e-12f) tau + (s0 - s2) / (2f * denom) else tau.toFloat()

        return sampleRate / betterTau
    }
}
