/*
 * PhoneStepsSource: Health Connect'te adım yoksa telefonun kendi adım sensörünü kullanır (yedek kaynak).
 *
 * Google Play Hizmetleri'nin Recording API'si telefonun düşük pil tüketen adım sayacını arka planda kaydeder
 * ve son 10 günü telefonda saklar. Hesap, internet ya da ek uygulama gerekmez; yalnızca "Fiziksel aktivite"
 * izni (Android 10+) istenir. Kayıt bir kez abone olunca başlar ve uygulama kapalıyken de sürer.
 *
 * Neden doğrudan TYPE_STEP_COUNTER değil: o sayaç telefon her yeniden başladığında sıfırlanır ve günlük toplam için
 * gece yarısı arka planda okuma gerekir. Recording API bunu Play Hizmetleri içinde güvenilir şekilde yapar.
 *
 * Android 14+ telefonlarda Health Connect adımı zaten sensörden kendisi sayar; bu sınıf asıl olarak
 * Android 8–13'te, Health Connect kurmadan adım alınabilsin diye var. Sıralama: TimelineViewModel.syncSteps.
 */
package com.example.logio.data.health

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.fitness.FitnessLocal
import com.google.android.gms.fitness.LocalRecordingClient
import com.google.android.gms.fitness.data.LocalDataType
import com.google.android.gms.fitness.data.LocalField
import com.google.android.gms.fitness.request.LocalDataReadRequest
import com.google.android.gms.tasks.Task
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import timber.log.Timber
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
class PhoneStepsSource @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val PREFS = "phone_steps"
        private const val KEY_SUBSCRIBED = "subscribed"
        private const val HALF_DAY_SECONDS = 12L * 60 * 60

        /** Android 10+ çalışma anında istenen izin; daha eskilerde kurulumda kendiliğinden verilir. */
        val runtimePermission: String? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Manifest.permission.ACTIVITY_RECOGNITION else null
    }

    private val client by lazy { FitnessLocal.getLocalRecordingClient(context) }
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    /** Telefonda yeterince yeni Google Play Hizmetleri var mı (Huawei gibi Play'siz telefonlarda yok). */
    fun isSupported(): Boolean = try {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(
            context,
            LocalRecordingClient.LOCAL_RECORDING_CLIENT_MIN_VERSION_CODE
        ) == ConnectionResult.SUCCESS
    } catch (e: Exception) {
        Timber.w(e, "Play Hizmetleri sürümü okunamadı")
        false
    }

    fun hasPermission(): Boolean {
        val permission = runtimePermission ?: return true
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Kaydı başlatır. Abonelik Play Hizmetleri'nde kalıcıdır; tekrar tekrar abone olmamak için bir kez yapılıp not edilir.
     * Başarılıysa (ya da zaten aboneyse) true.
     */
    suspend fun ensureRecording(): Boolean {
        if (prefs.getBoolean(KEY_SUBSCRIBED, false)) return true
        if (!isSupported() || !hasPermission()) return false
        return try {
            client.subscribe(LocalDataType.TYPE_STEP_COUNT_DELTA).awaitTask()
            prefs.edit().putBoolean(KEY_SUBSCRIBED, true).apply()
            Timber.i("Telefon adım kaydı başlatıldı")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Telefon adım kaydı başlatılamadı")
            false
        }
    }

    /**
     * [firstDay]–[lastDay] arasındaki her gün için telefonun saydığı adım (gün → adım). Telefonun saatine göre tam günler.
     * Kayıt yoksa, izin yoksa ya da hata olursa boş harita döner. Abonelikten önceki günler için veri olmaz.
     */
    suspend fun readDailySteps(firstDay: LocalDate, lastDay: LocalDate): Map<LocalDate, Long> {
        if (lastDay.isBefore(firstDay) || !isSupported() || !hasPermission()) return emptyMap()
        val zone = ZoneId.systemDefault()
        val start = firstDay.atStartOfDay(zone).toEpochSecond()
        val end = minOf(lastDay.plusDays(1).atStartOfDay(zone).toEpochSecond(), Instant.now().epochSecond)
        if (end <= start) return emptyMap()

        return try {
            val request = LocalDataReadRequest.Builder()
                .aggregate(LocalDataType.TYPE_STEP_COUNT_DELTA)
                .bucketByTime(1, TimeUnit.DAYS)
                .setTimeRange(start, end, TimeUnit.SECONDS)
                .build()
            val response = client.readData(request).awaitTask()
            response.buckets.associate { bucket ->
                // Dilimler 24 saattir; yaz saati geçişinde bir saat kayabilir, bu yüzden gün dilimin ortasından bulunur
                val day = Instant.ofEpochSecond(bucket.getStartTime(TimeUnit.SECONDS) + HALF_DAY_SECONDS)
                    .atZone(zone).toLocalDate()
                val steps = bucket.dataSets
                    .flatMap { it.dataPoints }
                    .sumOf { it.getValue(LocalField.FIELD_STEPS).asInt().toLong() }
                day to steps
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Telefon adım verisi okunamadı")
            emptyMap()
        }
    }
}

/** Play Hizmetleri Task'ını coroutine içinde bekler. */
private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
