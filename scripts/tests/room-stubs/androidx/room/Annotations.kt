package androidx.room
import kotlin.reflect.KClass
annotation class Entity(val tableName: String = "", val indices: Array<Index> = [])
annotation class Index(vararg val value: String)
annotation class PrimaryKey(val autoGenerate: Boolean = false)
annotation class ColumnInfo(val defaultValue: String = "")
annotation class Dao
annotation class Query(val value: String)
annotation class Insert(val onConflict: Int = 0)
annotation class Delete
object OnConflictStrategy { const val REPLACE: Int = 1 }
annotation class Database(val entities: Array<KClass<*>>, val version: Int, val exportSchema: Boolean)
open class RoomDatabase
suspend fun <T> RoomDatabase.withTransaction(block: suspend () -> T): T = block()
