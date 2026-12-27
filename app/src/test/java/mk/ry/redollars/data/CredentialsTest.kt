package mk.ry.redollars.data

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

class CredentialsTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val cipher = CredentialCipher { key }
    private var encrypted: String? = null
    private var legacy: String? = null
    private fun slot(codec: CredentialCipher = cipher) = CredentialSlot(
        "session", codec, { encrypted to legacy }, { encrypted = it; legacy = null },
    )

    @Test fun migrationReplacesPlaintextAndSurvivesReopen() = runBlocking {
        legacy = "fixture"
        assertEquals("fixture", slot().read())
        assertNull(legacy)
        assertNotNull(encrypted)
        assertNotEquals("fixture", encrypted)
        val stored = encrypted
        assertEquals("fixture", slot().read())
        assertEquals(stored, encrypted)
        slot().clear()
        assertNull(slot().read())
    }

    @Test fun corruptValuesNeverFallBackToOldToken() = runBlocking {
        encrypted = "bad data"
        legacy = "stale"
        assertNull(slot().read())
        encrypted = cipher.seal("push", "fixture")
        assertNull(slot().read())
        assertTrue(slot().write("new"))
        assertEquals("new", slot().read())
    }

    @Test fun unavailableKeyDoesNotOverwriteOldValueOrWriteNewPlaintext() = runBlocking {
        legacy = "old"
        val unavailable = slot(CredentialCipher { throw java.security.KeyStoreException("offline") })
        assertTrue(runCatching { unavailable.read() }.isFailure)
        assertTrue(runCatching { unavailable.write("new") }.isFailure)
        assertEquals("old", legacy)
        assertNull(encrypted)
        assertEquals("old", slot().read())
    }

    @Test fun logoutWinsAgainstDelayedMigrationAndWrite() = runBlocking {
        for (migrate in listOf(true, false)) {
            legacy = "legacy"
            val started = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            val store = slot(CredentialCipher {
                started.complete(Unit)
                check(release.await(5, TimeUnit.SECONDS))
                key
            })
            val late = async { if (migrate) store.read() != null else store.write("late") }
            try {
                withTimeout(3000) { started.await() }
                store.clear()
            } finally { release.countDown() }
            assertFalse(late.await())
            assertNull(encrypted)
            assertNull(legacy)
        }
    }

    @Test fun keysAndCallbacksAreIsolatedEvenAfterSameAccountSignsBackIn() {
        val first = AccountScope(42)
        val other = AccountScope(43)
        val guest = AccountScope(0)
        assertNotEquals(first.key("favorites"), other.key("favorites"))
        assertNotEquals(first.key("blocked"), guest.key("blocked"))
        assertTrue(first.accepts(first))
        assertFalse(other.accepts(first))
        assertFalse(guest.accepts(guest))
        assertFalse(AccountScope(42).accepts(first))
        assertEquals(first.key("favorites"), AccountScope(42).key("favorites"))
    }
}
