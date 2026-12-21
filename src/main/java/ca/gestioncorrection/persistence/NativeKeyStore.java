package ca.gestioncorrection.persistence;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * Accède au coffre du compte courant sans transmettre de clé à un processus.
 *
 * @author AI
 */
final class NativeKeyStore implements InstalledKey.KeyStore {
    /** Identifiant du service dans les coffres du système. */
    private static final String SERVICE = "ca.gestioncorrection.database";
    /** Identifiant de compte utilisé dans le trousseau macOS. */
    private static final byte[] MAC_ACCOUNT = "database-key".getBytes(StandardCharsets.UTF_8);
    /** Identifiant du service utilisé par Windows. */
    private final String service;
    /** Identifiant du service encodé en UTF-8 pour macOS. */
    private final byte[] macService;

    /** Utilise l'identifiant stable de l'application installée. */
    NativeKeyStore() {
        this(SERVICE);
    }

    /**
     * Permet d'isoler les identifiants créés par les tests natifs.
     * @param service identifiant du service dans le coffre
     */
    NativeKeyStore(String service) {
        this.service = service;
        this.macService = service.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public Optional<String> read() throws IOException {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) return readWindows();
        if (os.startsWith("mac")) return readMac();
        throw new IOException("Le coffre système est uniquement pris en charge sous Windows et macOS.");
    }

