package com.gamebox.os.storage

import com.gamebox.os.domain.Game
import com.gamebox.os.domain.GameId
import com.gamebox.os.domain.InstallState
import com.gamebox.os.domain.LocalContentFile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstalledLibraryReconcilerTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private val game = Game(
        id = GameId("legal-homebrew"),
        title = "Legal Homebrew",
        platform = "NES",
        year = 2024,
        genre = "Homebrew",
        sizeMb = 1,
        state = InstallState.INSTALLED,
    )

    @Test fun missingDownloadedContentIsNotReportedInstalled() {
        assertTrue(InstalledLibraryReconciler(temporaryFolder.root).isMissing(game))
    }

    @Test fun presentDownloadedContentRemainsInstalled() {
        val content = temporaryFolder.root.resolve("installed/remote/legal-homebrew/content.nes")
        content.parentFile!!.mkdirs()
        content.writeBytes(byteArrayOf(1, 2, 3))

        assertFalse(InstalledLibraryReconciler(temporaryFolder.root).isMissing(game))
    }

    @Test fun allFilesOfImportedContentMustExist() {
        val primary = temporaryFolder.root.resolve("imports/nes/legal-homebrew/game.nes")
        primary.parentFile!!.mkdirs()
        primary.writeBytes(byteArrayOf(1))
        val imported = game.copy(
            localContentRelativePath = "imports/nes/legal-homebrew/game.nes",
            localContentFiles = listOf(
                LocalContentFile("imports/nes/legal-homebrew/game.nes", "0".repeat(64), "application/octet-stream"),
                LocalContentFile("imports/nes/legal-homebrew/game.cue", "1".repeat(64), "application/x-cue"),
            ),
        )

        assertTrue(InstalledLibraryReconciler(temporaryFolder.root).isMissing(imported))
    }

    @Test fun nonInstalledStatesAreNotReconciled() {
        assertFalse(
            InstalledLibraryReconciler(temporaryFolder.root)
                .isMissing(game.copy(state = InstallState.NOT_INSTALLED)),
        )
    }

    @Test fun pathsEscapingAppStorageAreMissing() {
        val imported = game.copy(localContentRelativePath = "../outside.nes")

        assertTrue(InstalledLibraryReconciler(temporaryFolder.root).isMissing(imported))
    }
}
