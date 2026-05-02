package tw.aidaris.anyqr.data.db

import androidx.room.TypeConverter
import java.time.Instant
import java.util.UUID

class Converters {
    @TypeConverter fun instantToLong(i: Instant?): Long? = i?.toEpochMilli()
    @TypeConverter fun longToInstant(l: Long?): Instant? = l?.let(Instant::ofEpochMilli)
    @TypeConverter fun uuidToString(u: UUID?): String? = u?.toString()
    @TypeConverter fun stringToUuid(s: String?): UUID? = s?.let(UUID::fromString)
}
