package com.forbidad4tieba.hook.ui

import com.forbidad4tieba.hook.core.Constants
import com.forbidad4tieba.hook.testing.forEachCall
import com.forbidad4tieba.hook.ui.settings.SettingsEffects
import org.junit.Assert.assertEquals
import org.objectweb.asm.ClassReader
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

    @Test
    fun restartHostAppStopsPeerProcessesBeforeRelaunch() {
        val effects = SettingsEffects::class.java
        val reader = effects.getResourceAsStream(effects.simpleName + ".class").use { ClassReader(checkNotNull(it)) }
        val calls = mutableListOf<String>()
        reader.forEachCall { caller, owner, name, descriptor ->
            if (caller != SettingsEffects::restartHostApp.name) return@forEachCall
            if (owner == reader.className && name.substringBefore('$') == SettingsEffects::stopSettingsRestartPeers.name) {
                calls += "stop"
            }
            if (owner == "android/content/Context" && name == "startActivity" && descriptor == "(Landroid/content/Intent;)V") {
                calls += "launch"
            }
        }
        assertEquals(listOf("stop", "launch"), calls)
    }
}
