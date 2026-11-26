package app.shirowa.importer

/** Pure archive-name helpers shared by ZIP and RAR import paths. */
internal object ArchiveEntrySafety {
    fun isSafe(name: String): Boolean {
        if (name.isBlank() || '\u0000' in name) return false
        val normalized = name.replace('\\', '/')
        if (normalized.startsWith('/') || normalized.startsWith("//")) return false
        if (Regex("^[A-Za-z]:").containsMatchIn(normalized)) return false
        if (normalized.split('/').any { it == ".." }) return false
        if (normalized.startsWith("__MACOSX/")) return false
        return true
    }

    fun compareNatural(left: String, right: String): Int {
        val leftParts = Regex("\\d+|\\D+").findAll(left).map { it.value }.toList()
        val rightParts = Regex("\\d+|\\D+").findAll(right).map { it.value }.toList()
        val common = minOf(leftParts.size, rightParts.size)
        for (index in 0 until common) {
            val a = leftParts[index]
            val b = rightParts[index]
            val aDigits = a.all(Char::isDigit)
            val bDigits = b.all(Char::isDigit)
            val comparison = if (aDigits && bDigits) {
                val normalizedA = a.trimStart('0').ifEmpty { "0" }
                val normalizedB = b.trimStart('0').ifEmpty { "0" }
                val lengthComparison = normalizedA.length.compareTo(normalizedB.length)
                if (lengthComparison != 0) lengthComparison else {
                    normalizedA.compareTo(normalizedB).takeIf { it != 0 }
                        ?: a.length.compareTo(b.length)
                }
            } else {
                a.compareTo(b, ignoreCase = true)
            }
            if (comparison != 0) return comparison
        }
        return leftParts.size.compareTo(rightParts.size).takeIf { it != 0 }
            ?: left.compareTo(right, ignoreCase = true)
    }
}
