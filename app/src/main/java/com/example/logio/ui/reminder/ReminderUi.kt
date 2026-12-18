/*
 * ReminderUi: Günlük hatırlatmanın ekran parçaları.
 *
 * - rememberReminderEnabler: hatırlatmayı açar; Android 13+ önce bildirim iznini sorar.
 * - ReminderOfferDialog: zaman tünelinde bir kez çıkan "hatırlatma ister misin?" penceresi.
 * - ReminderTimeDialog: Profil'de saat seçimi.
 * - formatReminderTime: saati telefonun biçiminde yazar ("21:00" / "9:00 PM").
 */
package com.example.logio.ui.reminder

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.logio.R
import com.example.logio.data.reminder.ReminderSettings
import com.example.logio.ui.theme.MimoNavy
import com.example.logio.ui.theme.MimoNavyMuted
import com.example.logio.ui.theme.MimoPurple
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Hatırlatmayı açan işlev. [onResult]: açıldıysa true, izin verilmediyse false. */
@Composable
fun rememberReminderEnabler(onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) ReminderSettings.setEnabled(context, true) else ReminderSettings.markOffered(context)
        currentOnResult(granted)
    }
    return {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            ReminderSettings.setEnabled(context, true)
            currentOnResult(true)
        }
    }
}

/** Saati telefonun 12/24 saat biçimine ve diline göre yazar. */
fun formatReminderTime(hour: Int, minute: Int): String =
    LocalTime.of(hour, minute).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()))

@Composable
fun ReminderOfferDialog(onEnable: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        shape = RoundedCornerShape(28.dp),
        icon = {
            Image(
                painter = painterResource(R.drawable.mascot_main),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(88.dp)
            )
        },
        title = {
            Text(
                stringResource(R.string.reminder_offer_title),
                fontWeight = FontWeight.Bold,
                color = MimoNavy,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        text = {
            Text(
                stringResource(
                    R.string.reminder_offer_text,
                    formatReminderTime(ReminderSettings.DEFAULT_HOUR, ReminderSettings.DEFAULT_MINUTE)
                ),
                color = MimoNavyMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = onEnable,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MimoPurple)
            ) { Text(stringResource(R.string.reminder_offer_yes), fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.reminder_offer_no), color = MimoNavyMuted) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderTimeDialog(initialHour: Int, initialMinute: Int, onConfirm: (Int, Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = DateFormat.is24HourFormat(context)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text(stringResource(R.string.reminder_time_title), fontWeight = FontWeight.Bold, color = MimoNavy) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(4.dp))
                TimePicker(
                    state = state,
                    colors = TimePickerDefaults.colors(
                        selectorColor = MimoPurple,
                        timeSelectorSelectedContainerColor = MimoPurple.copy(alpha = 0.15f),
                        timeSelectorSelectedContentColor = MimoPurple
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(state.hour, state.minute) }) {
                Text(stringResource(R.string.ok), color = MimoPurple, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = MimoNavyMuted) }
        }
    )
}

/** Profil'deki satırın alt yazısı: "Her gün 21:00 · henüz yazmadıysan" */
@Composable
fun reminderDescription(enabled: Boolean, hour: Int, minute: Int): String =
    if (enabled) stringResource(R.string.reminder_setting_desc_on, formatReminderTime(hour, minute))
    else stringResource(R.string.reminder_setting_desc_off)

