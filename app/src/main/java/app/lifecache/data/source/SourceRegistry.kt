package app.lifecache.data.source

import app.lifecache.domain.model.SourceType
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SourceRegistry @Inject constructor(
    photo: PhotoSource,
    screenshot: ScreenshotSource,
    audio: AudioSource,
    calendar: CalendarSource,
    document: DocumentSource,
    usage: UsageSource,
    sms: SmsSource,
) {
    val real: Map<SourceType, SignalSource> =
        listOf(photo, screenshot, audio, calendar, document, usage, sms).associateBy { it.type }

    operator fun get(type: SourceType): SignalSource? = real[type]
}
