package com.forbidad4tieba.hook.ui

import com.forbidad4tieba.hook.core.Constants
import com.forbidad4tieba.hook.ui.settings.SettingsEffects
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRestartScopeTest {
    @Test
    fun restartStopsSettingsReadersButNotOtherProcesses() {
        val host = Constants.TARGET_PACKAGE
        val hostUid = 10_001
        val mainPid = 100
        val peerPid = 101

        for (suffix in listOf(":remote", ":media", ":nadmedia")) {
            assertTrue(SettingsEffects.isSettingsRestartPeer(host + suffix, hostUid, peerPid, hostUid, mainPid))
        }
        assertFalse(SettingsEffects.isSettingsRestartPeer(host, hostUid, peerPid, hostUid, mainPid))
        assertFalse(SettingsEffects.isSettingsRestartPeer("$host:push", hostUid, peerPid, hostUid, mainPid))
        assertFalse(SettingsEffects.isSettingsRestartPeer("com.android.systemui", hostUid, peerPid, hostUid, mainPid))
        assertFalse(SettingsEffects.isSettingsRestartPeer("$host:remote", hostUid + 1, peerPid, hostUid, mainPid))
        assertFalse(SettingsEffects.isSettingsRestartPeer("$host:remote", hostUid, mainPid, hostUid, mainPid))
        assertFalse(SettingsEffects.isSettingsRestartPeer("$host:remote", hostUid, 0, hostUid, mainPid))
    }
}
