package com.example.guitartuner

import kotlin.math.abs
import kotlin.math.min

/**
 * Определение основной частоты алгоритмом YIN
 * (de Cheveigné & Kawahara, 2002).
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
    maxFreq: Float = 1200f,
    private val threshold: Float = 0.15f
) {
    private val half = windowSize / 2
    private val tauMin = (sampleRate / maxFreq).toInt().coerceAtLeast(2)
    private val tauMax = min(half - 2, (sampleRate / minFreq).toInt())
    private val diff = FloatArray(tauMax + 2)

    init {
        require(half + tauMax + 1 <= windowSize) { "Окно слишком маленькое для minFreq" }
    }

    /** Возвращает частоту в Гц или -1, если тон не найден. */
    fun detect(x: FloatArray): Float {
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

        // 3. Абсолютный порог + спуск к локальному минимуму
        var tau = -1
        var t = tauMin
        while (t <= tauMax) {
            if (diff[t] < threshold) {
                while (t + 1 <= tauMax && diff[t + 1] < diff[t]) t++
                tau = t
                break
            }
            t++
        }
        if (tau < 1) return -1f

        // 4. Параболическая интерполяция для точности долей отсчёта
        val s0 = diff[tau - 1]
        val s1 = diff[tau]
        val s2 = diff[tau + 1]
        val denom = s0 - 2f * s1 + s2
        val betterTau = if (abs(denom) > 1e-9f) tau + (s0 - s2) / (2f * denom) else tau.toFloat()

        return sampleRate / betterTau
    }
}
