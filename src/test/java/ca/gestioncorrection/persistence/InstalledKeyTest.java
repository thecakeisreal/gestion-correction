package ca.gestioncorrection.persistence;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Vérifie l'initialisation sans accéder au coffre ni aux données réels. */
class InstalledKeyTest {
    @TempDir Path temp;

    /** Simule un coffre dont les erreurs restent visibles. */
    private static class FakeStore implements InstalledKey.KeyStore {
        String key;
        boolean fail;
        int writes;

        @Override public Optional<String> read() throws IOException {
            if (fail) throw new IOException("coffre inaccessible");
            return Optional.ofNullable(key);
        }

        @Override public void create(String value) throws IOException {
            if (fail) throw new IOException("coffre inaccessible");
            key = value;
            writes++;
        }
    }

    @Test void initializesOnceAndOpensEncryptedDatabase() throws Exception {
        FakeStore store = new FakeStore();
        InstalledKey installed = new InstalledKey(temp, store);
        installed.initialize();
        String key = installed.read();
        assertTrue(key.matches("[0-9a-f]{64}"));
        installed.initialize();
        assertEquals(1, store.writes);
        assertEquals(key, installed.read());
        try (Database database = installed.openDatabase()) {
            database.execute("INSERT INTO session(nom) VALUES (?)", "test");
        }
        try (Database database = installed.openDatabase()) {
            assertEquals(1, database.query("SELECT * FROM session").size());
        }
    }

    @Test void missingKeyDoesNotReplaceExistingInitialization() throws Exception {
        FakeStore store = new FakeStore();
        InstalledKey installed = new InstalledKey(temp, store);
        installed.initialize();
        store.key = null;
        assertThrows(IOException.class, installed::initialize);
        assertThrows(IOException.class, installed::read);
        assertEquals(1, store.writes);
    }

    @Test void missingKeyDoesNotReplaceExistingDatabase() throws Exception {
        Files.write(temp.resolve("correction-encrypted.db"), new byte[]{1});
        FakeStore store = new FakeStore();
        assertThrows(IOException.class, () -> new InstalledKey(temp, store).initialize());
        assertEquals(0, store.writes);
    }

    @Test void vaultFailureIsNotTreatedAsMissingKey() {
        FakeStore store = new FakeStore();
        store.fail = true;
        assertThrows(IOException.class, () -> new InstalledKey(temp, store).initialize());
        Path backup = temp.resolve("backup.txt");
        assertThrows(IOException.class, () -> new InstalledKey(temp, store).exportTo(backup));
        assertFalse(Files.exists(backup));
        assertEquals(0, store.writes);
    }

    @Test void restoreVerifiesExistingDatabaseAndNeverOverwritesKey() throws Exception {
        FakeStore store = new FakeStore();
        InstalledKey installed = new InstalledKey(temp, store);
        installed.initialize();
        String original = installed.read();
        try (Database database = installed.openDatabase()) {
            database.execute("INSERT INTO session(nom) VALUES (?)", "test");
        }
        assertThrows(IOException.class, () -> installed.restore("0".repeat(64)));
        store.key = null;
        assertThrows(IOException.class, () -> installed.restore("0".repeat(64)));
        assertTrue(store.read().isEmpty());
        installed.restore(original);
        try (Database database = installed.openDatabase()) {
            assertEquals(1, database.query("SELECT * FROM session").size());
        }
    }

    @Test void exportsAndRestoresTextBackupWithoutReplacingFilesOrExistingKey() throws Exception {
        FakeStore store = new FakeStore();
        InstalledKey installed = new InstalledKey(temp, store);
        installed.initialize();
        String original = installed.read();
        try (Database database = installed.openDatabase()) {
            database.execute("INSERT INTO session(nom) VALUES (?)", "test");
        }
        Path backup = temp.resolve("backup.txt");
        installed.exportTo(backup);
        assertEquals(original, Files.readString(backup).strip());
        assertThrows(IOException.class, () -> installed.exportTo(backup));
        assertEquals(original, Files.readString(backup).strip());
        assertThrows(IOException.class, () -> installed.restoreFrom(backup));
        store.key = null;
        Files.writeString(backup, "\uFEFF" + original + "\r\n");
        installed.restoreFrom(backup);
        assertEquals(original, installed.read());
        try (Database database = installed.openDatabase()) {
            assertEquals(1, database.query("SELECT * FROM session").size());
        }
    }

    @Test void rejectsInvalidOversizedAndWrongKeyFiles() throws Exception {
        FakeStore store = new FakeStore();
        InstalledKey installed = new InstalledKey(temp, store);
        installed.initialize();
        try (Database database = installed.openDatabase()) {
            database.execute("INSERT INTO session(nom) VALUES (?)", "test");
        }
        store.key = null;
        Path backup = temp.resolve("backup.txt");
        Files.writeString(backup, "clé invalide");
        assertThrows(IllegalArgumentException.class, () -> installed.restoreFrom(backup));
        Files.writeString(backup, "0".repeat(257));
        assertThrows(IOException.class, () -> installed.restoreFrom(backup));
        Files.writeString(backup, "0".repeat(64));
        assertThrows(IOException.class, () -> installed.restoreFrom(backup));
        assertTrue(store.read().isEmpty());
    }
}
