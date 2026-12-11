package com.gamebox.os.storage

import com.gamebox.os.content.GameContentPolicy
import com.gamebox.os.domain.Game
import com.gamebox.os.domain.InstallState
import com.gamebox.os.download.AuthorizedHomebrewDownload
import java.io.File

/** Checks recorded installed paths at startup without hashing large game images. */
class InstalledLibraryReconciler(filesRoot: File) {
    private val canonicalRoot = filesRoot.canonicalFile

    fun reconciledState(
        game: Game,
        externalLookup: ExternalInstalledContentLookup? = null,
    ): InstallState? {
        if (game.state !in setOf(
                InstallState.INSTALLED,
                InstallState.UPDATE_AVAILABLE,
                InstallState.MISSING_FILES,
            )) return null

        val importedPaths = when {
            game.localContentFiles.isNotEmpty() -> game.localContentFiles.map { it.relativePath }
            game.localContentRelativePath != null -> listOf(game.localContentRelativePath)
            else -> null
        }
        val contentPresent = if (importedPaths != null) {
            importedPaths.none(::pathMissing)
        } else {
            val relativePath = if (game.id.value == "galaxy-patrol") {
                AuthorizedHomebrewDownload.RELATIVE_PATH
            } else {
                GameContentPolicy.describe(game.id.value, game.platform, game.sourceUrl).relativePath
            }
            !pathMissing("installed/$relativePath") ||
                externalLookup?.lookup(game.id.value, relativePath) == ExternalContentLookupResult.PRESENT
        }

        return when {
            contentPresent && game.state == InstallState.MISSING_FILES -> InstallState.INSTALLED
            !contentPresent && game.state != InstallState.MISSING_FILES -> InstallState.MISSING_FILES
            else -> null
        }
    }

    private fun pathMissing(relativePath: String): Boolean {
        val candidate = runCatching { File(canonicalRoot, relativePath).canonicalFile }.getOrNull()
            ?: return true
        return !candidate.path.startsWith(canonicalRoot.path + File.separator) || !candidate.isFile
    }
}
