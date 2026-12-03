package app.lifecache.data.source

import app.lifecache.domain.model.SourceType
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The real (on-phone) adapters by type. LOCATION and MESSAGE come from file
 * imports and SMS, which arrive in the next step, so they have no adapter yet.
 */
@Singleton
class SourceRegistry @Inject constructor(
    photo: PhotoSource,
    screenshot: ScreenshotSource,
    audio: AudioSource,
    calendar: CalendarSource,
    document: DocumentSource,
    usage: UsageSource,
) {
    val real: Map<SourceType, SignalSource> =
        listOf(photo, screenshot, audio, calendar, document, usage).associateBy { it.type }

    operator fun get(type: SourceType): SignalSource? = real[type]
}
