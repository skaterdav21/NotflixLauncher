package com.nuvio.tv.mobile

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Phone sign-in for the device-code pages (OneTube, YouTube Music): the code in boxes and a tappable link instead of a QR code
 * (you are already on the phone that would scan it).
 */
@Composable
fun MobileSignIn(
    title: String,
    hint: String,
    linkLabel: String,
    link: String?,
    code: String,
    waiting: String,
    cancelLabel: String,
    onCancel: () -> Unit,
    textColor: Color = Color.White,
    mutedColor: Color = Color.Gray
) {
    val context = LocalContext.current
    val groups = code.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotEmpty() }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(title, color = textColor, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(hint, color = mutedColor, fontSize = 15.sp, textAlign = TextAlign.Center)
        if (!link.isNullOrBlank()) {
            Text(
                linkLabel,
                color = Color(0xFF4DA3FF),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }.padding(8.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        groups.forEach { group ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.forEach { ch ->
                    Box(
                        Modifier.size(width = 44.dp, height = 56.dp).clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.08f)).border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) { Text(ch.uppercase(), color = textColor, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
        Text(waiting, color = mutedColor, fontSize = 14.sp, textAlign = TextAlign.Center)
        Box(
            Modifier.clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = onCancel).padding(horizontal = 28.dp, vertical = 12.dp)
        ) { Text(cancelLabel, color = textColor, fontSize = 16.sp) }
    }
}
