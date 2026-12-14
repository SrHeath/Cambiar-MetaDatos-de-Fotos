package com.fechafoto.app.data

import com.fechafoto.app.model.BatchDateMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class DateTimeCalculatorTest {

    @Test
    fun formatExifDateTimeAndOffset_handlesNegativeAndUtcOffsets() {
        val local = ZonedDateTime.of(2024, 5, 10, 15, 30, 45, 0, ZoneOffset.ofHours(-4))
        assertEquals("2024:05:10 15:30:45", DateTimeCalculator.formatExifDateTime(local))
        assertEquals("-04:00", DateTimeCalculator.formatExifOffset(local))
        assertEquals("2024:05:10", DateTimeCalculator.formatExifGpsDateUtc(local))
        assertEquals("19:30:45", DateTimeCalculator.formatExifGpsTimeUtc(local))

        val utc = ZonedDateTime.of(2024, 5, 10, 8, 5, 0, 0, ZoneOffset.UTC)
        assertEquals("+00:00", DateTimeCalculator.formatExifOffset(utc))
    }

    @Test
    fun parseExifDateTime_parsesValidAndRejectsInvalid() {
        val fallback = ZoneOffset.ofHours(-4)
        val parsed = DateTimeCalculator.parseExifDateTime("2023:11:25 09:15:00", "-05:00", fallback)
        assertEquals(
            ZonedDateTime.of(2023, 11, 25, 9, 15, 0, 0, ZoneOffset.ofHours(-5)),
            parsed,
        )

        val parsedNoOffset = DateTimeCalculator.parseExifDateTime("2023:11:25 09:15:00", null, fallback)
        assertEquals(
            ZonedDateTime.of(2023, 11, 25, 9, 15, 0, 0, fallback),
            parsedNoOffset,
        )

        assertNull(DateTimeCalculator.parseExifDateTime("0000:00:00 00:00:00", null, fallback))
        assertNull(DateTimeCalculator.parseExifDateTime("", null, fallback))
        assertNull(DateTimeCalculator.parseExifDateTime(null, null, fallback))
    }

    @Test
    fun computeTargetDates_sameDateMode_assignsIdenticalTarget() {
        val base = ZonedDateTime.of(2023, 8, 12, 14, 0, 0, 0, ZoneOffset.ofHours(-4))
        val result = DateTimeCalculator.computeTargetDates(
            originalDates = listOf(null, null, null),
            baseTarget = base,
            mode = BatchDateMode.SAME_DATE,
            stepSeconds = 60L,
        )
        assertEquals(listOf(base, base, base), result)
    }

    @Test
    fun computeTargetDates_sequentialMode_addsFixedStep() {
        val base = ZonedDateTime.of(2023, 8, 12, 14, 0, 0, 0, ZoneOffset.ofHours(-4))
        val result = DateTimeCalculator.computeTargetDates(
            originalDates = listOf(null, null, null),
            baseTarget = base,
            mode = BatchDateMode.SEQUENTIAL,
            stepSeconds = 300L, // 5 minutes
        )
        assertEquals(
            listOf(base, base.plusMinutes(5), base.plusMinutes(10)),
            result,
        )
    }

    @Test
    fun computeTargetDates_preserveIntervalsMode_maintainsOriginalGaps() {
        val zone = ZoneId.of("UTC")
        val orig1 = ZonedDateTime.of(2026, 12, 14, 10, 0, 0, 0, zone)
        val orig2 = ZonedDateTime.of(2026, 12, 14, 10, 12, 30, 0, zone)
        val orig3 = ZonedDateTime.of(2026, 12, 14, 11, 5, 0, 0, zone)

        val base = ZonedDateTime.of(2024, 3, 1, 18, 0, 0, 0, zone)
        val result = DateTimeCalculator.computeTargetDates(
            originalDates = listOf(orig1, orig2, orig3),
            baseTarget = base,
            mode = BatchDateMode.PRESERVE_INTERVALS,
            stepSeconds = 60L,
        )

        assertEquals(
            listOf(
                base,
                base.plusMinutes(12).plusSeconds(30),
                base.plusHours(1).plusMinutes(5),
            ),
            result,
        )
    }

    @Test
    fun buildOutputFileName_formatsSingleAndBatchNames() {
        val target = ZonedDateTime.of(2024, 5, 10, 15, 30, 0, 0, ZoneOffset.UTC)

        assertEquals(
            "IMG_20240510_153000.jpg",
            DateTimeCalculator.buildOutputFileName(
                originalName = "PXL_20261214.jpg",
                targetDateTime = target,
                extension = "jpg",
                renameWithNewDate = true,
                index = 0,
                totalCount = 1,
            ),
        )

        assertEquals(
            "IMG_20240510_153000_02.jpg",
            DateTimeCalculator.buildOutputFileName(
                originalName = "PXL_20261214.jpg",
                targetDateTime = target,
                extension = "jpg",
                renameWithNewDate = true,
                index = 1,
                totalCount = 3,
            ),
        )

        assertEquals(
            "vacaciones_copia.png",
            DateTimeCalculator.buildOutputFileName(
                originalName = "vacaciones.png",
                targetDateTime = target,
                extension = "png",
                renameWithNewDate = false,
                index = 0,
                totalCount = 1,
            ),
        )
    }
}
