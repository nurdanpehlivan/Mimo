/*
 * LogioDatabase: Room veritabanının tanımı (journal_entries ve çeviri önbelleği entry_translations).
 *
 * version: Tablo yapısı her değiştiğinde 1 artırılır ve bir Migration yazılır; yoksa uygulama açılışta hata verir.
 * exportSchema: Her sürümün yapısı app/schemas/ klasörüne JSON olarak kaydedilir (git'e eklenmeli).
 *   Bir sonraki sürümde bu dosyalar sayesinde @AutoMigration kullanılabilir ve migration test edilebilir.
 * Veritabanı DatabaseModule'de SQLCipher ile şifreli olarak açılır.
 */
package com.example.logio.data.local

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [JournalEntryEntity::class, EntryTranslationEntity::class],
    version = 15,
    exportSchema = true,
    // 15: kayıt çevirileri tablosu (entry_translations) eklendi; mevcut kayıtlara dokunulmaz
    autoMigrations = [AutoMigration(from = 14, to = 15)]
)
@TypeConverters(Converters::class)
abstract class LogioDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao
    abstract fun translationDao(): EntryTranslationDao
}
