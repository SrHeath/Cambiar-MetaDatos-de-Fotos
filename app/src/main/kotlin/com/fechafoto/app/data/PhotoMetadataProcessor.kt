package com.fechafoto.app.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.fechafoto.app.model.SavePhotoResult
import com.fechafoto.app.model.SelectedPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID

class PhotoMetadataProcessor(
    private val context: Context,
) {
    private val contentResolver = context.contentResolver

    suspend fun inspectPhotos(uris: List<Uri>): List<SelectedPhoto> = withContext(Dispatchers.IO) {
        uris.map { uri -> inspectSinglePhoto(uri) }
    }

    private fun inspectSinglePhoto(uri: Uri): SelectedPhoto {
        var displayName = "foto.jpg"
        var sizeBytes = 0L

        runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                        displayName = cursor.getString(nameIndex)
                    }
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        sizeBytes = cursor.getLong(sizeIndex)
                    }
                }
            }
        }

        val mimeType = resolveMimeType(uri, displayName)
        var originalDate: ZonedDateTime? = null
        var cameraModel: String? = null

        runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                originalDate = extractExifDate(exif)
                val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
                val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
                cameraModel = when {
                    model.isEmpty() && make.isEmpty() -> null
                    model.startsWith(make, ignoreCase = true) -> model
                    make.isEmpty() -> model
                    else -> "$make $model"
                }
            }
        }

        if (originalDate == null) {
            originalDate = queryMediaStoreDate(uri)
        }

        val willConvertToJpeg = !supportsDirectExifWrite(mimeType)

        return SelectedPhoto(
            uri = uri,
            displayName = displayName,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            originalDateTaken = originalDate,
            cameraModel = cameraModel,
            willConvertToJpeg = willConvertToJpeg,
        )
    }

    suspend fun saveCopiesWithNewDate(
        photos: List<SelectedPhoto>,
        targetDates: List<ZonedDateTime>,
        renameWithNewDate: Boolean,
        albumFolderName: String = DEFAULT_ALBUM_FOLDER,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): List<SavePhotoResult> = withContext(Dispatchers.IO) {
        val results = mutableListOf<SavePhotoResult>()
        val total = photos.size

        photos.forEachIndexed { index, photo ->
            val targetDate = targetDates.getOrElse(index) {
                targetDates.lastOrNull() ?: ZonedDateTime.now()
            }
            val result = processSinglePhoto(
                photo = photo,
                targetDateTime = targetDate,
                renameWithNewDate = renameWithNewDate,
                albumFolderName = albumFolderName,
                index = index,
                totalCount = total,
            )
            results.add(result)
            onProgress(index + 1, total)
        }

        results
    }

    private fun processSinglePhoto(
        photo: SelectedPhoto,
        targetDateTime: ZonedDateTime,
        renameWithNewDate: Boolean,
        albumFolderName: String,
        index: Int,
        totalCount: Int,
    ): SavePhotoResult {
        val tempDir = File(context.cacheDir, "metafoto_tmp").apply { mkdirs() }
        val tempToken = UUID.randomUUID().toString()
        var workingFile: File? = null
        var convertedToJpeg = false

        return try {
            val directSupported = supportsDirectExifWrite(photo.mimeType)
            var outputMimeType = photo.mimeType
            var outputExtension = extensionForMimeType(photo.mimeType)

            if (directSupported) {
                val candidate = File(tempDir, "copy_${tempToken}.${outputExtension}")
                copyUriToFile(photo.uri, candidate)
                workingFile = candidate

                try {
                    writeExifDateTags(candidate, targetDateTime)
                } catch (_: Exception) {
                    // Fallback: some PNG/WebP variants reject in-place EXIF writes; convert to high-quality JPEG.
                    val fallbackJpeg = File(tempDir, "conv_${tempToken}.jpg")
                    convertToJpegPreservingMetadata(photo.uri, fallbackJpeg)
                    writeExifDateTags(fallbackJpeg, targetDateTime)
                    candidate.delete()
                    workingFile = fallbackJpeg
                    outputMimeType = MIME_JPEG
                    outputExtension = "jpg"
                    convertedToJpeg = true
                }
            } else {
                val convertedFile = File(tempDir, "conv_${tempToken}.jpg")
                convertToJpegPreservingMetadata(photo.uri, convertedFile)
                writeExifDateTags(convertedFile, targetDateTime)
                workingFile = convertedFile
                outputMimeType = MIME_JPEG
                outputExtension = "jpg"
                convertedToJpeg = true
            }

            val finalTempFile = requireNotNull(workingFile) { "No se pudo preparar el archivo temporal." }
            val epochMillis = targetDateTime.toInstant().toEpochMilli()
            finalTempFile.setLastModified(epochMillis)

            val outputFileName = DateTimeCalculator.buildOutputFileName(
                originalName = photo.displayName,
                targetDateTime = targetDateTime,
                extension = outputExtension,
                renameWithNewDate = renameWithNewDate,
                index = index,
                totalCount = totalCount,
            )

            val savedUri = saveFileToGallery(
                sourceFile = finalTempFile,
                fileName = outputFileName,
                mimeType = outputMimeType,
                albumFolderName = albumFolderName,
                epochMillis = epochMillis,
            )

            SavePhotoResult(
                sourceUri = photo.uri,
                sourceName = photo.displayName,
                savedUri = savedUri,
                savedFileName = outputFileName,
                appliedDateTime = targetDateTime,
                convertedToJpeg = convertedToJpeg,
            )
        } catch (e: Exception) {
            SavePhotoResult(
                sourceUri = photo.uri,
                sourceName = photo.displayName,
                savedUri = null,
                savedFileName = null,
                appliedDateTime = targetDateTime,
                convertedToJpeg = convertedToJpeg,
                errorMessage = e.localizedMessage ?: "Error al guardar la copia",
            )
        } finally {
            workingFile?.delete()
        }
    }

    private fun copyUriToFile(uri: Uri, destination: File) {
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("No se pudo abrir la foto original.")
        input.use { src ->
            FileOutputStream(destination).use { dst ->
                src.copyTo(dst)
                dst.flush()
            }
        }
    }

    private fun convertToJpegPreservingMetadata(sourceUri: Uri, destinationJpeg: File) {
        val sourceExifTags = mutableMapOf<String, String>()
        var orientation = ExifInterface.ORIENTATION_NORMAL

        runCatching {
            contentResolver.openInputStream(sourceUri)?.use { stream ->
                val srcExif = ExifInterface(stream)
                orientation = srcExif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
                PRESERVABLE_EXIF_TAGS.forEach { tag ->
                    srcExif.getAttribute(tag)?.let { value ->
                        sourceExifTags[tag] = value
                    }
                }
            }
        }

        val bitmap = decodeBitmapWithOrientation(sourceUri, orientation)
            ?: throw IOException("No se pudo decodificar la imagen para convertirla a JPG.")

        try {
            FileOutputStream(destinationJpeg).use { out ->
                val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                if (!ok) throw IOException("Falló la compresión a JPG.")
                out.flush()
            }
        } finally {
            bitmap.recycle()
        }

        if (sourceExifTags.isNotEmpty()) {
            runCatching {
                val destExif = ExifInterface(destinationJpeg)
                sourceExifTags.forEach { (tag, value) ->
                    destExif.setAttribute(tag, value)
                }
                destExif.setAttribute(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL.toString(),
                )
                destExif.saveAttributes()
            }
        }
    }

    private fun decodeBitmapWithOrientation(uri: Uri, orientation: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return runCatching {
                val source = ImageDecoder.createSource(contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()
        }

        val rawBitmap = contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: return null

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return rawBitmap
        }

        val rotated = Bitmap.createBitmap(
            rawBitmap,
            0,
            0,
            rawBitmap.width,
            rawBitmap.height,
            matrix,
            true,
        )
        if (rotated != rawBitmap) {
            rawBitmap.recycle()
        }
        return rotated
    }

    private fun writeExifDateTags(file: File, targetDateTime: ZonedDateTime) {
        val exif = ExifInterface(file)
        val formattedDate = DateTimeCalculator.formatExifDateTime(targetDateTime)
        val formattedOffset = DateTimeCalculator.formatExifOffset(targetDateTime)

        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, formattedDate)
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, formattedDate)
        exif.setAttribute(ExifInterface.TAG_DATETIME, formattedDate)

        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, formattedOffset)
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, formattedOffset)
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, formattedOffset)

        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, "000")
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME_DIGITIZED, "000")
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, "000")

        // Keep GPS timestamps aligned if the photo already contained GPS metadata
        val hasGpsDate = !exif.getAttribute(ExifInterface.TAG_GPS_DATESTAMP).isNullOrBlank()
        val hasGpsTime = !exif.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP).isNullOrBlank()
        if (hasGpsDate || hasGpsTime) {
            exif.setAttribute(
                ExifInterface.TAG_GPS_DATESTAMP,
                DateTimeCalculator.formatExifGpsDateUtc(targetDateTime),
            )
            exif.setAttribute(
                ExifInterface.TAG_GPS_TIMESTAMP,
                DateTimeCalculator.formatExifGpsTimeUtc(targetDateTime),
            )
        }

        exif.saveAttributes()
    }

    private fun saveFileToGallery(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        albumFolderName: String,
        epochMillis: Long,
    ): Uri {
        val epochSeconds = epochMillis / 1000L

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativePath = "${Environment.DIRECTORY_PICTURES}/$albumFolderName"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Images.Media.DATE_TAKEN, epochMillis)
                put(MediaStore.Images.Media.DATE_MODIFIED, epochSeconds)
                put(MediaStore.Images.Media.DATE_ADDED, epochSeconds)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }

            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val destUri = contentResolver.insert(collection, values)
                ?: throw IOException("No se pudo crear la copia en la galería.")

            try {
                val outStream = contentResolver.openOutputStream(destUri)
                    ?: throw IOException("No se pudo escribir la copia en la galería.")
                outStream.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                    out.flush()
                }

                val finalizeValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                    put(MediaStore.Images.Media.DATE_TAKEN, epochMillis)
                    put(MediaStore.Images.Media.DATE_MODIFIED, epochSeconds)
                    put(MediaStore.Images.Media.DATE_ADDED, epochSeconds)
                }
                contentResolver.update(destUri, finalizeValues, null, null)

                // Best-effort sync of filesystem mtime on API 30+ where owned MediaStore paths are writable
                bestEffortSyncFileTimestamp(destUri, mimeType, epochMillis)

                return destUri
            } catch (e: Exception) {
                runCatching { contentResolver.delete(destUri, null, null) }
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val albumDir = File(picturesDir, albumFolderName).apply { mkdirs() }
            val destFile = resolveUniqueFile(albumDir, fileName)

            sourceFile.inputStream().use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            destFile.setLastModified(epochMillis)

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, destFile.name)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                @Suppress("DEPRECATION")
                put(MediaStore.Images.Media.DATA, destFile.absolutePath)
                put(MediaStore.Images.Media.DATE_TAKEN, epochMillis)
                put(MediaStore.Images.Media.DATE_MODIFIED, epochSeconds)
                put(MediaStore.Images.Media.DATE_ADDED, epochSeconds)
            }
            val insertedUri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: Uri.fromFile(destFile)

            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf(mimeType),
                null,
            )

            return insertedUri
        }
    }

    private fun bestEffortSyncFileTimestamp(destUri: Uri, mimeType: String, epochMillis: Long) {
        runCatching {
            @Suppress("DEPRECATION")
            val projection = arrayOf(MediaStore.Images.Media.DATA)
            contentResolver.query(destUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val dataIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                    if (dataIdx >= 0 && !cursor.isNull(dataIdx)) {
                        val path = cursor.getString(dataIdx)
                        val file = File(path)
                        if (file.exists() && file.setLastModified(epochMillis)) {
                            MediaScannerConnection.scanFile(
                                context,
                                arrayOf(path),
                                arrayOf(mimeType),
                                null,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun resolveUniqueFile(directory: File, desiredName: String): File {
        var candidate = File(directory, desiredName)
        if (!candidate.exists()) return candidate

        val base = desiredName.substringBeforeLast('.')
        val ext = desiredName.substringAfterLast('.', "")
        var counter = 1
        while (candidate.exists()) {
            val nextName = if (ext.isNotEmpty()) "${base}_$counter.$ext" else "${base}_$counter"
            candidate = File(directory, nextName)
            counter++
        }
        return candidate
    }

    private fun extractExifDate(exif: ExifInterface): ZonedDateTime? {
        val defaultZone = ZoneId.systemDefault()
        return DateTimeCalculator.parseExifDateTime(
            exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
            exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
            defaultZone,
        ) ?: DateTimeCalculator.parseExifDateTime(
            exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED),
            exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED),
            defaultZone,
        ) ?: DateTimeCalculator.parseExifDateTime(
            exif.getAttribute(ExifInterface.TAG_DATETIME),
            exif.getAttribute(ExifInterface.TAG_OFFSET_TIME),
            defaultZone,
        )
    }

    private fun queryMediaStoreDate(uri: Uri): ZonedDateTime? {
        return runCatching {
            val projection = arrayOf(
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_MODIFIED,
            )
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val takenIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                if (takenIdx >= 0 && !cursor.isNull(takenIdx)) {
                    val millis = cursor.getLong(takenIdx)
                    if (millis > 0L) {
                        return@use Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
                    }
                }
                val modIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                    val seconds = cursor.getLong(modIdx)
                    if (seconds > 0L) {
                        return@use Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault())
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun resolveMimeType(uri: Uri, displayName: String): String {
        val fromResolver = contentResolver.getType(uri)?.lowercase(Locale.US)
        if (!fromResolver.isNullOrBlank() && fromResolver != "application/octet-stream") {
            return fromResolver
        }
        return when (displayName.substringAfterLast('.', "").lowercase(Locale.US)) {
            "jpg", "jpeg" -> MIME_JPEG
            "png" -> MIME_PNG
            "webp" -> MIME_WEBP
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            else -> MIME_JPEG
        }
    }

    private fun supportsDirectExifWrite(mimeType: String): Boolean =
        mimeType == MIME_JPEG || mimeType == MIME_PNG || mimeType == MIME_WEBP

    private fun extensionForMimeType(mimeType: String): String = when (mimeType) {
        MIME_PNG -> "png"
        MIME_WEBP -> "webp"
        else -> "jpg"
    }

    companion object {
        const val DEFAULT_ALBUM_FOLDER = "MetaFoto"
        private const val MIME_JPEG = "image/jpeg"
        private const val MIME_PNG = "image/png"
        private const val MIME_WEBP = "image/webp"

        private val PRESERVABLE_EXIF_TAGS = listOf(
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_WHITE_BALANCE,
            ExifInterface.TAG_FLASH,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_TIMESTAMP,
        )
    }
}
