package com.fechafoto.app.data

data class ParsedTreeLocation(
    val volumeId: String,
    val isPrimary: Boolean,
    val relativePath: String,
    val displayLabel: String,
)

object StorageTreeParser {

    /**
     * Parses an Android ExternalStorageProvider tree document ID such as:
     * - "primary:DCIM/Camera"
     * - "primary:"
     * - "1A2B-3C4D:DCIM/Camera"
     */
    fun parseExternalStorageTreeId(treeDocumentId: String?): ParsedTreeLocation? {
        val raw = treeDocumentId?.trim().orEmpty()
        val colonIdx = raw.indexOf(':')
        if (colonIdx <= 0) return null

        val volumeId = raw.substring(0, colonIdx).trim()
        if (volumeId.isEmpty()) return null

        val relativePath = raw
            .substring(colonIdx + 1)
            .trim()
            .trim('/')

        val isPrimary = volumeId.equals("primary", ignoreCase = true)
        val volumeLabel = if (isPrimary) "Almacenamiento interno" else "Tarjeta SD ($volumeId)"
        val displayLabel = if (relativePath.isEmpty()) {
            volumeLabel
        } else {
            "$volumeLabel / ${relativePath.replace("/", " / ")}"
        }

        return ParsedTreeLocation(
            volumeId = volumeId,
            isPrimary = isPrimary,
            relativePath = relativePath,
            displayLabel = displayLabel,
        )
    }
}
