package dev.pocketcode.core.skills

import java.io.File
import java.io.IOException

/** Безопасное разрешение путей внутри папки скилла. */
object SkillFiles {
    fun safeRelativePath(path: String): String? {
        val normalized = path.replace('\\', '/')
        if (normalized.startsWith("/") || normalized.contains('\u0000')) return null
        val parts = normalized.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }

    fun resolve(root: File, relativePath: String): File? {
        val safe = safeRelativePath(relativePath) ?: return null
        return try {
            val rootCanonical = root.canonicalFile
            val file = File(rootCanonical, safe).canonicalFile
            if (!file.path.startsWith(rootCanonical.path + File.separator)) return null
            file.takeIf { it.isFile }
        } catch (e: IOException) {
            null
        }
    }
}
