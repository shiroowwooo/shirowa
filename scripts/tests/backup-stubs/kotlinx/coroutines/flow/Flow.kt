package kotlinx.coroutines.flow
interface Flow<T> { val value: T }
class ValueFlow<T>(override var value: T) : Flow<T>
class MappedFlow<T, R>(private val source: Flow<T>, private val transform: (T) -> R) : Flow<R> {
    override val value: R get() = transform(source.value)
}
fun <T, R> Flow<T>.map(transform: (T) -> R): Flow<R> = MappedFlow(this, transform)
suspend fun <T> Flow<T>.first(): T = value
