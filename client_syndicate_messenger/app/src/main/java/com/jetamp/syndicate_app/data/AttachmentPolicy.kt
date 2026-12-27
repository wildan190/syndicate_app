package com.jetamp.syndicate_app.data

/** File formats accepted by the chat attachment pipeline. */
internal object AttachmentPolicy {
    private val mimeByExtension = mapOf(
        "pdf" to "application/pdf",
        "png" to "image/png",
        "heic" to "image/heic",
        "heif" to "image/heif",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "mp4" to "video/mp4",
        "hevc" to "video/hevc",
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "ogg" to "audio/ogg",
        "wav" to "audio/wav",
        "gif" to "image/gif"
    )

    fun normalize(fileName: String, suppliedMimeType: String?): String? {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val expectedMime = mimeByExtension[extension] ?: return null
        val mime = suppliedMimeType.orEmpty().lowercase().substringBefore(';')
        return when {
            mime.isBlank() || mime == "application/octet-stream" -> expectedMime
            mime == expectedMime -> expectedMime
            extension in setOf("jpg", "jpeg") && mime == "image/jpg" -> expectedMime
            extension == "wav" && mime == "audio/x-wav" -> expectedMime
            extension == "mp3" && mime == "audio/mp3" -> expectedMime
            else -> null
        }
    }

    fun allows(fileName: String, mimeType: String?): Boolean = normalize(fileName, mimeType) != null
}
