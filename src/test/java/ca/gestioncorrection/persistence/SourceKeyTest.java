package ca.gestioncorrection.persistence;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Vérifie la sauvegarde et la restauration de la clé de développement. */
class SourceKeyTest {
    private static final String KEY = "0123456789abcdef".repeat(4);
    @TempDir Path temp;

    @Test
    void exportsAndRestoresWithoutReplacingConfiguration() throws Exception {
        Path env = temp.resolve(".env");
        Path backup = temp.resolve("backup.txt");
        Files.writeString(env, "DB_KEY=" + KEY + "\nOTHER=value\n");
        try (Database database = EncryptedDatabase.open(temp, env)) {
            database.execute("INSERT INTO session(nom) VALUES (?)", "test");
        }
        SourceKey source = new SourceKey(env, temp);
        source.exportTo(backup);
        assertEquals(KEY, Files.readString(backup).strip());
        assertThrows(IOException.class, () -> source.exportTo(backup));
        assertThrows(IOException.class, () -> source.restoreFrom(backup));
        Files.writeString(env, "# configuration\nDB_KEY=\nOTHER=value\n");
        source.restoreFrom(backup);
        assertTrue(Files.readString(env).contains("OTHER=value"));
        try (Database database = EncryptedDatabase.open(temp, env)) {
            assertEquals(1, database.query("SELECT * FROM session").size());
        }
    }

    @Test
    void refusesWrongOrInvalidKeysAndPreservesEmptyConfiguration() throws Exception {
        Path env = temp.resolve(".env");
        Path backup = temp.resolve("backup.txt");
        Files.writeString(env, "DB_KEY=" + KEY + "\n");
        try (Database ignored = EncryptedDatabase.open(temp, env)) {
            // La base sert à vérifier que la clé importée est la bonne.
        }
        Files.writeString(env, "DB_KEY=\n");
        SourceKey source = new SourceKey(env, temp);
        Files.writeString(backup, "0".repeat(64));
        assertThrows(IOException.class, () -> source.restoreFrom(backup));
        assertEquals("DB_KEY=\n", Files.readString(env));
        Files.writeString(backup, "0".repeat(257));
        assertThrows(IOException.class, () -> source.restoreFrom(backup));
        Files.writeString(backup, "invalide");
        assertThrows(IllegalArgumentException.class, () -> source.restoreFrom(backup));
        assertEquals("DB_KEY=\n", Files.readString(env));
        Files.writeString(env, "DB_KEY=" + "0".repeat(64));
        Path export = temp.resolve("wrong-export.txt");
        assertThrows(IOException.class, () -> source.exportTo(export));
        assertFalse(Files.exists(export));
    }

    @Test
    void restoresMissingFileAndRefusesMalformedProperties() throws Exception {
        Path env = temp.resolve(".env");
        Path backup = temp.resolve("backup.txt");
        Files.writeString(backup, "\uFEFF" + KEY + "\r\n");
        SourceKey source = new SourceKey(env, temp);
        source.restoreFrom(backup);
        assertEquals(KEY, EncryptedDatabase.loadKey(env));
        Files.writeString(env, "OTHER=continued\\");
        assertThrows(IOException.class, () -> source.restoreFrom(backup));
        assertEquals("OTHER=continued\\", Files.readString(env));
    }
}