    @Override
    public void create(String key) throws IOException {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) {
            writeWindows(key);
        } else if (os.startsWith("mac")) {
            writeMac(key);
        } else {
            throw new IOException("Le coffre système est uniquement pris en charge sous Windows et macOS.");
        }
    }

    /** Représente la structure CREDENTIALW utilisée par le Gestionnaire d'identifiants. */
    @Structure.FieldOrder({"flags", "type", "targetName", "comment", "lastWritten", "blobSize",
            "blob", "persist", "attributeCount", "attributes", "targetAlias", "userName"})
    public static class Credential extends Structure {
        /** Indicateurs de l'identifiant Windows. */
        public int flags;
        /** Type d'identifiant Windows. */
        public int type;
        /** Nom de la cible de l'identifiant. */
        public WString targetName;
        /** Commentaire associé à l'identifiant. */
        public WString comment;
        /** Date de dernière écriture de l'identifiant. */
        public FileTime lastWritten;
        /** Taille en octets des données secrètes. */
        public int blobSize;
        /** Pointeur vers les données secrètes. */
        public Pointer blob;
        /** Portée de persistance de l'identifiant. */
        public int persist;
        /** Nombre d'attributs associés à l'identifiant. */
        public int attributeCount;
        /** Pointeur vers les attributs de l'identifiant. */
        public Pointer attributes;
        /** Alias de la cible, éventuellement absent. */
        public WString targetAlias;
        /** Nom d'utilisateur associé à l'identifiant. */
        public WString userName;

        /** Crée une structure destinée à l'écriture. */
        public Credential() {}

        /**
         * Lit une structure allouée par Windows.
         * @param pointer adresse de la structure native
         */
        public Credential(Pointer pointer) {
            super(pointer);
            read();
        }
    }

    /** Représente FILETIME intégré à CREDENTIALW. */
    @Structure.FieldOrder({"low", "high"})
    public static class FileTime extends Structure {
        /** Partie basse de l'horodatage FILETIME. */
        public int low;
        /** Partie haute de l'horodatage FILETIME. */
        public int high;

        /** Crée une structure FILETIME vide. */
        public FileTime() {}
    }

    /** Expose uniquement les fonctions de coffre nécessaires. */
    interface WindowsCredentials extends StdCallLibrary {
        /** Liaison avec la bibliothèque Windows des identifiants. */
        WindowsCredentials INSTANCE = Native.load("Advapi32", WindowsCredentials.class);
        /**
         * Lit un identifiant Windows.
         * @param target nom de la cible
         * @param type type d'identifiant
         * @param flags indicateurs de lecture
         * @param credential emplacement recevant le pointeur vers l'identifiant
         * @return {@code true} si la lecture a réussi
         */
        boolean CredReadW(WString target, int type, int flags, PointerByReference credential);
        /**
         * Enregistre un identifiant Windows.
         * @param credential structure de l'identifiant à écrire
         * @param flags indicateurs d'écriture
         * @return {@code true} si l'écriture a réussi
         */
        boolean CredWriteW(Credential credential, int flags);
        /**
         * Supprime un identifiant Windows.
         * @param target nom de la cible
         * @param type type d'identifiant
         * @param flags indicateurs de suppression
         * @return {@code true} si la suppression a réussi
         */
        boolean CredDeleteW(WString target, int type, int flags);
        /**
         * Libère un tampon alloué par le Gestionnaire d'identifiants.
         * @param buffer pointeur vers le tampon à libérer
         */
        void CredFree(Pointer buffer);
    }

    /** Expose les fonctions de mot de passe générique du trousseau macOS. */
    interface MacKeychain extends Library {
        /** Liaison avec le cadre Security de macOS. */
        MacKeychain INSTANCE = Native.load("/System/Library/Frameworks/Security.framework/Security", MacKeychain.class);
        /**
         * Recherche un mot de passe générique dans un trousseau.
         * @param keychain trousseau à consulter, ou {@code null} pour la recherche par défaut
         * @param serviceLength longueur en octets du service
         * @param service identifiant du service
         * @param accountLength longueur en octets du compte
         * @param account identifiant du compte
         * @param passwordLength emplacement recevant la longueur du mot de passe
         * @param password emplacement recevant le pointeur vers le mot de passe
         * @param item emplacement facultatif recevant l'élément du trousseau
         * @return code OSStatus, zéro en cas de succès
         */
        int SecKeychainFindGenericPassword(Pointer keychain, int serviceLength, byte[] service,
                int accountLength, byte[] account, IntByReference passwordLength,
                PointerByReference password, PointerByReference item);
        /**
         * Ajoute un mot de passe générique au trousseau.
         * @param keychain trousseau cible, ou {@code null} pour le trousseau par défaut
         * @param serviceLength longueur en octets du service
         * @param service identifiant du service
         * @param accountLength longueur en octets du compte
         * @param account identifiant du compte
         * @param passwordLength longueur en octets du mot de passe
         * @param password octets du mot de passe
         * @param item emplacement facultatif recevant l'élément créé
         * @return code OSStatus, zéro en cas de succès
         */
        int SecKeychainAddGenericPassword(Pointer keychain, int serviceLength, byte[] service,
                int accountLength, byte[] account, int passwordLength, byte[] password, PointerByReference item);
        /**
         * Libère le contenu alloué lors de la lecture du trousseau.
         * @param attributes pointeur facultatif vers les attributs
         * @param data pointeur vers les données à libérer
         * @return code OSStatus, zéro en cas de succès
         */
        int SecKeychainItemFreeContent(Pointer attributes, Pointer data);
    }

    /**
     * Lit un identifiant générique du compte Windows courant.
     * @return clé enregistrée, ou résultat vide si l'identifiant est absent
     * @throws IOException si le coffre est inaccessible ou contient une clé invalide
     */
    private Optional<String> readWindows() throws IOException {
        PointerByReference result = new PointerByReference();
        if (!WindowsCredentials.INSTANCE.CredReadW(new WString(service), 1, 0, result)) {
            int error = Native.getLastError();
            if (error == 1168) return Optional.empty();
            throw new IOException("Lecture du Gestionnaire d'identifiants impossible (Windows " + error + ").");
        }
        try {
            Credential credential = new Credential(result.getValue());
            if (credential.blobSize != 64 || credential.blob == null) {
                throw new IOException("La clé enregistrée dans le coffre est invalide.");
            }
            byte[] bytes = credential.blob.getByteArray(0, credential.blobSize);
            try {
                return Optional.of(new String(bytes, StandardCharsets.US_ASCII));
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
        } finally {
            WindowsCredentials.INSTANCE.CredFree(result.getValue());
        }
    }

    /**
     * Écrit la clé dans le coffre persistant du compte local.
     * @param key clé à enregistrer
     * @throws IOException si l'écriture dans le coffre échoue
     */
    private void writeWindows(String key) throws IOException {
        byte[] bytes = key.getBytes(StandardCharsets.US_ASCII);
        try (Memory memory = new Memory(bytes.length)) {
            try {
                memory.write(0, bytes, 0, bytes.length);
                Credential credential = new Credential();
                credential.type = 1;
                credential.targetName = new WString(service);
                credential.blobSize = bytes.length;
                credential.blob = memory;
                credential.persist = 2;
                if (!WindowsCredentials.INSTANCE.CredWriteW(credential, 0)) {
                    throw new IOException("Écriture dans le Gestionnaire d'identifiants impossible (Windows "
                            + Native.getLastError() + ").");
                }
            } finally {
                memory.clear();
            }
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    /**
     * Lit le mot de passe générique du trousseau de session.
     * @return clé enregistrée, ou résultat vide si l'identifiant est absent
     * @throws IOException si le trousseau est inaccessible, invalide ou ne peut pas être libéré
     */
    private Optional<String> readMac() throws IOException {
        IntByReference length = new IntByReference();
        PointerByReference password = new PointerByReference();
        int status = MacKeychain.INSTANCE.SecKeychainFindGenericPassword(null, macService.length, macService,
                MAC_ACCOUNT.length, MAC_ACCOUNT, length, password, null);
        if (status == -25300) return Optional.empty();
        if (status != 0) throw new IOException("Lecture du trousseau impossible (macOS " + status + ").");
        try {
            if (length.getValue() != 64) throw new IOException("La clé enregistrée dans le trousseau est invalide.");
            byte[] bytes = password.getValue().getByteArray(0, length.getValue());
            try {
                return Optional.of(new String(bytes, StandardCharsets.US_ASCII));
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
        } finally {
            int result = MacKeychain.INSTANCE.SecKeychainItemFreeContent(null, password.getValue());
            if (result != 0) throw new IOException("Libération du trousseau impossible (macOS " + result + ").");
        }
    }

    /**
     * Crée le mot de passe générique sans remplacer un élément existant.
     * @param key clé à enregistrer
     * @throws IOException si l'écriture dans le trousseau échoue
     */
    private void writeMac(String key) throws IOException {
        byte[] bytes = key.getBytes(StandardCharsets.US_ASCII);
        try {
            int status = MacKeychain.INSTANCE.SecKeychainAddGenericPassword(null, macService.length, macService,
                    MAC_ACCOUNT.length, MAC_ACCOUNT, bytes.length, bytes, null);
            if (status != 0) throw new IOException("Écriture dans le trousseau impossible (macOS " + status + ").");
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }
}
