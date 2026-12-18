/*
 * DailyReminder: Günlük hatırlatma bildirimi.
 *
 * Kullanıcı açarsa her gün seçtiği saatte (varsayılan 21:00) bir kez çalışır; o gün henüz kayıt eklenmemişse
 * uygulamanın dilinde nazik bir bildirim gösterir. Seri varsa ("3 gündür yazıyorsun") seriyi hatırlatır, yoksa
 * birkaç farklı mesaj arasından günün mesajını seçer. Saat geldiğinde bir sonraki gün yeniden kurulur;
 * telefon yeniden başlayınca, saat/saat dilimi değişince ve uygulama güncellenince ReminderBootReceiver kurar.
 * Tam saat izni (exact alarm) gerekmez: Android bildirimi birkaç dakika geciktirebilir.
 */
package com.example.logio.data.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.logio.MainActivity
import com.example.logio.R
import com.example.logio.data.local.EntryType
import com.example.logio.data.local.JournalDao
import com.example.logio.util.AppLocale
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Hatırlatmanın ayarları (telefonda, şifresiz: yalnızca açık/kapalı ve saat). */
object ReminderSettings {
    private const val PREFS = "mimo_reminder"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HOUR = "hour"
    private const val KEY_MINUTE = "minute"
    private const val KEY_OFFERED = "offered"
    const val DEFAULT_HOUR = 21
    const val DEFAULT_MINUTE = 0

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)
    fun hour(context: Context) = prefs(context).getInt(KEY_HOUR, DEFAULT_HOUR)
    fun minute(context: Context) = prefs(context).getInt(KEY_MINUTE, DEFAULT_MINUTE)

    /** Zaman tünelindeki "hatırlatma ister misin?" penceresi bir kez gösterilir. */
    fun wasOffered(context: Context) = prefs(context).getBoolean(KEY_OFFERED, false)
    fun markOffered(context: Context) = prefs(context).edit().putBoolean(KEY_OFFERED, true).apply()

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).putBoolean(KEY_OFFERED, true).apply()
        if (enabled) ReminderScheduler.schedule(context) else ReminderScheduler.cancel(context)
    }

    fun setTime(context: Context, hour: Int, minute: Int) {
        prefs(context).edit().putInt(KEY_HOUR, hour).putInt(KEY_MINUTE, minute).apply()
        if (isEnabled(context)) ReminderScheduler.schedule(context)
    }

    /** Android 13+ bildirim izni verilmiş mi (daha eskilerde her zaman true). */
    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}

object ReminderScheduler {
    private const val REQUEST_CODE = 4021

    /** Bir sonraki hatırlatmayı kurar (bugünün saati geçtiyse yarın). Ayar kapalıysa bir şey yapmaz. */
    fun schedule(context: Context) {
        if (!ReminderSettings.isEnabled(context)) return
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val zone = ZoneId.systemDefault()
        val time = LocalTime.of(ReminderSettings.hour(context), ReminderSettings.minute(context))
        var next = LocalDateTime.of(LocalDate.now(zone), time)
        if (!next.isAfter(LocalDateTime.now(zone))) next = next.plusDays(1)
        val triggerAt = next.atZone(zone).toInstant().toEpochMilli()
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent(context))
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pendingIntent(context))
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, ReminderReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

/** Alıcı Hilt'le değil, buradan veritabanına ulaşır (BroadcastReceiver'da @AndroidEntryPoint gerekmesin). */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface ReminderEntryPoint {
    fun journalDao(): JournalDao
}

/** Saati gelince çalışır: bugün kayıt yoksa bildirim gösterir, sonra yarını kurar. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (ReminderSettings.isEnabled(appContext) && ReminderSettings.canNotify(appContext)) {
                    val dao = EntryPointAccessors.fromApplication(appContext, ReminderEntryPoint::class.java).journalDao()
                    val zone = ZoneId.systemDefault()
                    val days = dao.entryTimesExcluding(EntryType.STEPS)
                        .mapTo(HashSet()) { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                    val today = LocalDate.now(zone)
                    if (today !in days) {
                        // Dünden geriye kesintisiz yazılan gün sayısı (bugün henüz yazılmadı)
                        var streak = 0
                        var cursor = today.minusDays(1)
                        while (cursor in days) { streak++; cursor = cursor.minusDays(1) }
                        ReminderNotifier.show(appContext, streak, today.dayOfYear)
                    }
                }
            } catch (e: Exception) {
                Timber.e(e, "Hatırlatma gösterilemedi")
            } finally {
                ReminderScheduler.schedule(appContext)
                pending.finish()
            }
        }
    }
}

/** Telefon yeniden başlayınca, saat değişince ya da uygulama güncellenince hatırlatmayı yeniden kurar. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReminderScheduler.schedule(context.applicationContext)
    }
}

object ReminderNotifier {
    private const val CHANNEL_ID = "daily_reminder"
    private const val NOTIFICATION_ID = 4021

    fun show(context: Context, streak: Int, dayIndex: Int) {
        // Metinler uygulamada seçili dilde (Android 13 altında AppLocale ile)
        val res = AppLocale.wrap(context).resources
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, res.getString(R.string.reminder_channel_name), NotificationManager.IMPORTANCE_DEFAULT)
            )
        }

        val (title, body) = if (streak >= 2) {
            res.getString(R.string.reminder_streak_title) to res.getQuantityString(R.plurals.reminder_streak_body, streak, streak)
        } else {
            val titles = res.getStringArray(R.array.reminder_titles)
            val bodies = res.getStringArray(R.array.reminder_bodies)
            titles[dayIndex % titles.size] to bodies[dayIndex % bodies.size]
        }

        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mimo)
            .setColor(0xFF7C6CFF.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}
