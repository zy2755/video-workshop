package com.example.videoeditor.core.ffmpeg

class ProgressTracker {
    private var maxValue: Float = 0f

    fun update(value: Float): Float {
        val clamped = value.coerceIn(0f, 1f)
        if (clamped > maxValue) {
            maxValue = clamped
        }
        return maxValue
    }

    fun current(): Float = maxValue

    fun reset() {
        maxValue = 0f
    }
}

object ProgressMath {
    fun overall(
        completedWeight: Double,
        currentWeight: Double,
        currentFraction: Double,
        totalWeight: Double
    ): Float {
        if (totalWeight <= 0.0) return 0f
        val fraction = currentFraction.coerceIn(0.0, 1.0)
        val value = (completedWeight + currentWeight * fraction) / totalWeight
        return value.coerceIn(0.0, 1.0).toFloat()
    }
}
