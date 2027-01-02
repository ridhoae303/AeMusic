package app.exmusic.exilonium.models

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Wrapper-only playback history, scoped to one verified provider identity.
 * Local MediaStore items and unowned (signed-out) playback are never recorded.
 */
@Entity(
    tableName = "WrapperPlayback",
    indices = [
        Index("timestamp"),
        Index(value = ["mediaType", "timestamp"]),
        Index(value = ["mediaId", "timestamp"]),
        Index(value = ["profileKey", "timestamp"]),
        Index(value = ["profileKey", "mediaType", "timestamp"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = Song::class,
            parentColumns = ["id"],
            childColumns = ["mediaId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class WrapperPlayback(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaId: String,
    val mediaType: String,
    val timestamp: Long,
    val playTime: Long,
    @ColumnInfo(defaultValue = "''") val profileKey: String = ""
)
