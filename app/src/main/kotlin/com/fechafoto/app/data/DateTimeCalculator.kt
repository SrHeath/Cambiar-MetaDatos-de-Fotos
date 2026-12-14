package com.fechafoto.app.data

import com.fechafoto.app.model.BatchDateMode
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object DateTimeCalculator {

    private val exifDateTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US)

    private val exifGpsDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy:MM:dd", Locale.US)

    private val exifGpsTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    private val fileNameDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)

    fun formatExifDateTime(dateTime: ZonedDateTime): String =
        dateTime.format(exifDateTimeFormatter)

    /**
     * Formats offset according to EXIF 2.31 OffsetTime specification ("+HH:mm" or "-HH:mm").
     * Converts "Z" to "+00:00" because EXIF parsers expect numeric offsets.
     */
    fun formatExifOffset(dateTime: ZonedDateTime): String {
        val id = dateTime.offset.id
        return if (id == "Z") "+00:00" else id
    }

    fun formatExifGpsDateUtc(dateTime: ZonedDateTime): String =
        dateTime.withZoneSameInstant(ZoneOffset.UTC).format(exifGpsDateFormatter)

    fun formatExifGpsTimeUtc(dateTime: ZonedDateTime): String =
        dateTime.withZoneSameInstant(ZoneOffset.UTC).format(exifGpsTimeFormatter)

    fun parseExifDateTime(
        rawDate: String?,
        rawOffset: String?,
        fallbackZone: ZoneId = ZoneId.systemDefault(),
    ): ZonedDateTime? {
        val cleaned = rawDate?.trim().orEmpty()
        if (cleaned.isEmpty() || cleaned.startsWith("0000:00:00")) {
            return null
        }

        val normalized = cleaned
            .replace('-', ':')
            .take(19)

        val localDateTime = runCatching {
            LocalDateTime.parse(normalized, exifDateTimeFormatter)
        }.getOrNull() ?: return null

        val zone: ZoneId = rawOffset
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.contains(" ") }
            ?.let { offsetStr ->
                runCatching { ZoneOffset.of(offsetStr) }.getOrNull()
            }
            ?: fallbackZone

        return ZonedDateTime.of(localDateTime, zone)
    }

    /**
     * Calculates the target ZonedDateTime for each selected photo according to the chosen batch mode.
     */
    fun computeTargetDates(
        originalDates: List<ZonedDateTime?>,
        baseTarget: ZonedDateTime,
        mode: BatchDateMode,
        stepSeconds: Long,
    ): List<ZonedDateTime> {
        if (originalDates.isEmpty()) return emptyList()
        if (originalDates.size == 1) return listOf(baseTarget)

        return when (mode) {
            BatchDateMode.SAME_DATE -> List(originalDates.size) { baseTarget }

            BatchDateMode.SEQUENTIAL -> {
                val safeStep = stepSeconds.coerceAtLeast(1L)
                originalDates.indices.map { index ->
                    baseTarget.plusSeconds(index * safeStep)
                }
            }

            BatchDateMode.PRESERVE_INTERVALS -> {
                val earliest = originalDates.filterNotNull().minByOrNull { it.toInstant() }
                if (earliest == null) {
                    // Fallback if none of the selected photos contain original timestamps
                    val safeStep = stepSeconds.coerceAtLeast(1L)
                    originalDates.indices.map { index ->
                        baseTarget.plusSeconds(index * safeStep)
                    }
                } else {
                    originalDates.mapIndexed { index, original ->
                        if (original != null) {
                            val delta = Duration.between(earliest.toInstant(), original.toInstant())
                            baseTarget.plus(delta)
                        } else {
                            baseTarget.plusSeconds(index.toLong())
                        }
                    }
                }
            }
        }
    }

    /**
     * Generates a clean output filename. Renaming with IMG_yyyyMMdd_HHmmss ensures galleries
     * that also inspect filenames show the updated date consistently.
     */
    fun buildOutputFileName(
        originalName: String,
        targetDateTime: ZonedDateTime,
        extension: String,
        renameWithNewDate: Boolean,
        index: Int,
        totalCount: Int,
    ): String {
        val cleanExt = extension.trim().trimStart('.').lowercase(Locale.US).ifEmpty { "jpg" }
        val suffix = if (totalCount > 1) {
            String.format(Locale.US, "_%02d", index + 1)
        } else {
            ""
        }

        return if (renameWithNewDate) {
            val stamp = targetDateTime.format(fileNameDateFormatter)
            "IMG_${stamp}${suffix}.${cleanExt}"
        } else {
            val baseName = originalName
                .substringBeforeLast('.')
                .replace(Regex("""[^\p{L}\p{N}_\- ]"""), "_")
                .trim()
                .ifEmpty { "foto" }
            "${baseName}_copia${suffix}.${cleanExt}"
        }
    }
}
