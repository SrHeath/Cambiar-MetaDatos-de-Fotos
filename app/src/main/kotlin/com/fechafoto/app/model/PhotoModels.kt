package com.fechafoto.app.model

import android.net.Uri
import android.os.Environment
import java.io.File
import java.time.ZonedDateTime

data class SelectedPhoto(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val originalDateTaken: ZonedDateTime?,
    val cameraModel: String? = null,
    val willConvertToJpeg: Boolean = false,
)

enum class DestinationFolder(
    val label: String,
    val relativePath: String,
    val displayPath: String,
) {
    METAFOTO(
        label = "MetaFoto (por defecto)",
        relativePath = "${Environment.DIRECTORY_PICTURES}/MetaFoto",
        displayPath = "Imágenes / MetaFoto",
    ),
    CAMERA(
        label = "Cámara (DCIM)",
        relativePath = "${Environment.DIRECTORY_DCIM}/Camera",
        displayPath = "DCIM / Camera",
    ),
    CUSTOM(
        label = "Elegir carpeta…",
        relativePath = "",
        displayPath = "Carpeta personalizada",
    ),
}

data class CustomDestinationFolder(
    val treeUri: Uri,
    val displayPath: String,
    val volumeId: String? = null,
    val relativePath: String? = null,
)

data class StorageTarget(
    val volumeName: String,
    val label: String,
    val isRemovable: Boolean,
    val rootDirectory: File?,
)

enum class BatchDateMode(
    val title: String,
    val description: String,
) {
    SAME_DATE(
        title = "Misma fecha",
        description = "Todas las fotos reciben exactamente la fecha y hora elegidas",
    ),
    SEQUENTIAL(
        title = "Escalonada",
        description = "Suma un intervalo fijo entre cada foto para que se vean consecutivas",
    ),
    PRESERVE_INTERVALS(
        title = "Conservar intervalos",
        description = "Mueve la primera foto a la fecha elegida manteniendo el tiempo real entre ellas",
    ),
}

enum class SequentialStep(
    val seconds: Long,
    val label: String,
) {
    TEN_SECONDS(10L, "+10 seg"),
    ONE_MINUTE(60L, "+1 min"),
    FIVE_MINUTES(300L, "+5 min"),
    FIFTEEN_MINUTES(900L, "+15 min"),
    ONE_HOUR(3600L, "+1 hora"),
}

data class SavePhotoResult(
    val sourceUri: Uri,
    val sourceName: String,
    val savedUri: Uri?,
    val savedFileName: String?,
    val appliedDateTime: ZonedDateTime,
    val convertedToJpeg: Boolean = false,
    val fileTimestampSynced: Boolean = false,
    val errorMessage: String? = null,
) {
    val isSuccess: Boolean
        get() = savedUri != null && errorMessage == null
}
