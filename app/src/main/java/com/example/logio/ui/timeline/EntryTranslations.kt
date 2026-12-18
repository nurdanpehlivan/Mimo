/*
 * EntryTranslations: Kayıt çevirilerini ekrana taşır.
 *
 * TranslationViewModel ekranın dilini izler; o dildeki çevirileri yükler ve eksik öğün adı / özet çevirilerini
 * arka planda ister (EntryTranslator). LogioRoot bunları LocalEntryTranslations ile bütün sekmelere verir;
 * displayEntryTitle / displayEntryContent çeviri varsa onu gösterir. Kayıt ayrıntısında "Orijinali göster"
 * seçilince LocalShowOriginal true olur.
 */
package com.example.logio.ui.timeline

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.logio.data.journal.EntryTranslator
import com.example.logio.data.journal.JournalRepository
import com.example.logio.data.local.EntryTranslationEntity
import com.example.logio.data.local.JournalEntryEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

/** Ekrandaki dilin çevirileri ve "Çevir" düğmesinin işlevi. */
class EntryTranslationState(
    val lang: String,
    val byEntryId: Map<Long, EntryTranslationEntity>,
    val translatingIds: Set<Long>,
    val failedIds: Set<Long>,
    val translate: (entry: JournalEntryEntity, title: String?, content: String?) -> Unit
) {
    /** Kayıt değişmediyse geçerli çeviri. */
    fun forEntry(entry: JournalEntryEntity): EntryTranslationEntity? =
        byEntryId[entry.id]?.takeIf { it.sourceHash == EntryTranslationEntity.hashOf(entry) }
}

val LocalEntryTranslations = staticCompositionLocalOf {
    EntryTranslationState(Locale.getDefault().language, emptyMap(), emptySet(), emptySet()) { _, _, _ -> }
}

/** Kayıt ayrıntısında kullanıcı "Orijinali göster" dediyse true: çeviri yerine kaydın kendisi gösterilir. */
val LocalShowOriginal = compositionLocalOf { false }

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class TranslationViewModel @Inject constructor(
    private val translator: EntryTranslator,
    journalRepository: JournalRepository
) : ViewModel() {

    private val lang = MutableStateFlow(Locale.getDefault().language)
    val language: StateFlow<String> = lang.asStateFlow()

    val translations: StateFlow<Map<Long, EntryTranslationEntity>> = lang
        .flatMapLatest { translator.translations(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _translating = MutableStateFlow<Set<Long>>(emptySet())
    val translating: StateFlow<Set<Long>> = _translating.asStateFlow()
    private val _failed = MutableStateFlow<Set<Long>>(emptySet())
    val failed: StateFlow<Set<Long>> = _failed.asStateFlow()

    init {
        // Kayıtlar ya da dil değişince eksik öğün adı / özet çevirileri istenir (sık değişimlerde bir kez)
        combine(journalRepository.entries, lang) { entries, language -> entries to language }
            .debounce(2000)
            .onEach { (entries, language) -> translator.autoTranslate(entries, language) }
            .launchIn(viewModelScope)
    }

    fun setLanguage(language: String) {
        if (language.isNotBlank()) lang.value = language
    }

    fun translate(entry: JournalEntryEntity, title: String?, content: String?) {
        if (entry.id in _translating.value) return
        _translating.value = _translating.value + entry.id
        _failed.value = _failed.value - entry.id
        viewModelScope.launch {
            val ok = translator.translateEntry(entry, title, content, lang.value)
            _translating.value = _translating.value - entry.id
            if (!ok) _failed.value = _failed.value + entry.id
        }
    }
}
