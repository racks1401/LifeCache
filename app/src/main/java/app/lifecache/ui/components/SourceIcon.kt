package app.lifecache.ui.components

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import app.lifecache.R
import app.lifecache.domain.model.SourceType

/** One distinct Material icon and one name per source type. */
val SourceType.icon: ImageVector
    get() = when (this) {
        SourceType.PHOTO -> Icons.Outlined.PhotoCamera
        SourceType.SCREENSHOT -> Icons.Outlined.Screenshot
        SourceType.VOICE_NOTE -> Icons.Outlined.Mic
        SourceType.LOCATION -> Icons.Outlined.Place
        SourceType.CALENDAR -> Icons.Outlined.Event
        SourceType.MESSAGE -> Icons.Outlined.ChatBubbleOutline
        SourceType.DOCUMENT -> Icons.Outlined.Description
        SourceType.APP_ACTIVITY -> Icons.Outlined.Apps
    }

@get:StringRes
val SourceType.label: Int
    get() = when (this) {
        SourceType.PHOTO -> R.string.source_photo
        SourceType.SCREENSHOT -> R.string.source_screenshot
        SourceType.VOICE_NOTE -> R.string.source_voice_note
        SourceType.LOCATION -> R.string.source_location
        SourceType.CALENDAR -> R.string.source_calendar
        SourceType.MESSAGE -> R.string.source_message
        SourceType.DOCUMENT -> R.string.source_document
        SourceType.APP_ACTIVITY -> R.string.source_app_activity
    }

@Composable
fun SourceIcon(
    type: SourceType,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    size: Dp = 20.dp,
) {
    Icon(
        imageVector = type.icon,
        contentDescription = stringResource(type.label),
        tint = tint,
        modifier = modifier.size(size),
    )
}
