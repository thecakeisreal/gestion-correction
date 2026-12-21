package ca.gestioncorrection.persistence;

import com.sun.jna.Native;
import com.sun.jna.WString;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Vérifie le coffre Windows avec un identifiant temporaire unique. */
class NativeKeyStoreTest {
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void roundTripsWindowsCredential() throws Exception {
        String target = "ca.gestioncorrection.test." + UUID.randomUUID();
        NativeKeyStore store = new NativeKeyStore(target);
        String key = "1234567890abcdef".repeat(4);
        try {
            assertTrue(store.read().isEmpty());
            store.create(key);
            assertEquals(key, store.read().orElseThrow());
        } finally {
            boolean deleted = NativeKeyStore.WindowsCredentials.INSTANCE.CredDeleteW(new WString(target), 1, 0);
            int error = Native.getLastError();
            assertTrue(deleted || error == 1168, "Suppression de l'identifiant de test impossible : " + error);
        }
    }
}
