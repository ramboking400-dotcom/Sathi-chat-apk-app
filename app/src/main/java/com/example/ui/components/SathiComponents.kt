package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MessageStatus
import com.example.ui.theme.MintGreen
import com.example.ui.theme.MintGreenBright
import com.example.ui.theme.MintGreenDark
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.StatusOfflineRed
import com.example.ui.theme.StatusOnlineGreen
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TickGrey

@Composable
fun SathiBrandWordmark(
    modifier: Modifier = Modifier,
    fontSizeSp: Float = 24f,
    forceDarkSurface: Boolean = false
) {
    val isDarkBg = forceDarkSurface || MaterialTheme.colorScheme.background == NavyBackground
    val sathiColor = if (isDarkBg) TextPrimaryDark else MaterialTheme.colorScheme.onBackground
    val chatColor = if (isDarkBg) MintGreen else MintGreenDark

    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = sathiColor, fontWeight = FontWeight.Bold)) {
                append("Sathi ")
            }
            withStyle(SpanStyle(color = chatColor, fontWeight = FontWeight.Bold)) {
                append("Chat")
            }
        },
        style = TextStyle(
            fontFamily = SpaceGroteskFontFamily,
            fontSize = fontSizeSp.sp,
            letterSpacing = (-0.5).sp
        ),
        modifier = modifier
    )
}

@Composable
fun MessageTickIndicator(
    status: MessageStatus,
    modifier: Modifier = Modifier
) {
    when (status) {
        MessageStatus.SENT -> {
            Icon(
                imageVector = Icons.Rounded.Done,
                contentDescription = "Sent to server",
                tint = TickGrey,
                modifier = modifier.size(16.dp)
            )
        }
        MessageStatus.DELIVERED -> {
            Icon(
                imageVector = Icons.Rounded.DoneAll,
                contentDescription = "Delivered to device",
                tint = MintGreen.copy(alpha = 0.72f),
                modifier = modifier.size(17.dp)
            )
        }
        MessageStatus.READ -> {
            Box(
                modifier = modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MintGreen.copy(alpha = 0.22f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DoneAll,
                    contentDescription = "Read by recipient",
                    tint = MintGreenBright,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
fun PresenceDot(
    online: Boolean,
    size: Dp = 11.dp,
    modifier: Modifier = Modifier
) {
    val color = if (online) StatusOnlineGreen else StatusOfflineRed
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
            .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
    )
}

@Composable
fun UserAvatarCircle(
    name: String,
    online: Boolean? = null,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier
) {
    val initials = name.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "SC" }

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1F3864), Color(0xFF174A4B))
                    )
                )
                .border(1.5.dp, MintGreen.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                color = TextPrimaryDark,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        if (online != null) {
            PresenceDot(
                online = online,
                size = 13.dp,
                modifier = Modifier.align(Alignment.BottomEnd)
            )
        }
    }
}

@Composable
fun E2eeShieldPill(
    label: String = "End-to-End Encrypted",
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MintGreen.copy(alpha = 0.14f))
            .border(1.dp, MintGreen.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = MintGreen,
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = MintGreen,
            style = MaterialTheme.typography.labelSmall
        )
    }
}
