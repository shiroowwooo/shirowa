package app.shirowa.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS chapters (id TEXT NOT NULL, mangaId TEXT NOT NULL, name TEXT NOT NULL, pagePaths TEXT NOT NULL, currentPage INTEGER NOT NULL, importedAt INTEGER NOT NULL, PRIMARY KEY(id))")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_chapters_mangaId ON chapters(mangaId)")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS downloads (id TEXT NOT NULL, mangaId TEXT NOT NULL, mangaTitle TEXT NOT NULL, chapterName TEXT NOT NULL, pageUrls TEXT NOT NULL, completedPages INTEGER NOT NULL, totalPages INTEGER NOT NULL, status TEXT NOT NULL, errorMessage TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(id))")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_downloads_mangaId ON downloads(mangaId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_downloads_status ON downloads(status)")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE library ADD COLUMN lastReadChapterId TEXT NOT NULL DEFAULT ''")
    }
}


val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE library ADD COLUMN lastReadAt INTEGER NOT NULL DEFAULT 0")
        // Preserve existing history entries and give them a sensible initial order.
        db.execSQL("UPDATE library SET lastReadAt = addedAt WHERE lastReadChapterId != '' OR lastReadChapter != ''")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_library_lastReadAt_addedAt ON library(lastReadAt, addedAt)")
    }
}


val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE library ADD COLUMN sourceId TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE library ADD COLUMN sourceMangaId TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE library ADD COLUMN sourceUrl TEXT NOT NULL DEFAULT ''")
    }
}
