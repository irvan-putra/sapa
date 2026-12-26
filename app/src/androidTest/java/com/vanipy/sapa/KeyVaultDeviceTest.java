package com.vanipy.sapa;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The key vault on a real device, with disposable synthetic data. AndroidKeyStore does not exist on a
 * JVM, so this is the only place the encryption path runs. It writes a throwaway value and clears it,
 * and never touches a real key.
 */
@RunWith(AndroidJUnit4.class)
public class KeyVaultDeviceTest {

    private static final String SECRET = "SYNTHETIC-device-key-not-a-real-key";

    private Context ctx() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    @Test public void aSecretSurvivesTheKeystoreAndIsGoneAfterClear() throws Exception {
        KeyVault v = new KeyVault(ctx());
        v.clear();
        assertFalse("nothing is stored to begin with", v.has());
        v.save(SECRET);
        assertTrue("the vault reports a stored key", v.has());
        assertEquals("what comes back is what went in", SECRET, v.load());
        v.clear();
        assertFalse("clearing removes it", v.has());
        assertNull("and reading finds nothing", v.load());
    }

    @Test public void theStoredValueIsNotTheSecretInTheClear() throws Exception {
        KeyVault v = new KeyVault(ctx());
        v.clear();
        v.save(SECRET);
        try {
            String stored = ctx().getSharedPreferences("vault", Context.MODE_PRIVATE).getString("k", null);
            assertNotNull(stored);
            assertFalse("the secret must not be readable in prefs", stored.contains(SECRET));
            assertTrue("the value is an iv:ciphertext pair", stored.contains(":"));
        } finally {
            v.clear();
        }
    }

    @Test public void aCorruptValueFailsLoudlyRatherThanReturningGarbage() throws Exception {
        KeyVault v = new KeyVault(ctx());
        try {
            ctx().getSharedPreferences("vault", Context.MODE_PRIVATE).edit().putString("k", "AAAA:BBBB").commit();
            // The assertion is written the way round that a passing run actually executes: a fail()
            // on the not-throwing path would be a line this gate counts and no green run reaches.
            boolean refused = false;
            try {
                v.load();
            } catch (Exception expected) {
                refused = expected != null;
            }
            assertTrue("a corrupt value must not be handed back as a key", refused);
        } finally {
            v.clear();
        }
    }

    @Test public void aSecretIsTrimmedBeforeItIsStored() throws Exception {
        KeyVault v = new KeyVault(ctx());
        v.clear();
        v.save("  " + SECRET + "  ");
        assertEquals("surrounding spaces are dropped", SECRET, v.load());
        v.clear();
    }
}
