package com.example

import com.example.data.CustomSketchIcon
import com.example.data.DefaultRoutines
import com.example.data.RoutineBackupCodec
import com.example.domain.EmojiIconCodec
import com.example.timer.ActiveTimerSessionStore
import com.example.timer.PersistedTimerSession
import com.example.ui.theme.RoutinePalettes
import com.example.viewmodel.SavedStepProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NewFeaturesUnitTest {

    @Test
    fun persistedTimerRecalculatesWallClockAcrossPhoneRestart() {
        val routine = DefaultRoutines.morningPreschool("user_1")
        val t0 = 1_750_000_000_000L
        val session = PersistedTimerSession(
            routine = routine,
            currentSegmentIndex = 1,
            currentSegmentActiveItemCount = 1,
            totalMillisInSegment = 300_000L, // 5 min
            segmentEndEpochMillis = t0 + 180_000L, // 3 min left at t0
            pausedRemainingMillis = 0L,
            pausedOvertimeMillis = 0L,
            isRunning = true,
            isMuted = false,
            routineStartEpochMillis = t0 - 120_000L,
            pauseStartedEpochMillis = null,
            totalPausedMillis = 0L,
            effectiveTargetEpochMillis = t0 + 1_800_000L,
            completedSegmentIds = setOf(routine.segments.first().segmentId),
            savedProgressBySegmentId = mapOf(
                routine.segments[2].segmentId to SavedStepProgress(
                    remainingMillis = 60_000L,
                    overtimeMillis = 0L,
                    totalMillis = 120_000L
                )
            ),
            segmentOvertimeMillisById = mapOf(routine.segments.first().segmentId to 15_000L),
            warningPlayedSegmentId = null,
            overtimeChimePlayedSegmentId = null,
            priorTreeOnTime = 4,
            priorTreeTotal = 5,
            sessionOwnerId = "user_1",
            isCloudMode = true,
            savedAtEpochMillis = t0
        )

        // Phone restarted and came back 2 minutes later -> 1 minute remaining
        val after2Min = ActiveTimerSessionStore.recalculateTiming(session, t0 + 120_000L)
        assertEquals(60_000L, after2Min.remainingMillis)
        assertEquals(0L, after2Min.overtimeMillis)

        // Phone stayed off 5 minutes -> 2 minutes into overtime
        val after5Min = ActiveTimerSessionStore.recalculateTiming(session, t0 + 300_000L)
        assertEquals(0L, after5Min.remainingMillis)
        assertEquals(120_000L, after5Min.overtimeMillis)

        // Paused session keeps exact paused duration even after 10 minutes
        val pausedSession = session.copy(
            isRunning = false,
            pausedRemainingMillis = 95_000L,
            pausedOvertimeMillis = 0L
        )
        val after10MinPaused = ActiveTimerSessionStore.recalculateTiming(pausedSession, t0 + 600_000L)
        assertEquals(95_000L, after10MinPaused.remainingMillis)
        assertEquals(0L, after10MinPaused.overtimeMillis)

        // Encode/decode + file round-trip
        val tempFile = File.createTempFile("active_timer_test_", ".json")
        try {
            val store = ActiveTimerSessionStore(tempFile)
            store.save(session)
            val restored = store.load(nowEpochMillis = t0 + 120_000L)
            assertNotNull(restored)
            assertEquals(routine.title, restored!!.routine.title)
            assertEquals(1, restored.currentSegmentIndex)
            assertEquals(session.segmentEndEpochMillis, restored.segmentEndEpochMillis)
            assertEquals(session.completedSegmentIds, restored.completedSegmentIds)
            assertEquals(60_000L, restored.savedProgressBySegmentId[routine.segments[2].segmentId]?.remainingMillis)
            assertEquals(15_000L, restored.segmentOvertimeMillisById[routine.segments.first().segmentId])
            store.clear()
            assertNull(store.load(nowEpochMillis = t0 + 120_000L))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun parentRoutineThemeMapsToExpectedDefaultCardColor() {
        assertEquals("tangerine", RoutinePalettes.defaultSegmentColorKeyFor("sunrise"))
        assertEquals("periwinkle", RoutinePalettes.defaultSegmentColorKeyFor("twilight"))
        assertEquals("mint", RoutinePalettes.defaultSegmentColorKeyFor("meadow"))
        assertEquals("sky", RoutinePalettes.defaultSegmentColorKeyFor("ocean"))
        assertEquals("berry", RoutinePalettes.defaultSegmentColorKeyFor("berry"))
        assertEquals("gold", RoutinePalettes.defaultSegmentColorKeyFor("sunshine"))
        assertEquals("mint", RoutinePalettes.defaultSegmentColorKeyFor("unknown_key"))
    }

    @Test
    fun emojiIconCodecHandlesNativeColoredAndComplexUnicodeWithinFirestoreLimit() {
        val nativeDino = EmojiIconCodec.encode("🦕", null)
        assertEquals("emoji_🦕", nativeDino)
        val parsedNative = EmojiIconCodec.parse(nativeDino!!)
        assertEquals("🦕", parsedNative?.emoji)
        assertNull(parsedNative?.fontColorKey)

        val coloredHeart = EmojiIconCodec.encode("♥", "coral")
        assertEquals("emojic_coral:♥", coloredHeart)
        val parsedColored = EmojiIconCodec.parse(coloredHeart!!)
        assertEquals("♥", parsedColored?.emoji)
        assertEquals("coral", parsedColored?.fontColorKey)

        val cardTintedStar = EmojiIconCodec.encode("★ extra text", "card")
        assertEquals("emojic_card:★", cardTintedStar)

        // Multi-codepoint ZWJ family/astronaut emoji stays intact as one grapheme & <= 40 chars
        val astronaut = EmojiIconCodec.encode("👩‍🚀🚀", "periwinkle")
        assertNotNull(astronaut)
        assertTrue(astronaut!!.length <= EmojiIconCodec.MAX_ICON_KEY_LENGTH)
        val parsedAstro = EmojiIconCodec.parse(astronaut)
        assertEquals("👩‍🚀", parsedAstro?.emoji)
        assertEquals("periwinkle", parsedAstro?.fontColorKey)
    }

    @Test
    fun customIconsJsonPackAndSingleExportDecodeCleanly() {
        val icons = listOf(
            CustomSketchIcon(id = "drw_cat123", userId = "u1", label = "Kitty", strokesData = "coral,2:100,200;400,600"),
            CustomSketchIcon(id = "img_pup456", userId = "u1", label = "Puppy", strokesData = "img_webp:AAAA")
        )
        val packJson = RoutineBackupCodec.encodeCustomIconsOnly(icons)
        val decodedPack = RoutineBackupCodec.decodeCustomIconsOnly(packJson, "u2")
        assertEquals(2, decodedPack.size)
        assertEquals("Kitty", decodedPack[0].label)
        assertEquals("u2", decodedPack[0].userId)
        assertEquals("img_webp:AAAA", decodedPack[1].strokesData)

        // Single icon JSON export/import also works
        val singleJson = RoutineBackupCodec.encodeCustomIconsOnly(listOf(icons.first()))
        val decodedSingle = RoutineBackupCodec.decodeCustomIconsOnly(singleJson, "u3")
        assertEquals(1, decodedSingle.size)
        assertEquals("drw_cat123", decodedSingle[0].id)
    }

    @Test
    fun skippedStepsAreBypassedAndExcludedFromRemainingScheduleBudget() {
        val routine = DefaultRoutines.bedtimeRoutine("user_1")
        val secondId = routine.segments[1].segmentId
        val thirdId = routine.segments[2].segmentId

        // Earliest unfinished skips completed AND skipped segments
        val nextIdx = com.example.domain.TreeGrowthEngine.findEarliestUnfinishedIndex(
            segments = routine.segments,
            completedIds = setOf(routine.segments[0].segmentId),
            trimmedIds = emptySet(),
            skippedIds = setOf(secondId)
        )
        assertEquals(2, nextIdx)

        // Skipping a step frees time budget so flexible steps remain untouched
        val schedule = com.example.domain.TreeGrowthEngine.computeFlexSchedule(
            segments = routine.segments,
            currentIndex = 0,
            remainingCurrentSegmentSeconds = routine.segments[0].durationSeconds,
            completedIds = emptySet(),
            secondsUntilTargetDeadline = routine.totalDurationSeconds - routine.segments[1].durationSeconds,
            skippedIds = setOf(secondId)
        )
        assertTrue(schedule.trimmedSegmentIds.isEmpty())
        assertTrue(secondId !in schedule.trimmedSegmentIds)
        assertTrue(thirdId !in schedule.trimmedSegmentIds)
    }

    @Test
    fun persistedTimerRoundTripsSkippedStepsAndLiveRoutineChangesFlag() {
        val routine = DefaultRoutines.morningPreschool("user_1")
        val t0 = 1_750_000_000_000L
        val skippedId = routine.segments.last().segmentId
        val session = PersistedTimerSession(
            routine = routine,
            currentSegmentIndex = 0,
            currentSegmentActiveItemCount = 1,
            totalMillisInSegment = 180_000L,
            segmentEndEpochMillis = t0 + 180_000L,
            pausedRemainingMillis = 0L,
            pausedOvertimeMillis = 0L,
            isRunning = true,
            isMuted = false,
            routineStartEpochMillis = t0,
            pauseStartedEpochMillis = null,
            totalPausedMillis = 0L,
            effectiveTargetEpochMillis = null,
            completedSegmentIds = emptySet(),
            skippedSegmentIds = setOf(skippedId),
            hasLiveRoutineChanges = true,
            savedProgressBySegmentId = emptyMap(),
            segmentOvertimeMillisById = emptyMap(),
            warningPlayedSegmentId = null,
            overtimeChimePlayedSegmentId = null,
            priorTreeOnTime = 2,
            priorTreeTotal = 2,
            sessionOwnerId = "user_1",
            isCloudMode = false,
            savedAtEpochMillis = t0
        )

        val tempFile = File.createTempFile("active_timer_live_edit_", ".json")
        try {
            val store = ActiveTimerSessionStore(tempFile)
            store.save(session)
            val restored = store.load(nowEpochMillis = t0 + 30_000L)
            assertNotNull(restored)
            assertEquals(setOf(skippedId), restored!!.skippedSegmentIds)
            assertTrue(restored.hasLiveRoutineChanges)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun christmasTreeStagesProvideDistinctFestiveArtwork() {
        com.example.domain.TreeStage.entries.forEach { stage ->
            val normal = stage.illustrationFor(isChristmas = false)
            val festive = stage.illustrationFor(isChristmas = true)
            assertEquals(stage.illustrationRes, normal)
            assertTrue("Expected distinct Christmas artwork for $stage", normal != festive)
        }
    }
}

