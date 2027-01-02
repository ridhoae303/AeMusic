package app.exmusic.exilonium.models

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object EventMediaType {
    const val SONG = "SONG"
    const val VIDEO = "VIDEO"
    const val UNKNOWN = "UNKNOWN"
}

@Immutable
@Entity(
    indices = [
        Index("timestamp"),
        Index(value = ["songId", "timestamp"]),
        Index(value = ["mediaType", "timestamp"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = Song::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class Event(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(index = true) val songId: String,
    val timestamp: Long,
    val playTime: Long,
    @ColumnInfo(defaultValue = "'UNKNOWN'") val mediaType: String = EventMediaType.UNKNOWN
)
