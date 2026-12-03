package app.lifecache.data.db

import androidx.room.TypeConverter
import app.lifecache.domain.model.TimeCandidate
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** JSON codec for time candidates, kept outside the converter so Room's processor sees only simple types. */
internal object CandidateJson {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(TimeCandidate.serializer())

    fun encode(value: List<TimeCandidate>): String = json.encodeToString(serializer, value)
    fun decode(value: String): List<TimeCandidate> = json.decodeFromString(serializer, value)
}

class Converters {
    @TypeConverter
    fun candidatesToJson(value: List<TimeCandidate>): String = CandidateJson.encode(value)

    @TypeConverter
    fun jsonToCandidates(value: String): List<TimeCandidate> = CandidateJson.decode(value)
}
