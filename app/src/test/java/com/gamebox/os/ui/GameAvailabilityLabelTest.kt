package com.gamebox.os.ui

import com.gamebox.os.domain.Game
import com.gamebox.os.domain.GameId
import com.gamebox.os.domain.InstallState
import com.gamebox.os.launch.EmulatorCapabilityRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameAvailabilityLabelTest {
    private val registry = EmulatorCapabilityRegistry()

    @Test fun unsupportedImportedSystemIsClearlyStoredOnly() {
        val game = game(platform = "PS3", state = InstallState.INSTALLED)

        assertFalse(registry.hasApprovedAdapter(game))
        assertEquals("Stored only", gameAvailabilityLabel(game, hasApprovedEmulator = false))
    }

    @Test fun supportedImportedSystemKeepsInstalledLabel() {
        val game = game(platform = "PSP", state = InstallState.INSTALLED)

        assertTrue(registry.hasApprovedAdapter(game))
        assertEquals("Installed", gameAvailabilityLabel(game, hasApprovedEmulator = true))
    }

    private fun game(platform: String, state: InstallState) = Game(
        id = GameId("availability-test"),
        title = "Availability test",
        platform = platform,
        year = 2024,
        genre = "Test",
        sizeMb = 1,
        state = state,
    )
}
