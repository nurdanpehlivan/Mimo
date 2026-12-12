/*
 * PremiumPromoCard: Ücretsiz kullanıcıya zaman tünelinde Premium'u tanıtan, kapatılabilir kart.
 *
 * Kullanıcı uygulamayı biraz tanıdıktan sonra (en az PROMO_MIN_ENTRIES kayıt) görünür; Journey ve sınırsız
 * AI öğün analizini anlatır, "Keşfet" Premium penceresini açar. Kapatılırsa PROMO_SNOOZE_DAYS gün görünmez.
 */
package com.example.logio.ui.premium

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.logio.R
import com.example.logio.ui.theme.MimoNavy
import com.example.logio.ui.theme.MimoNavyMuted
import com.example.logio.ui.theme.MimoPurple

/** Kartın ne zaman gösterileceği; kapatma zamanı telefonda tutulur. */
object PremiumPromo {
    const val PROMO_MIN_ENTRIES = 5
    private const val PROMO_SNOOZE_DAYS = 14L
    private const val PREFS = "mimo_premium"
    private const val KEY_DISMISSED_AT = "promo_dismissed_at"

    fun isSnoozed(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        val dismissedAt = prefs(context).getLong(KEY_DISMISSED_AT, 0L)
        return dismissedAt != 0L && now - dismissedAt < PROMO_SNOOZE_DAYS * 24 * 60 * 60 * 1000
    }

    fun dismiss(context: Context) {
        prefs(context).edit().putLong(KEY_DISMISSED_AT, System.currentTimeMillis()).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

@Composable
fun PremiumPromoCard(
    onExplore: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, Color(0xFFE4DBFF))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFFF4EEFF), Color(0xFFFFEEF5))))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 14.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.mascot_premium),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f).padding(end = 18.dp)) {
                    Text(
                        text = stringResource(R.string.premium_promo_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MimoNavy
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.premium_promo_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MimoNavyMuted
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onExplore,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MimoPurple),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 34.dp)
                    ) {
                        Text(stringResource(R.string.premium_promo_action), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.premium_later),
                    tint = MimoNavyMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
