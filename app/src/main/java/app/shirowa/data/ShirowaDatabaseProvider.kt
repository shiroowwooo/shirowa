package app.shirowa.data

import android.content.Context
import androidx.room.Room

/** Process-wide singleton Room instance so all observers share one invalidation tracker. */
object ShirowaDatabaseProvider {
    const val DATABASE_NAME = "shirowa.db"

    @Volatile
    private var instance: ShirowaDatabase? = null

    fun getInstance(context: Context): ShirowaDatabase {
        instance?.let { return it }
        return synchronized(this) {
            instance?.let { return it }
            Room.databaseBuilder(
                context.applicationContext,
                ShirowaDatabase::class.java,
                DATABASE_NAME
            )
                // Preserve existing user data: explicit migrations only, never destructive fallback.
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6
                )
                .build()
                .also { instance = it }
        }
    }
}
