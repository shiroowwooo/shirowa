package android.content
import android.net.Uri
import java.io.InputStream
import java.io.OutputStream
class ContentResolver {
    fun openOutputStream(uri: Uri): OutputStream? = uri.file.outputStream()
    fun openInputStream(uri: Uri): InputStream? = uri.file.inputStream()
}
