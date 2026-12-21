package ca.gestioncorrection.persistence;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import org.sqlite.mc.SQLiteMCChacha20Config;

/**
 * Gère l'initialisation de la clé de la version installée.
 *
 * @author AI
 */
public final class InstalledKey {
    /** Nom du marqueur indiquant qu'une clé a déjà été initialisée. */
    private static final String MARKER = "key-initialized";
    /** Dossier contenant le marqueur et la base installée. */
    private final Path directory;
    /** Coffre du compte courant utilisé pour conserver la clé. */
    private final KeyStore keyStore;

    /** Définit les opérations minimales fournies par le coffre utilisateur. */
    interface KeyStore {
        /**
         * Lit la clé enregistrée dans le coffre.
         * @return clé enregistrée, ou résultat vide si elle est absente
         * @throws IOException si le coffre ne peut pas être consulté
         */
        Optional<String> read() throws IOException;
        /**
         * Crée une entrée contenant la clé.
         * @param key clé à enregistrer
         * @throws IOException si l'entrée ne peut pas être créée
         */
        void create(String key) throws IOException;
    }

    /**
     * Configure le coffre système et le dossier propre à l'installation.
     * @return gestionnaire de clé du compte courant
     */
    public static InstalledKey forCurrentUser() {
        return new InstalledKey(Path.of(System.getProperty("user.home"), ".gestion-correction-installed"),
                new NativeKeyStore());
    }

    /**
     * Permet de remplacer le coffre dans les tests sans accéder aux données utilisateur.
     * @param directory dossier propre à l'installation
     * @param keyStore coffre dans lequel conserver la clé
     */
    InstalledKey(Path directory, KeyStore keyStore) {
        this.directory = directory;
        this.keyStore = keyStore;
    }

    /**
     * Initialise une seule fois la clé pendant l'installation.
     * @throws IOException si le coffre est inaccessible ou si une clé antérieure manque
     */
    public void initialize() throws IOException {
        Files.createDirectories(directory);
        try (FileChannel channel = FileChannel.open(directory.resolve("key.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = channel.lock()) {
            Optional<String> existing = keyStore.read();
            if (existing.isPresent()) {
                EncryptedDatabase.validateKey(existing.get());
            } else {
                if (Files.exists(directory.resolve(MARKER))
                        || Files.exists(directory.resolve("correction-encrypted.db"))
                        || Files.exists(directory.resolve("correction-encrypted.migration"))) {
                    throw new IOException("La clé existante est absente du coffre. Restaurez sa sauvegarde avant de continuer.");
                }
                byte[] random = new byte[32];
                new SecureRandom().nextBytes(random);
                try {
                    keyStore.create(HexFormat.of().formatHex(random));
                } finally {
                    java.util.Arrays.fill(random, (byte) 0);
                }
            }
            if (!Files.exists(directory.resolve(MARKER))) Files.createFile(directory.resolve(MARKER));
        }
    }

    /**
     * Lit la clé initialisée sans en créer une nouvelle.
     * @return clé de chiffrement
     * @throws IOException si la clé est inaccessible ou absente
     */
    public String read() throws IOException {
        String key = keyStore.read().orElseThrow(() -> new IOException(
                "La clé de la base est absente du coffre. Réinstallez ou restaurez sa sauvegarde."));
        EncryptedDatabase.validateKey(key);
        return key;
    }

    /**
     * Exporte la clé en clair sans remplacer un fichier existant.
     * @param destination nouveau fichier de sauvegarde
     * @throws IOException si le coffre ou le fichier est inaccessible
     */
    public void exportTo(Path destination) throws IOException {
        String key = read();
        byte[] content = (key + System.lineSeparator()).getBytes(StandardCharsets.US_ASCII);
        try (OutputStream output = Files.newOutputStream(destination,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            output.write(content);
        } catch (FileAlreadyExistsException exception) {
            throw new IOException("Le fichier existe déjà et n'a pas été remplacé.", exception);
        } catch (IOException exception) {
            throw new IOException("Impossible d'écrire la sauvegarde. Un fichier incomplet peut avoir été créé.", exception);
        } finally {
            Arrays.fill(content, (byte) 0);
        }
    }

    /**
     * Restaure une clé depuis un petit fichier texte sans remplacer la clé existante.
     * @param source fichier de sauvegarde
     * @throws IOException si le fichier, le coffre ou la base est inaccessible
     */
    public void restoreFrom(Path source) throws IOException {
        byte[] content;
        try (InputStream input = Files.newInputStream(source)) {
            content = input.readNBytes(257);
        }
        try {
            if (content.length > 256) throw new IOException("Le fichier de clé est trop volumineux.");
            String key = new String(content, StandardCharsets.UTF_8);
            if (key.startsWith("\uFEFF")) key = key.substring(1);
            restore(key.strip());
        } finally {
            Arrays.fill(content, (byte) 0);
        }
    }

    /**
     * Restaure une clé sauvegardée sans remplacer une clé présente.
     * @param key clé sauvegardée
     * @throws IOException si le coffre ou la base ne permet pas la restauration
     */
    public void restore(String key) throws IOException {
        EncryptedDatabase.validateKey(key);
        Files.createDirectories(directory);
        try (FileChannel channel = FileChannel.open(directory.resolve("key.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock lock = channel.lock()) {
            if (keyStore.read().isPresent()) {
                throw new IOException("Une clé est déjà présente dans le coffre ; elle ne sera pas remplacée.");
            }
            Path database = directory.resolve("correction-encrypted.db");
            if (Files.exists(database)) {
                String url = "jdbc:sqlite:" + database.toAbsolutePath().toUri().toASCIIString() + "?mode=ro";
                try (Connection connection = DriverManager.getConnection(url,
                        SQLiteMCChacha20Config.getDefault().withKey("raw:" + key).build().toProperties());
                     Statement statement = connection.createStatement();
                     ResultSet result = statement.executeQuery("SELECT count(*) FROM session")) {
                    if (!result.next()) throw new IOException("La base ne peut pas être vérifiée.");
                } catch (SQLException exception) {
                    throw new IOException("La clé ne permet pas de vérifier la base existante.", exception);
                }
            }
            keyStore.create(key);
            if (!Files.exists(directory.resolve(MARKER))) Files.createFile(directory.resolve(MARKER));
        }
    }

    /**
     * Ouvre la base distincte de la version installée.
     * @return connexion à la base chiffrée
     * @throws Exception si la clé ou la base est inaccessible
     */
    public Database openDatabase() throws Exception {
        return EncryptedDatabase.openWithKey(directory, read());
    }
}
