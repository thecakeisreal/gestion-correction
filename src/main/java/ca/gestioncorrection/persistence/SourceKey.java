package ca.gestioncorrection.persistence;

import org.sqlite.mc.SQLiteMCChacha20Config;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Properties;

/**
 * Sauvegarde et restaure la clé du fichier de configuration utilisé en exécution depuis les sources.
 *
 * @author AI
 */
public final class SourceKey {
    /** Fichier de configuration lu au démarrage depuis les sources. */
    private final Path envFile;
    /** Base dont la clé doit être vérifiée lorsqu'elle existe. */
    private final Path databaseFile;

    /**
     * Configure les chemins de la configuration et de la base locale.
     * @param envFile fichier contenant {@code DB_KEY}
     * @param directory dossier contenant la base chiffrée
     */
    public SourceKey(Path envFile, Path directory) {
        this.envFile = envFile.toAbsolutePath();
        this.databaseFile = directory.resolve("correction-encrypted.db").toAbsolutePath();
    }

    /**
     * Exporte la clé courante après vérification de la base, sans remplacer de fichier.
     * @param destination fichier de sauvegarde à créer
     * @throws IOException si la configuration, la base ou la destination est inaccessible
     * @throws IllegalArgumentException si la clé configurée est invalide
     */
    public void exportTo(Path destination) throws IOException {
        String key = EncryptedDatabase.loadKey(envFile);
        verifyDatabase(key);
        byte[] bytes = (key + System.lineSeparator()).getBytes(StandardCharsets.US_ASCII);
        try {
            Files.write(destination, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    /**
     * Restaure une clé absente ou vide, sans remplacer une clé configurée.
     * Une base existante doit pouvoir être ouverte avec la clé sauvegardée.
     * @param source fichier de sauvegarde à lire
     * @throws IOException si le fichier, la configuration ou la vérification de la base échoue
     * @throws IllegalArgumentException si la clé sauvegardée est invalide
     */
    public void restoreFrom(Path source) throws IOException {
        byte[] bytes;
        try (var input = Files.newInputStream(source)) {
            bytes = input.readNBytes(257);
        }
        try {
            if (bytes.length > 256) throw new IOException("Le fichier de clé est trop volumineux.");
            String key = new String(bytes, StandardCharsets.UTF_8);
            if (key.startsWith("\uFEFF")) key = key.substring(1);
            key = key.strip();
            EncryptedDatabase.validateKey(key);
            verifyDatabase(key);
            writeMissingKey(key);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    /**
     * Vérifie la clé sans modifier ou créer la base existante.
     * @param key clé à vérifier
     * @throws IOException si la base ne peut pas être ouverte avec cette clé
     */
    private void verifyDatabase(String key) throws IOException {
        if (!Files.exists(databaseFile)) return;
        String url = "jdbc:sqlite:" + databaseFile.toUri().toASCIIString() + "?mode=ro";
        try (Connection connection = DriverManager.getConnection(url,
                SQLiteMCChacha20Config.getDefault().withKey("raw:" + key).build().toProperties());
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM session")) {
            if (!result.next()) throw new IOException("La base ne peut pas être vérifiée.");
        } catch (SQLException exception) {
            throw new IOException("La clé ne permet pas de vérifier la base existante.", exception);
        }
    }

    /**
     * Sérialise les restaurations et ajoute la clé uniquement à une configuration sans clé effective.
     * @param key clé à enregistrer
     * @throws IOException si la configuration contient déjà une clé ou ne peut pas être mise à jour
     */
    private void writeMissingKey(String key) throws IOException {
        Path parent = envFile.getParent();
        Files.createDirectories(parent);
        try (FileChannel channel = FileChannel.open(envFile, StandardOpenOption.CREATE, StandardOpenOption.READ,
                StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
             FileLock lock = channel.lock()) {
            long length = channel.size();
            if (length > Integer.MAX_VALUE) throw new IOException("Le fichier .env est trop volumineux.");
            ByteBuffer data = ByteBuffer.allocate((int) length);
            while (data.hasRemaining()) {
                if (channel.read(data) < 0) throw new IOException("Le fichier .env a changé pendant sa lecture.");
            }
            data.flip();
            String original = StandardCharsets.UTF_8.newDecoder().decode(data).toString();
            String propertiesText = original.startsWith("\uFEFF") ? original.substring(1) : original;
            Properties properties = new Properties();
            properties.load(new StringReader(propertiesText));
            if (properties.getProperty("DB_KEY") != null && !properties.getProperty("DB_KEY").isBlank()) {
                throw new IOException("Une clé est déjà configurée ; elle ne sera pas remplacée.");
            }
            String separator = original.isEmpty() || original.endsWith("\n") || original.endsWith("\r")
                    ? "" : System.lineSeparator();
            String updated = original + separator + "DB_KEY=" + key + System.lineSeparator();
            Properties result = new Properties();
            result.load(new StringReader(updated.startsWith("\uFEFF") ? updated.substring(1) : updated));
            if (!key.equals(result.getProperty("DB_KEY"))) {
                throw new IOException("Le format du fichier .env empêche la restauration de la clé.");
            }
            if (channel.size() != length) throw new IOException("Le fichier .env a changé pendant la restauration.");
            byte[] addition = (separator + "DB_KEY=" + key + System.lineSeparator()).getBytes(StandardCharsets.UTF_8);
            try {
                channel.position(length);
                ByteBuffer buffer = ByteBuffer.wrap(addition);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            } catch (IOException failure) {
                try {
                    channel.truncate(length);
                    channel.force(true);
                } catch (IOException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                    throw new IOException("La restauration a échoué et le fichier .env peut être incomplet.", failure);
                }
                throw failure;
            } finally {
                Arrays.fill(addition, (byte) 0);
            }
        }
    }
}
