package androidx.datastore.preferences

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.flow.ValueFlow
import kotlin.properties.ReadOnlyProperty
import kotlin.reflect.KProperty

class DataStore { val data = ValueFlow(Preferences()) }
fun preferencesDataStore(name: String): ReadOnlyProperty<Context, DataStore> = object : ReadOnlyProperty<Context, DataStore> {
    private val store = DataStore()
    override fun getValue(thisRef: Context, property: KProperty<*>): DataStore = store
}
