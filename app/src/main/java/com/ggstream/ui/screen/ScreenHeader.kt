package com.ggstream.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.AccentRed
import com.ggstream.CardBg
import com.ggstream.LiveRed
import com.ggstream.TextPrimary
import com.ggstream.TextSecondary

@Composable
fun ScreenHeader(
    live: Boolean,
    recording: Boolean,
    onCycleTheme: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxWidth()
    ) {
        // The animated menu icon overlays this spot from
        // LiveStreamScreen so it can ride the drawer edge.
        Spacer(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(28.dp)
                .height(36.dp)
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.Center)
                .background(AccentRed, RoundedCornerShape(10.dp))
                .clickable { onCycleTheme() }
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(
                text = "GGStream",
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
            )
        }
        Box(
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            if (live) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(LiveRed.copy(alpha = 0.15f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    PulsingDot()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "LIVE",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = LiveRed
                    )
                }
            } else if (recording) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(LiveRed.copy(alpha = 0.15f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    PulsingDot()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "REC",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = LiveRed
                    )
                }
            } else {
                Text(
                    text = "YouTube",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary,
                    modifier = Modifier
                        .background(CardBg, RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

// Hamburger that morphs into a cross as the drawer opens.
// fraction 0 = hamburger, 1 = cross.
@Composable
fun AnimatedMenuIcon(
    fraction: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .width(44.dp)
            .height(44.dp)
            .clickable { onClick() }
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .width(20.dp)
                    .height(2.5.dp)
                    .graphicsLayer {
                        translationY = 6.5.dp.toPx() * fraction
                        rotationZ = 45f * fraction
                    }
                    .background(TextPrimary, RoundedCornerShape(2.dp))
            )
            Box(
                modifier = Modifier
                    .width(20.dp)
                    .height(2.5.dp)
                    .graphicsLayer {
                        alpha = 1f - fraction
                        scaleX = 1f - fraction
                    }
                    .background(TextPrimary, RoundedCornerShape(2.dp))
            )
            Box(
                modifier = Modifier
                    .width(20.dp)
                    .height(2.5.dp)
                    .graphicsLayer {
                        translationY = -6.5.dp.toPx() * fraction
                        rotationZ = -45f * fraction
                    }
                    .background(TextPrimary, RoundedCornerShape(2.dp))
            )
        }
    }
}
