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
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.fechafoto.app.model.CustomDestinationFolder
import com.fechafoto.app.model.DestinationFolder
import com.fechafoto.app.model.SavePhotoResult
import com.fechafoto.app.model.SelectedPhoto
import com.fechafoto.app.model.StorageTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class PhotoMetadataProcessor(
    private val context: Context,
) {
    private val contentResolver = context.contentResolver

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    fun getAvailableStorageTargets(): List<StorageTarget> {
        val targets = mutableListOf<StorageTarget>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val storageManager = context.getSystemService(StorageManager::class.java)
            val storageVolumes = storageManager?.storageVolumes.orEmpty()
            val externalVolumes = runCatching {
                MediaStore.getExternalVolumeNames(context)
            }.getOrElse { setOf(MediaStore.VOLUME_EXTERNAL_PRIMARY) }

            val primaryRoot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                storageVolumes.firstOrNull { it.isPrimary }?.directory
            } else {
                @Suppress("DEPRECATION")
                Environment.getExternalStorageDirectory()
            }

            targets.add(
                StorageTarget(
                    volumeName = MediaStore.VOLUME_EXTERNAL_PRIMARY,
                    label = "Almacenamiento interno",
                    isRemovable = false,
                    rootDirectory = primaryRoot,
                ),
            )

            externalVolumes
                .filter { it != MediaStore.VOLUME_EXTERNAL_PRIMARY }
                .sorted()
                .forEach { volumeName ->
                    val matchedVolume = storageVolumes.firstOrNull { vol ->
                        val mediaName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            vol.mediaStoreVolumeName
                        } else {
                            null
                        }
                        mediaName.equals(volumeName, ignoreCase = true) ||
                            vol.uuid.equals(volumeName, ignoreCase = true)
                    }
                    val rootDir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        matchedVolume?.directory
                    } else {
                        null
                    }
                    val rawDesc = matchedVolume?.getDescription(context)?.trim().orEmpty()
                    val label = when {
                        rawDesc.isNotEmpty() -> rawDesc
                        else -> "Tarjeta SD ($volumeName)"
                    }
                    targets.add(
                        StorageTarget(
                            volumeName = volumeName,
                            label = label,
                            isRemovable = matchedVolume?.isRemovable ?: true,
                            rootDirectory = rootDir,
                        ),
                    )
                }
        } else {
            @Suppress("DEPRECATION")
            val primaryRoot = Environment.getExternalStorageDirectory()
            targets.add(
                StorageTarget(
                    volumeName = PRIMARY_LEGACY_VOLUME,
                    label = "Almacenamiento interno",
                    isRemovable = false,
                    rootDirectory = primaryRoot,
                ),
            )
        }

        return targets
    }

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

    fun describeCustomTreeUri(treeUri: Uri): CustomDestinationFolder {
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val parsed = if (treeUri.authority == EXTERNAL_STORAGE_AUTHORITY) {
            StorageTreeParser.parseExternalStorageTreeId(treeDocId)
        } else {
            null
        }

        if (parsed != null) {
            val friendlyStorage = if (parsed.isPrimary) {
                "Almacenamiento interno"
            } else {
                getAvailableStorageTargets()
                    .firstOrNull { it.volumeName.equals(parsed.volumeId, ignoreCase = true) }
                    ?.label
                    ?: "Tarjeta SD"
            }
            val displayPath = if (parsed.relativePath.isEmpty()) {
                friendlyStorage
            } else {
                "$friendlyStorage / ${parsed.relativePath.replace("/", " / ")}"
            }
            return CustomDestinationFolder(
                treeUri = treeUri,
                displayPath = displayPath,
                volumeId = parsed.volumeId,
                relativePath = parsed.relativePath,
            )
        }

        val fallbackName = runCatching {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId ?: "")
            queryDisplayName(docUri)
        }.getOrNull() ?: treeUri.lastPathSegment ?: "Carpeta elegida"

        return CustomDestinationFolder(
            treeUri = treeUri,
            displayPath = fallbackName,
        )
    }

    suspend fun saveCopiesWithNewDate(
        photos: List<SelectedPhoto>,
        targetDates: List<ZonedDateTime>,
        renameWithNewDate: Boolean,
        destinationFolder: DestinationFolder = DestinationFolder.METAFOTO,
        customDestination: CustomDestinationFolder? = null,
        storageTarget: StorageTarget? = null,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): List<SavePhotoResult> = withContext(Dispatchers.IO) {
        val resolvedStorage = storageTarget ?: getAvailableStorageTargets().first()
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
                destinationFolder = destinationFolder,
                customDestination = customDestination,
                storageTarget = resolvedStorage,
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
        destinationFolder: DestinationFolder,
        customDestination: CustomDestinationFolder?,
        storageTarget: StorageTarget,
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
            applyFileLastModified(finalTempFile, epochMillis)

            val outputFileName = DateTimeCalculator.buildOutputFileName(
                originalName = photo.displayName,
                targetDateTime = targetDateTime,
                extension = outputExtension,
                renameWithNewDate = renameWithNewDate,
                index = index,
                totalCount = totalCount,
            )

            val savedOutput = if (destinationFolder == DestinationFolder.CUSTOM && customDestination != null) {
                saveToCustomFolder(
                    sourceFile = finalTempFile,
                    fileName = outputFileName,
                    mimeType = outputMimeType,
                    customDestination = customDestination,
                    epochMillis = epochMillis,
                )
            } else {
                saveFileToDestination(
                    sourceFile = finalTempFile,
                    fileName = outputFileName,
                    mimeType = outputMimeType,
                    destinationFolder = destinationFolder,
                    storageTarget = storageTarget,
                    epochMillis = epochMillis,
                )
            }

            SavePhotoResult(
                sourceUri = photo.uri,
                sourceName = photo.displayName,
                savedUri = savedOutput.uri,
                savedFileName = savedOutput.finalFileName,
                appliedDateTime = targetDateTime,
                convertedToJpeg = convertedToJpeg,
                fileTimestampSynced = savedOutput.fileTimestampSynced,
            )
        } catch (e: Exception) {
            SavePhotoResult(
                sourceUri = photo.uri,
                sourceName = photo.displayName,
                savedUri = null,
                savedFileName = null,
                appliedDateTime = targetDateTime,
                convertedToJpeg = convertedToJpeg,
                fileTimestampSynced = false,
                errorMessage = e.localizedMessage ?: "Error al guardar la copia",
            )
        } finally {
            workingFile?.delete()
        }
    }

    private data class SavedFileOutcome(
        val uri: Uri,
        val finalFileName: String,
        val fileTimestampSynced: Boolean,
    )

    private fun saveFileToDestination(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        destinationFolder: DestinationFolder,
        storageTarget: StorageTarget,
        epochMillis: Long,
    ): SavedFileOutcome {
        // Path A: Direct filesystem write when permitted (Android 8-9 or Android 11+ with All Files Access).
        // This gives the highest reliability for setting filesystem mtime so File Managers also show the new date.
        val canTryDirectFileWrite = (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager())

        if (canTryDirectFileWrite && storageTarget.rootDirectory != null) {
            val directOutcome = runCatching {
                saveViaDirectFile(
                    sourceFile = sourceFile,
                    fileName = fileName,
                    mimeType = mimeType,
                    rootDirectory = storageTarget.rootDirectory,
                    relativePath = destinationFolder.relativePath,
                    epochMillis = epochMillis,
                )
            }.getOrNull()

            if (directOutcome != null) {
                return directOutcome
            }
        }

        // Path B: Scoped MediaStore insert directly onto the chosen volume (Internal or SD Card) and folder.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return saveViaMediaStore(
                sourceFile = sourceFile,
                fileName = fileName,
                mimeType = mimeType,
                volumeName = storageTarget.volumeName,
                relativePath = destinationFolder.relativePath,
                epochMillis = epochMillis,
            )
        }

        throw IOException("No se pudo guardar en la ubicación seleccionada.")
    }

    private fun resolveCustomDirectory(customDestination: CustomDestinationFolder): File? {
        val volumeId = customDestination.volumeId ?: return null
        val relativePath = customDestination.relativePath ?: return null

        val rootDir = if (volumeId.equals("primary", ignoreCase = true)) {
            getAvailableStorageTargets().firstOrNull { !it.isRemovable }?.rootDirectory
                ?: @Suppress("DEPRECATION") Environment.getExternalStorageDirectory()
        } else {
            getAvailableStorageTargets()
                .firstOrNull { it.volumeName.equals(volumeId, ignoreCase = true) }
                ?.rootDirectory
                ?: File("/storage/$volumeId").takeIf { it.exists() }
        } ?: return null

        return if (relativePath.isEmpty()) rootDir else File(rootDir, relativePath)
    }

    private fun saveToCustomFolder(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        customDestination: CustomDestinationFolder,
        epochMillis: Long,
    ): SavedFileOutcome {
        val resolvedDir = resolveCustomDirectory(customDestination)
        val canTryDirectFileWrite = (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager())

        // Try direct file write first when permitted so mtime updates reliably for File Managers too
        if (canTryDirectFileWrite && resolvedDir != null) {
            val directOutcome = runCatching {
                saveDirectToDirectory(
                    sourceFile = sourceFile,
                    fileName = fileName,
                    mimeType = mimeType,
                    targetDir = resolvedDir,
                    epochMillis = epochMillis,
                )
            }.getOrNull()
            if (directOutcome != null) {
                return directOutcome
            }
        }

        // Fallback to Storage Access Framework (works on any picked folder without special permissions)
        val treeDocId = DocumentsContract.getTreeDocumentId(customDestination.treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(customDestination.treeUri, treeDocId)
        val createdDocUri = DocumentsContract.createDocument(
            contentResolver,
            parentDocUri,
            mimeType,
            fileName,
        ) ?: throw IOException("No se pudo crear el archivo en la carpeta elegida.")

        try {
            val outStream = contentResolver.openOutputStream(createdDocUri)
                ?: throw IOException("No se pudo escribir en la carpeta elegida.")
            outStream.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
                out.flush()
            }

            val actualName = queryDisplayName(createdDocUri) ?: fileName
            var mtimeSynced = false
            var scannedUri: Uri? = null

            if (resolvedDir != null) {
                val createdFile = File(resolvedDir, actualName)
                if (createdFile.exists()) {
                    mtimeSynced = applyFileLastModified(createdFile, epochMillis)
                    scannedUri = scanFileBlocking(createdFile.absolutePath, mimeType)
                    if (scannedUri != null) {
                        runCatching {
                            val updateValues = ContentValues().apply {
                                put(MediaStore.Images.Media.DATE_TAKEN, epochMillis)
                                put(MediaStore.Images.Media.DATE_MODIFIED, epochMillis / 1000L)
                            }
                            contentResolver.update(scannedUri, updateValues, null, null)
                        }
                    }
                }
            }

            return SavedFileOutcome(
                uri = scannedUri ?: createdDocUri,
                finalFileName = actualName,
                fileTimestampSynced = mtimeSynced,
            )
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(contentResolver, createdDocUri) }
            throw e
        }
    }

    private fun saveViaDirectFile(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        rootDirectory: File,
        relativePath: String,
        epochMillis: Long,
    ): SavedFileOutcome {
        return saveDirectToDirectory(
            sourceFile = sourceFile,
            fileName = fileName,
            mimeType = mimeType,
            targetDir = File(rootDirectory, relativePath),
            epochMillis = epochMillis,
        )
    }

    private fun saveDirectToDirectory(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        targetDir: File,
        epochMillis: Long,
    ): SavedFileOutcome {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IOException("No se pudo crear la carpeta ${targetDir.name}.")
        }

        val destFile = resolveUniqueFile(targetDir, fileName)
        sourceFile.inputStream().use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
                output.flush()
            }
        }

        val mtimeSynced = applyFileLastModified(destFile, epochMillis)
        val scannedUri = scanFileBlocking(destFile.absolutePath, mimeType)

        if (scannedUri != null) {
            runCatching {
                val epochSeconds = epochMillis / 1000L
                val updateValues = ContentValues().apply {
                    put(MediaStore.Images.Media.DATE_TAKEN, epochMillis)
                    put(MediaStore.Images.Media.DATE_MODIFIED, epochSeconds)
                }
                contentResolver.update(scannedUri, updateValues, null, null)
            }
        }

        // Re-apply mtime once more in case scanner touched metadata, then verify
        val finalSynced = if (mtimeSynced) {
            verifyTimestampMatches(destFile, epochMillis) || applyFileLastModified(destFile, epochMillis)
        } else {
            false
        }

        return SavedFileOutcome(
            uri = scannedUri ?: Uri.fromFile(destFile),
            finalFileName = destFile.name,
            fileTimestampSynced = finalSynced,
        )
    }

    private fun saveViaMediaStore(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        volumeName: String,
        relativePath: String,
        epochMillis: Long,
    ): SavedFileOutcome {
        val epochSeconds = epochMillis / 1000L
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Images.Media.DATE_TAKEN, epochMillis)
            put(MediaStore.Images.Media.DATE_MODIFIED, epochSeconds)
            put(MediaStore.Images.Media.DATE_ADDED, epochSeconds)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val collection = MediaStore.Images.Media.getContentUri(volumeName)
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

            val filePath = queryDataPath(destUri)
            var mtimeSynced = false
            if (filePath != null) {
                val file = File(filePath)
                if (file.exists()) {
                    mtimeSynced = applyFileLastModified(file, epochMillis)
                    if (mtimeSynced) {
                        scanFileBlocking(filePath, mimeType)
                    }
                }
            }

            val actualName = queryDisplayName(destUri) ?: fileName
            return SavedFileOutcome(
                uri = destUri,
                finalFileName = actualName,
                fileTimestampSynced = mtimeSynced,
            )
        } catch (e: Exception) {
            runCatching { contentResolver.delete(destUri, null, null) }
            throw e
        }
    }

    private fun applyFileLastModified(file: File, epochMillis: Long): Boolean {
        runCatching {
            Files.setLastModifiedTime(file.toPath(), FileTime.fromMillis(epochMillis))
        }
        if (verifyTimestampMatches(file, epochMillis)) {
            return true
        }
        runCatching {
            file.setLastModified(epochMillis)
        }
        return verifyTimestampMatches(file, epochMillis)
    }

    private fun verifyTimestampMatches(file: File, expectedEpochMillis: Long): Boolean {
        val actual = runCatching { file.lastModified() }.getOrDefault(0L)
        // FAT32/exFAT has 2-second timestamp granularity, so allow a 5-second tolerance
        return actual > 0L && abs(actual - expectedEpochMillis) <= 5_000L
    }

    private fun scanFileBlocking(path: String, mimeType: String): Uri? {
        val latch = CountDownLatch(1)
        var scannedUri: Uri? = null
        MediaScannerConnection.scanFile(
            context,
            arrayOf(path),
            arrayOf(mimeType),
        ) { _, uri ->
            scannedUri = uri
            latch.countDown()
        }
        runCatching { latch.await(3, TimeUnit.SECONDS) }
        return scannedUri
    }

    private fun queryDataPath(uri: Uri): String? {
        return runCatching {
            @Suppress("DEPRECATION")
            val projection = arrayOf(MediaStore.Images.Media.DATA)
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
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
        private const val PRIMARY_LEGACY_VOLUME = "external_primary"
        private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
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
