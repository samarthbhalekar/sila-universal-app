package com.sila.universal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sila.universal.data.SyncState
import com.sila.universal.ui.theme.SilaAmber
import com.sila.universal.ui.theme.SilaBlue
import com.sila.universal.ui.theme.SilaGreen
import com.sila.universal.ui.theme.SilaGrey
import com.sila.universal.ui.theme.SilaRed

/** Global UI switches (tests turn off infinite animations so Compose can become idle). */
object UiFlags {
    @Volatile var animations: Boolean = true
}

@Composable
fun StatusChip(label: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun OnlineChip(online: Boolean) =
    StatusChip(if (online) "Online" else "Offline", if (online) SilaGreen else SilaGrey)

@Composable
fun SyncChips(syncState: String, pending: Int, photos: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            syncState == SyncState.SYNCING -> StatusChip("Syncing", SilaBlue)
            syncState == SyncState.FAILED -> StatusChip("Failed", SilaRed)
            pending > 0 -> StatusChip("Pending $pending", SilaAmber)
            syncState == SyncState.SYNCED -> StatusChip("Synced", SilaGreen)
        }
        if (photos > 0) StatusChip("Photos $photos", SilaAmber)
    }
}

/** App logo (SAM – Central Script). Replace res/drawable-nodpi/sam_logo.png to change it. */
@Composable
fun SilaLogo(size: Int = 40) {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(com.sila.universal.R.drawable.sam_logo),
        contentDescription = "SAM – Central Script",
        modifier = Modifier.size(size.dp).clip(RoundedCornerShape((size / 4.6).dp)),
    )
}

@Composable
fun SectionTitle(text: String) = Text(
    text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(top = 16.dp, bottom = 6.dp)
)
