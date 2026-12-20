package com.example.videoeditor

import com.example.videoeditor.core.ffmpeg.ProgressMath
import com.example.videoeditor.core.ffmpeg.ProgressTracker
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressTrackerTest {

    @Test
    fun trackerNeverMovesBackwards() {
        val tracker = ProgressTracker()
        assertEquals(0.2f, tracker.update(0.2f), 0.0001f)
        assertEquals(0.6f, tracker.update(0.6f), 0.0001f)
        assertEquals(0.6f, tracker.update(0.4f), 0.0001f)
        assertEquals(1f, tracker.update(2f), 0.0001f)
        assertEquals(1f, tracker.update(0.1f), 0.0001f)
    }

    @Test
    fun trackerClampsNegativeAndResets() {
        val tracker = ProgressTracker()
        assertEquals(0f, tracker.update(-0.5f), 0.0001f)
        assertEquals(0.5f, tracker.update(0.5f), 0.0001f)
        tracker.reset()
        assertEquals(0f, tracker.current(), 0.0001f)
        assertEquals(0.3f, tracker.update(0.3f), 0.0001f)
    }

    @Test
    fun weightedProgressCombinesStages() {
        val overall = ProgressMath.overall(
            completedWeight = 50.0,
            currentWeight = 50.0,
            currentFraction = 0.5,
            totalWeight = 100.0
        )
        assertEquals(0.75f, overall, 0.0001f)
    }

    @Test
    fun weightedProgressHandlesEdgeCases() {
        assertEquals(
            0f,
            ProgressMath.overall(0.0, 10.0, 0.5, 0.0),
            0.0001f
        )
        assertEquals(
            0f,
            ProgressMath.overall(0.0, 10.0, -1.0, 10.0),
            0.0001f
        )
        assertEquals(
            1f,
            ProgressMath.overall(10.0, 10.0, 5.0, 20.0),
            0.0001f
        )
    }
}
