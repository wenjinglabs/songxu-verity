package cn.songxu.download

/** Approval covers only this signed component and the quoted download size. Never persisted. */
data class ComponentOffer(
    val version: String,
    val code: Long,
    val digest: String,
    val bytes: Long
) {
    val sizeLabel: String
        get() = if (bytes < 1_000_000) "${(bytes + 999) / 1000} KB"
            else java.lang.String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)

    fun requiredSpace(assembledBytes: Long, libraryBytes: Long) =
        assembledBytes + libraryBytes + bytes + 4L * 1024 * 1024

    fun canDownload(unmeteredWifi: Boolean, approved: ComponentOffer?) =
        unmeteredWifi || this == approved || bytes == 0L
}
