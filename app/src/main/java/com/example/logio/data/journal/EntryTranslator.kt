/*
 * EntryTranslator: Kayıtlardaki dışarıdan gelen metinleri uygulamanın diline çevirir ve önbelleğe yazar.
 *
 * - Otomatik: yapay zekânın verdiği öğün adları ve film/kitap özetleri (kişisel değil). Dil değişince
 *   eksik olanlar küçük gruplar halinde Gemini'ye gönderilir, sonuç entry_translations tablosuna yazılır.
 * - Elle: kullanıcının kendi notları yalnızca kayıt ayrıntısındaki "Çevir" düğmesiyle çevrilir; notlar
 *   kullanıcı istemeden telefondan çıkmaz.
 * Uygulamanın kendi yazdığı metinler (su, uyku, ruh hali...) burada değil, EntryLocalizer'da anında çevrilir.
 */
package com.example.logio.data.journal

import android.content.Context
import com.example.logio.data.local.EntryTranslationDao
import com.example.logio.data.local.EntryTranslationEntity
import com.example.logio.data.local.EntryType
import com.example.logio.data.local.JournalEntryEntity
import com.example.logio.data.remote.GeminiQuotaException
import com.example.logio.data.remote.GeminiService
import com.example.logio.ui.timeline.EntryLocalizer
import com.example.logio.util.AppLocale
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EntryTranslator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: EntryTranslationDao,
    private val gemini: GeminiService
) {
    private val mutex = Mutex()
    // Bu oturumda denenip çevrilemeyen metinler tekrar tekrar gönderilmesin (dil + anahtar)
    private val attempted = HashSet<String>()
    // Kota dolarsa otomatik çeviri bir süre durur
    private var pausedUntil = 0L

    /** [lang] dilindeki tüm çeviriler, kayıt kimliğine göre. */
    fun translations(lang: String): Flow<Map<Long, EntryTranslationEntity>> =
        dao.observe(lang).map { list -> list.associateBy { it.entryId } }

    /** Öğün adları ve film/kitap özetlerinden [lang] dilinde çevirisi olmayanları çevirir. */
    suspend fun autoTranslate(entries: List<JournalEntryEntity>, lang: String) = mutex.withLock {
        if (System.currentTimeMillis() < pausedUntil) return@withLock
        val localizer = EntryLocalizer.create(AppLocale.wrap(context))
        val existing = dao.getAll(lang).associateBy { it.entryId }

        // anahtar: "t<id>" başlık (öğün adı), "s<id>" özet (film/kitap)
        val pending = LinkedHashMap<String, String>()
        for (entry in entries) {
            if (pending.size >= MAX_PER_RUN) break
            val cached = existing[entry.id]
            if (cached != null && cached.sourceHash == EntryTranslationEntity.hashOf(entry)) continue
            when (entry.entryType) {
                EntryType.MEAL -> entry.title.trim().takeIf { it.isNotBlank() }?.let { pending["t${entry.id}"] = it }
                EntryType.FILM, EntryType.BOOK -> localizer.summary(entry)?.let { pending["s${entry.id}"] = it }
                else -> Unit
            }
        }
        pending.keys.removeAll { "$lang:$it" in attempted }
        if (pending.isEmpty()) return@withLock

        val byId = entries.associateBy { it.id }
        try {
            for (chunk in pending.entries.chunked(CHUNK)) {
                val request = chunk.associate { it.key to it.value }
                chunk.forEach { attempted += "$lang:${it.key}" }
                val result = gemini.translateTexts(request, languageName(lang)) ?: continue
                val rows = result.mapNotNull { (key, text) ->
                    val id = key.drop(1).toLongOrNull() ?: return@mapNotNull null
                    val entry = byId[id] ?: return@mapNotNull null
                    val isTitle = key.startsWith("t")
                    EntryTranslationEntity(
                        entryId = id,
                        lang = lang,
                        title = if (isTitle) text else null,
                        content = if (isTitle) null else text,
                        summaryOnly = !isTitle,
                        manual = false,
                        sourceHash = EntryTranslationEntity.hashOf(entry)
                    )
                }
                if (rows.isNotEmpty()) dao.upsert(rows)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GeminiQuotaException) {
            pausedUntil = System.currentTimeMillis() + QUOTA_PAUSE_MS
        } catch (e: Exception) {
            Timber.w(e, "Otomatik çeviri yapılamadı")
        }
    }

    /**
     * Kullanıcının istediği çeviri: ekranda görünen başlık ve içerik [lang] diline çevrilir ve saklanır.
     * Başarılıysa true.
     */
    suspend fun translateEntry(entry: JournalEntryEntity, title: String?, content: String?, lang: String): Boolean {
        val request = buildMap {
            title?.takeIf { it.isNotBlank() }?.let { put("title", it) }
            content?.takeIf { it.isNotBlank() }?.let { put("content", it) }
        }
        if (request.isEmpty()) return false
        return try {
            val result = gemini.translateTexts(request, languageName(lang)) ?: return false
            if (result.isEmpty()) return false
            dao.upsert(
                listOf(
                    EntryTranslationEntity(
                        entryId = entry.id,
                        lang = lang,
                        title = result["title"],
                        content = result["content"],
                        summaryOnly = false,
                        manual = true,
                        sourceHash = EntryTranslationEntity.hashOf(entry)
                    )
                )
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Kayıt çevrilemedi")
            false
        }
    }

    private fun languageName(lang: String): String = when (lang) {
        "pt" -> "Brazilian Portuguese"
        else -> Locale.forLanguageTag(lang).getDisplayLanguage(Locale.ENGLISH).ifBlank { lang }
    }

    private companion object {
        const val CHUNK = 15
        const val MAX_PER_RUN = 45
        const val QUOTA_PAUSE_MS = 6L * 60 * 60 * 1000
    }
}
