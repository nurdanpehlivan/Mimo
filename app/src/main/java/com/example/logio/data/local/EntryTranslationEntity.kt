/*
 * EntryTranslationEntity: Bir kaydın başka bir dile çevrilmiş başlığı/içeriği (önbellek).
 *
 * Uygulamanın kendi yazdığı metinler (su, uyku, ruh hali...) EntryLocalizer ile anında çevrilir; burada yalnızca
 * dışarıdan gelen metinler saklanır: yapay zekânın verdiği öğün adları, film/kitap özetleri ve kullanıcının
 * "Çevir" düğmesiyle çevirttiği kendi notları. Çeviriler şifreli veritabanında durur ve telefondan çıkmaz.
 * Kayıt değişirse (sourceHash tutmazsa) çeviri yok sayılır.
 */
package com.example.logio.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "entry_translations", primaryKeys = ["entryId", "lang"])
data class EntryTranslationEntity(
    val entryId: Long,
    /** Dil kodu: "tr", "en", "de", "es", "pt" */
    val lang: String,
    val title: String?,
    val content: String?,
    /** true: [content] yalnızca film/kitap özetinin çevirisi (not ve puan aynen kalır); false: içeriğin tamamı */
    val summaryOnly: Boolean,
    /** true: kullanıcı "Çevir"e bastı; false: otomatik çeviri (öğün adı, özet) */
    val manual: Boolean,
    /** Çevrilen kaydın başlık+içeriğinin özeti: kayıt düzenlenirse eski çeviri gösterilmez */
    val sourceHash: Int
) {
    companion object {
        fun hashOf(entry: JournalEntryEntity): Int = (entry.title + "\n" + entry.content).hashCode()
    }
}

@Dao
interface EntryTranslationDao {
    @Query("SELECT * FROM entry_translations WHERE lang = :lang")
    fun observe(lang: String): Flow<List<EntryTranslationEntity>>

    @Query("SELECT * FROM entry_translations WHERE lang = :lang")
    suspend fun getAll(lang: String): List<EntryTranslationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(items: List<EntryTranslationEntity>)

    @Query("DELETE FROM entry_translations WHERE entryId = :entryId")
    suspend fun deleteForEntry(entryId: Long)
}
