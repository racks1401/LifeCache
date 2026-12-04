package app.lifecache.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import app.lifecache.domain.model.ContradictionType
import app.lifecache.domain.model.EdgeType
import app.lifecache.domain.model.EventKind
import app.lifecache.domain.model.EvidenceClass
import app.lifecache.domain.model.Feedback
import app.lifecache.domain.model.InferenceRule
import app.lifecache.domain.model.LabelSource
import app.lifecache.domain.model.NodeKind
import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.Resolution
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimestampSource

@Entity(
    tableName = "signals",
    indices = [
        Index(value = ["provenance", "sourceType", "externalId"], unique = true),
        Index(value = ["startMs"]),
    ],
)
data class SignalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceType: SourceType,
    val externalId: String,
    val kind: SignalKind,
    val startMs: Long,
    val endMs: Long?,
    val zoneId: String,
    val timeSource: TimestampSource,
    val timeCandidates: List<TimeCandidate>,
    val lat: Double?,
    val lon: Double?,
    val accuracyM: Double?,
    val title: String,
    val text: String?,
    val uri: String?,
    val metaJson: String,
    val provenance: Provenance,
    val contentHash: String?,
    val ingestedAtMs: Long,
)

@Fts4(contentEntity = SignalEntity::class)
@Entity(tableName = "signal_fts")
data class SignalFtsEntity(
    val title: String,
    val text: String?,
)

@Entity(
    tableName = "events",
    indices = [Index(value = ["dayKey", "startMs"])],
)
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: EventKind,
    val parentId: Long?,
    val startMs: Long,
    val endMs: Long,
    val placeId: Long?,
    val label: String,
    val evidenceClass: EvidenceClass,
    val confidence: Double,
    val ruleId: InferenceRule?,
    val explanation: String,
    val breakdownJson: String,
    val userConfirmed: Boolean,
    val hidden: Boolean,
    val provenance: Provenance,
    val dayKey: String,
    @ColumnInfo(defaultValue = "") val eventKey: String = "",
)

@Fts4(contentEntity = EventEntity::class)
@Entity(tableName = "event_fts")
data class EventFtsEntity(val label: String)

@Entity(
    tableName = "event_signals",
    primaryKeys = ["eventId", "signalId"],
    indices = [Index(value = ["signalId"])],
)
data class EventSignalEntity(
    val eventId: Long,
    val signalId: Long,
)

@Entity(tableName = "places")
data class PlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val centerLat: Double,
    val centerLon: Double,
    val radiusM: Double,
    val visitCount: Int,
    val labelSource: LabelSource,
    val provenance: Provenance,
)

@Entity(tableName = "contradictions", indices = [Index(value = ["dayKey", "provenance"])])
data class ContradictionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: ContradictionType,
    val signalIdA: Long,
    val signalIdB: Long?,
    val eventId: Long?,
    val severity: Double,
    val resolution: Resolution,
    val note: String,
    @ColumnInfo(name = "detail") val detailJson: String,
    @ColumnInfo(defaultValue = "") val dayKey: String = "",
    @ColumnInfo(defaultValue = "REAL") val provenance: Provenance = Provenance.REAL,
)

@Entity(
    tableName = "edges",
    primaryKeys = ["fromKind", "fromId", "toKind", "toId", "type"],
    indices = [Index(value = ["toKind", "toId"])],
)
data class EdgeEntity(
    val fromId: Long,
    val toId: Long,
    val type: EdgeType,
    val weight: Double,
    @ColumnInfo(defaultValue = "EVENT") val fromKind: NodeKind = NodeKind.EVENT,
    @ColumnInfo(defaultValue = "EVENT") val toKind: NodeKind = NodeKind.EVENT,
    @ColumnInfo(defaultValue = "") val dayKey: String = "",
    @ColumnInfo(defaultValue = "REAL") val provenance: Provenance = Provenance.REAL,
)

@Entity(tableName = "feedback")
data class FeedbackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventId: Long?,
    val contradictionId: Long?,
    val action: Feedback,
    val createdAtMs: Long,
    val targetKey: String? = null,
    val value: String? = null,
    @ColumnInfo(defaultValue = "REAL") val provenance: Provenance = Provenance.REAL,
)

@Entity(tableName = "ingest_state", primaryKeys = ["sourceType", "provenance"])
data class IngestStateEntity(
    val sourceType: SourceType,
    val provenance: Provenance,
    val lastSyncMs: Long,
    val lastCount: Int,
)

@Entity(tableName = "pipeline_days", primaryKeys = ["dayKey", "provenance"])
data class PipelineDayEntity(
    val dayKey: String,
    val provenance: Provenance,
    val hash: String,
    val runAtMs: Long,
)
