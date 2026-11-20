package app.shirowa.importer
import java.io.File
object ImagePageValidator { fun validate(file: File, pageNumber: Int) { require(file.isFile && file.length() > 0L) { "Stub validator rejected page $pageNumber." } } }
