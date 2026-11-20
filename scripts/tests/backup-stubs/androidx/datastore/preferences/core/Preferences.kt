package androidx.datastore.preferences.core

class PreferenceKey<T>(val name: String)
fun booleanPreferencesKey(name: String) = PreferenceKey<Boolean>(name)
fun intPreferencesKey(name: String) = PreferenceKey<Int>(name)

open class Preferences(private val values: Map<String, Any> = emptyMap()) {
    operator fun <T> get(key: PreferenceKey<T>): T? = values[key.name] as? T
    internal fun copyValues(): Map<String, Any> = values.toMap()
}
class MutablePreferences(initial: Preferences = Preferences()) : Preferences(initial.copyValues()) {
    private val mutable = initial.copyValues().toMutableMap()
    operator fun set(key: PreferenceKey<Boolean>, value: Boolean) { mutable[key.name] = value }
    operator fun set(key: PreferenceKey<Int>, value: Int) { mutable[key.name] = value }
    fun freeze() = Preferences(mutable.toMap())
}
