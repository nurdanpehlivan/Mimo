/*
 * MainActivity: Uygulamanın giriş kapısı (tek Activity).
 *
 * Açılışta dili uygular, uygulama kilidi açıksa önce kilit ekranını gösterir,
 * sonra LogioRoot ile alt menüdeki dört sekmeyi (Günlük, Takvim, İstatistik, Profil) çizer.
 * 1 dakikadan uzun arka planda kalınca uygulamayı yeniden kilitler.
 */
package com.example.logio

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.animation.AccelerateInterpolator
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.logio.ui.timeline.EntryTranslationState
import com.example.logio.ui.timeline.LocalEntryTranslations
import com.example.logio.ui.timeline.TranslationViewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import com.example.logio.ui.analysis.AnalysisScreen
import com.example.logio.ui.calendar.CalendarScreen
import com.example.logio.ui.navigation.BottomTab
import com.example.logio.ui.navigation.FloatingBottomBar
import com.example.logio.ui.profile.ProfileScreen
import com.example.logio.ui.theme.LogioTheme
import com.example.logio.ui.timeline.TimelineScreen
import com.example.logio.util.AppLocale
import com.example.logio.ui.lock.LockScreen
import com.example.logio.util.AppLock
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    // Uygulama kilidi açıksa günlük, doğrulama yapılana kadar gösterilmez
    private var locked by mutableStateOf(false)
    private var backgroundedAt = 0L

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Açılış ekranı: super.onCreate'ten önce kurulmalı (bkz. Theme.Logio.Splash)
        val splash = installSplashScreen()
        // Simge kapanırken hafifçe küçülür ve solar; zemin de onunla birlikte kaybolur
        splash.setOnExitAnimationListener { provider ->
            val icon = provider.iconView
            val duration = 280L
            icon.animate()
                .scaleX(0.85f)
                .scaleY(0.85f)
                .alpha(0f)
                .setDuration(duration)
                .setInterpolator(AccelerateInterpolator())
                .start()
            provider.view.animate()
                .alpha(0f)
                .setStartDelay(80L)
                .setDuration(duration)
                .withEndAction { provider.remove() }
                .start()
        }
        super.onCreate(savedInstanceState)
        locked = savedInstanceState?.getBoolean(KEY_LOCKED) ?: AppLock.isEnabled(this)

        // Uygulama her zaman açık temada: çubuklar şeffaf, simgeleri koyu
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        setContent {
            LogioTheme {
                if (locked) LockScreen(onUnlock = ::unlock) else LogioRoot()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LOCKED, locked)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) backgroundedAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        // Kısa süreli çıkışlarda (foto seçici, kamera, doğrulama ekranı) tekrar kilitlenmez
        val away = SystemClock.elapsedRealtime() - backgroundedAt
        if (backgroundedAt != 0L && away > AppLock.RELOCK_AFTER_MS && AppLock.isEnabled(this)) locked = true
        backgroundedAt = 0L
        // Kilit açıksa son uygulamalar ekranında günlüğün önizlemesi görünmesin
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!AppLock.isEnabled(this))
    }

    private fun unlock() {
        // Telefonun ekran kilidi sonradan kaldırıldıysa doğrulama yapılamaz; kullanıcı dışarıda kalmasın
        if (!AppLock.isAvailable(this)) {
            AppLock.setEnabled(this, false)
            locked = false
            return
        }
        AppLock.authenticate(
            activity = this,
            title = getString(R.string.lock_prompt_title),
            subtitle = getString(R.string.lock_prompt_subtitle),
            onSuccess = { locked = false },
            onError = { message -> message?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() } }
        )
    }

    private companion object {
        const val KEY_LOCKED = "app_locked"
    }
}

/** Alt bardaki sekmeler arasında geçiş. Her sekmenin kendi ViewModel'i vardır; hepsi aynı veritabanını dinler. */
@Composable
private fun LogioRoot() {
    var selectedTab by rememberSaveable { mutableStateOf(BottomTab.JOURNAL) }

    // Diğer sekmelerde geri tuşu önce Günlük'e döner
    BackHandler(enabled = selectedTab != BottomTab.JOURNAL) { selectedTab = BottomTab.JOURNAL }

    val bottomBar: @Composable () -> Unit = {
        FloatingBottomBar(selectedTab = selectedTab, onTabClick = { selectedTab = it })
    }

    // Kayıt çevirileri (öğün adları, özetler, kullanıcının çevirttiği notlar) bütün sekmelerde ekranın dilinde gösterilir
    val translationViewModel: TranslationViewModel = hiltViewModel()
    val screenLanguage = LocalConfiguration.current.locales[0].language
    LaunchedEffect(screenLanguage) { translationViewModel.setLanguage(screenLanguage) }
    val translations by translationViewModel.translations.collectAsState()
    val translating by translationViewModel.translating.collectAsState()
    val failed by translationViewModel.failed.collectAsState()
    val translationState = remember(screenLanguage, translations, translating, failed) {
        EntryTranslationState(screenLanguage, translations, translating, failed, translationViewModel::translate)
    }

    CompositionLocalProvider(LocalEntryTranslations provides translationState) {
        when (selectedTab) {
            BottomTab.JOURNAL -> TimelineScreen(onNavigate = { selectedTab = it })
            BottomTab.CALENDAR -> CalendarScreen(bottomBar = bottomBar)
            BottomTab.STATS -> AnalysisScreen(bottomBar = bottomBar)
            BottomTab.PROFILE -> ProfileScreen(bottomBar = bottomBar)
        }
    }
}
