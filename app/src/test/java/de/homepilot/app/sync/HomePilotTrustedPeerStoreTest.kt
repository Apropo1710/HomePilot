package de.homepilot.app.sync

import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomePilotTrustedPeerStoreTest {
    private lateinit var context: Context
    private lateinit var store: HomePilotTrustedPeerStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("homepilot_trusted_peers_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()
        store = HomePilotTrustedPeerStore(context)
    }

    @Test
    fun trustedPeerPersistsAndIsRecognizedByItsKey() {
        val publicKey = newPublicKey()
        val peer = store.trustPeer(publicKey, "Wohnzimmer")
        val reloaded = HomePilotTrustedPeerStore(context)

        assertEquals(peer.peerId, reloaded.trustedPeers().single().peerId)
        assertTrue(reloaded.isTrusted(peer.peerId, publicKey))
        assertFalse(reloaded.isTrusted(peer.peerId, newPublicKey()))
    }

    @Test
    fun renamePeerUpdatesOnlyKnownPeersAndReportsChanges() {
        val peer = store.trustPeer(newPublicKey(), "Gekoppeltes Gerät")
        assertTrue(store.renamePeer(peer.peerId, "Jenny Redmi Note 17"))
        assertEquals("Jenny Redmi Note 17", HomePilotTrustedPeerStore(context).trustedPeers().single().displayName)
        assertFalse(store.renamePeer(peer.peerId, "Jenny Redmi Note 17"))
        assertFalse(store.renamePeer(peer.peerId, "   "))
        assertFalse(store.renamePeer("0".repeat(64), "Fremd"))
        assertEquals(1, store.trustedPeers().size)
        assertTrue(store.isTrusted(peer.peerId, peer.publicKeyBase64))
    }

    @Test
    fun revocationRemovesPeerAndUnknownPeerCannotBeRevoked() {
        val peer = store.trustPeer(newPublicKey(), "Tablet")
        assertTrue(store.revokePeer(peer.peerId))
        assertTrue(store.trustedPeers().isEmpty())
        assertFalse(store.isTrusted(peer.peerId, peer.publicKeyBase64))
        assertFalse(store.revokePeer(peer.peerId))
    }

    @Test
    fun limitsTrustedPeersAndAllowsReplacingExistingPeer() {
        val keys = (1..21).map { newPublicKey() }
        keys.take(20).forEachIndexed { index, key -> store.trustPeer(key, "Phone $index") }
        assertEquals(20, store.trustedPeers().size)
        assertFalse(runCatching { store.trustPeer(keys.last(), "Extra phone") }.isSuccess)
        store.trustPeer(keys.first(), "Renamed phone")
        assertEquals(20, store.trustedPeers().size)
        assertEquals("Renamed phone", store.trustedPeers().first { it.publicKeyBase64 == keys.first() }.displayName)
    }

    @Test
    fun invalidKeyAndNameAreRejected() {
        assertFalse(runCatching { store.trustPeer("invalid", "Phone") }.isSuccess)
        assertFalse(runCatching { store.trustPeer(newPublicKey(), " ".repeat(3)) }.isSuccess)
        assertFalse(runCatching { store.trustPeer(newPublicKey(), "x".repeat(49)) }.isSuccess)
    }

    private fun newPublicKey(): String {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        return Base64.encodeToString(generator.generateKeyPair().public.encoded, Base64.NO_WRAP)
    }
}
