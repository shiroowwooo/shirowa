package androidx.datastore.preferences.core
import androidx.datastore.preferences.DataStore
suspend fun DataStore.edit(transform: suspend (MutablePreferences) -> Unit) {
    val mutable = MutablePreferences(data.value)
    transform(mutable)
    data.value = mutable.freeze()
}
