package app.exmusic.exilonium.models

data class WrapperSummary(
    val totalPlays: Long = 0L,
    val totalPlayTimeMs: Long = 0L,
    val activeDays: Long = 0L
)

data class WrapperMediaStat(
    val id: String,
    val title: String,
    val creator: String?,
    val thumbnailUrl: String?,
    val playCount: Long,
    val playTimeMs: Long
)

data class WrapperCreatorStat(
    val name: String,
    val playCount: Long,
    val playTimeMs: Long
)

data class WrapperAlbumStat(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val creator: String?,
    val playCount: Long,
    val playTimeMs: Long
)


data class WrapperActivityStat(
    val period: String,
    val playCount: Long,
    val playTimeMs: Long
)
