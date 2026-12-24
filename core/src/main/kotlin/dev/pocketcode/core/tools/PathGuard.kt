package dev.pocketcode.core.tools

import java.io.File
import java.io.IOException

internal fun resolveInside(workspace: File, path: String): File {
    val workspaceCanonical = try {
        workspace.canonicalFile
    } catch (e: IOException) {
        throw ToolArgumentException("Не удалось определить рабочую папку: ${workspace.path}")
    }
    val candidate = File(path).let { if (it.isAbsolute) it else File(workspaceCanonical, path) }
    val canonical = try {
        candidate.canonicalFile
    } catch (e: IOException) {
        throw ToolArgumentException("Не удалось определить путь: $path")
    }
    val workspacePath = workspaceCanonical.toPath()
    val targetPath = canonical.toPath()
    if (!targetPath.startsWith(workspacePath)) {
        throw ToolArgumentException("Путь вне рабочей папки: $path")
    }
    return canonical
}
