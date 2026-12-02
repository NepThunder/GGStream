package com.ggstream.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ggstream.AccentRed
import com.ggstream.CardBg
import com.ggstream.LiveRed
import com.ggstream.TextSecondary

@Composable
fun ScreenHeader(
    live: Boolean,
    recording: Boolean,
    onCycleTheme: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .background(AccentRed, RoundedCornerShape(10.dp))
                .clickable { mainViewModel.cycleTheme() }
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(
                text = "GGStream",
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
            )
        }
        Spacer(Modifier.weight(1f))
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
