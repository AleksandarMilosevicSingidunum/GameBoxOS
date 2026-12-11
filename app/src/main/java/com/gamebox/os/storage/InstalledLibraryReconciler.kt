package com.gamebox.os.storage

import com.gamebox.os.content.GameContentPolicy
import com.gamebox.os.domain.Game
import com.gamebox.os.domain.InstallState
import java.io.File

/** Checks recorded installed paths at startup without hashing large game images. */
class InstalledLibraryReconciler(filesRoot: File) {
    private val canonicalRoot = filesRoot.canonicalFile

    fun isMissing(game: Game): Boolean {
        if (game.state !in setOf(InstallState.INSTALLED, InstallState.UPDATE_AVAILABLE)) return false

        val recordedPaths = when {
            game.localContentFiles.isNotEmpty() -> game.localContentFiles.map { it.relativePath }
            game.localContentRelativePath != null -> listOf(game.localContentRelativePath)
            else -> listOf(
                "installed/" + GameContentPolicy.describe(
                    game.id.value,
                    game.platform,
                    game.sourceUrl,
                ).relativePath,
            )
        }

        return recordedPaths.any { relativePath ->
            val candidate = runCatching { File(canonicalRoot, relativePath).canonicalFile }.getOrNull()
                ?: return@any true
            !candidate.path.startsWith(canonicalRoot.path + File.separator) || !candidate.isFile
        }
    }
}
