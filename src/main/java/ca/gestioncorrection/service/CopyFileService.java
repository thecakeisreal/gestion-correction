package ca.gestioncorrection.service;

import ca.gestioncorrection.persistence.Database;

import java.io.IOException;
import java.nio.file.*;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.security.SecureRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Importe, anonymise et aplatit les dossiers de copies sans écraser les destinations.
 * La correspondance des noms originaux est conservée dans la base locale.
 *
 * @author AI
 */
public final class CopyFileService {
    /** Préfixe des noms de dossiers anonymisés. */
    private static final String ANONYMOUS_PREFIX = "Copie-";
    /** Caractères utilisés pour construire les alias. */
    private static final char[] ALIAS_CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray();
    /** Générateur utilisé pour choisir les caractères des alias. */
    private static final SecureRandom ALIAS_RANDOM = new SecureRandom();
    /** Numéro d'élève éventuellement placé entre parenthèses à la fin du nom. */
    private static final Pattern STUDENT_NUMBER_SUFFIX = Pattern.compile("^(.*?)\\s*\\(([^()]*)\\)$");

    /**
     * Associe les chemins originaux et anonymisés pour permettre une restauration exacte.
     * @param original chemin avant anonymisation
     * @param anonymised chemin après anonymisation
     */
    private record FileRename(Path original, Path anonymised) {}

    /**
     * Instantané vérifié avant l'aplatissement confirmé par l'utilisateur.
     * @param copy dossier racine de la copie
     * @param selected sous-dossier à conserver
     * @param snapshot contenu observé lors de la préparation
     * @author AI
     */
    public record FlattenPlan(Path copy, Path selected, List<Path> snapshot) {
        /** Protège l'instantané contre les modifications depuis l'appelant. */
        public FlattenPlan {
            snapshot = List.copyOf(snapshot);
        }
    }

    /** Formats de nommage utilisés pour associer les noms de dossier aux champs de l'étudiant. */
    public enum StudentNameFormat {
        /** Prénom et nom suivis du numéro étudiant entre parenthèses. */
        FIRST_LAST_WITH_DA("Prénom Nom (DA)", true, false),
        /** Nom et prénom séparés par une virgule, suivis du numéro étudiant. */
        LAST_FIRST_WITH_DA("Nom, Prénom (DA)", true, true),
        /** Prénom suivi du nom, sans numéro étudiant. */
        FIRST_LAST("Prénom Nom", false, false),
        /** Nom et prénom séparés par une virgule, sans numéro étudiant. */
        LAST_FIRST("Nom, Prénom", false, true);

        /** Libellé présenté à l'utilisateur. */
        private final String label;
        /** Indique si un numéro d'élève est attendu. */
        private final boolean withDa;
        /** Indique si le nom et le prénom sont séparés par une virgule. */
        private final boolean commaSeparated;

        /**
         * Définit un format d'identité pour l'importation.
         * @param label libellé affiché
         * @param withDa indique si le numéro d'élève est requis
         * @param commaSeparated indique si les noms sont séparés par une virgule
         */
        StudentNameFormat(String label, boolean withDa, boolean commaSeparated) {
            this.label = label;
            this.withDa = withDa;
            this.commaSeparated = commaSeparated;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Base conservant les copies et leurs noms. */
    private final Database db;
    /**
     * Initialise le service avec la base contenant les copies.
     * @param db base utilisée pour conserver les associations et les renommages
     */
    public CopyFileService(Database db) { this.db = db; }

    /**
     * Résout un chemin et exige un dossier existant qui n'est pas un lien symbolique.
     * @param text chemin saisi par l'utilisateur
     * @return chemin absolu normalisé du dossier
     * @throws IOException si le dossier n'est pas configuré ou accessible
     */
    public static Path directory(String text) throws IOException {
        if (text == null || text.isBlank()) throw new IOException("Le dossier n'est pas configuré.");
        Path p = Path.of(text).toAbsolutePath().normalize();
        if (!Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Dossier inaccessible ou lien symbolique : " + p);
        return p;
    }

    /**
     * Résout un nom de copie directement sous sa racine sans autoriser de traversée.
     * @param root dossier racine absolu et normalisé
     * @param name nom d'un seul dossier enfant
     * @return chemin normalisé du dossier enfant
     * @throws IOException si le nom ne désigne pas un enfant direct
     */
    public static Path child(Path root, String name) throws IOException {
        if (name == null || name.isBlank() || name.equals(".") || name.equals("..") || !Path.of(name).getFileName().toString().equals(name))
            throw new IOException("Nom de dossier invalide : " + name);
        Path p = root.resolve(name).normalize();
        if (!root.equals(p.getParent())) throw new IOException("Dossier hors du répertoire des copies.");
        return p;
    }

    /**
     * Importe les sous-dossiers directs non enregistrés et reconnaît les formats « Nom, Prénom »
     * et « Prénom Nom (DA) ».
     * Un conflit avec le nom original d'une copie anonymisée interrompt l'importation.
     * @param evaluation identifiant de l'évaluation
     * @param root dossier contenant les copies
     * @throws Exception si la lecture du dossier ou l'écriture en base échoue
     */
    public void scan(long evaluation, Path root) throws Exception {
        scanFolders(evaluation, root, CopyFileService::studentIdentity);
    }

    /**
     * Importe les sous-dossiers en appliquant le format d'identité choisi.
     * @param evaluation identifiant de l'évaluation
     * @param root dossier contenant les copies
     * @param format format de nommage à appliquer
     * @throws Exception si la lecture du dossier ou l'écriture en base échoue
     */
    public void scan(long evaluation, Path root, StudentNameFormat format) throws Exception {
        Objects.requireNonNull(format, "Le format des noms doit être choisi.");
        scanFolders(evaluation, root, folderName -> studentIdentity(folderName, format));
    }

    /**
     * Importe les sous-dossiers absents de l'évaluation en analysant leurs noms.
     * @param evaluation identifiant de l'évaluation
     * @param root dossier contenant les copies
     * @param identityParser analyseur d'identité appliqué aux noms de dossiers
     * @throws Exception si la lecture des dossiers ou l'enregistrement en base échoue
     */
    private void scanFolders(long evaluation, Path root, Function<String, StudentIdentity> identityParser)
            throws Exception {
        try (Stream<Path> stream = Files.list(root)) {
            for (Path p : stream.filter(x -> Files.isDirectory(x, LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
                String name = p.getFileName().toString();
                List<Map<String, Object>> existing = db.query("SELECT dossier FROM copie WHERE evaluation_id=? AND (dossier=? OR original=?)", evaluation, name, name);
                if (!existing.isEmpty()) {
                    if (!existing.get(0).get("dossier").toString().equals(name))
                        throw new IOException("Un dossier porte le nom original d'une copie anonymisée : " + p + ". Vérifiez les copies avant l'importation.");
                    continue;
                }
                StudentIdentity student = identityParser.apply(name);
                db.insert("INSERT INTO copie(evaluation_id,dossier,original,nom,prenom,da) VALUES(?,?,?,?,?,?)",
                        evaluation, name, name, student.nom(), student.prenom(), student.da());
            }
        }
    }

    /**
     * Champs identifiants extraits du nom d'un dossier de copie.
     * @param nom nom de famille de l'élève
     * @param prenom prénom de l'élève
     * @param da numéro d'élève extrait du nom du dossier
     */
    private record StudentIdentity(String nom, String prenom, String da) {}

    /**
     * Reconnaît les noms « Nom, Prénom » et « Prénom Nom (DA) »; le numéro de DA reste facultatif.
     * @param folderName nom du dossier importé
     * @return identité détectée, ou champs vides si le format n'est pas reconnu
     */
    private static StudentIdentity studentIdentity(String folderName) {
        String identity = folderName.trim();
        String da = "";
        Matcher numberMatcher = STUDENT_NUMBER_SUFFIX.matcher(identity);
        if (numberMatcher.matches()) {
            identity = numberMatcher.group(1).trim();
            da = numberMatcher.group(2).trim();
        }

        int comma = identity.indexOf(',');
        if (comma >= 0) {
            String nom = identity.substring(0, comma).trim();
            String prenom = identity.substring(comma + 1).trim();
            return nom.isEmpty() || prenom.isEmpty()
                    ? new StudentIdentity("", "", "")
                    : new StudentIdentity(nom, prenom, da);
        }

        String[] parts = identity.split("\\s+", 2);
        return parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()
                ? new StudentIdentity("", "", "")
                : new StudentIdentity(parts[1].trim(), parts[0].trim(), da);
    }

    /**
     * Extrait une identité d'un nom de dossier selon le format choisi.
     * @param folderName nom du dossier importé
     * @param format format de nom attendu
     * @return identité détectée, ou champs vides si le format n'est pas reconnu
     */
    private static StudentIdentity studentIdentity(String folderName, StudentNameFormat format) {
        String identity = folderName.trim();
        String da = "";
        Matcher numberMatcher = STUDENT_NUMBER_SUFFIX.matcher(identity);
        if (format.withDa) {
            if (!numberMatcher.matches() || numberMatcher.group(2).isBlank()) return emptyIdentity();
            identity = numberMatcher.group(1).trim();
            da = numberMatcher.group(2).trim();
        } else if (numberMatcher.matches()) {
            return emptyIdentity();
        }

        if (format.commaSeparated) {
            int comma = identity.indexOf(',');
            if (comma <= 0 || comma != identity.lastIndexOf(',')) return emptyIdentity();
            String nom = identity.substring(0, comma).trim();
            String[] firstNames = identity.substring(comma + 1).trim().split("\\s+");
            if (nom.isBlank() || firstNames[0].isBlank()) return emptyIdentity();
            if (firstNames.length > 1) {
                nom += " " + String.join(" ", java.util.Arrays.copyOfRange(firstNames, 1, firstNames.length));
            }
            return new StudentIdentity(nom, firstNames[0], da);
        }

        if (identity.contains(",")) return emptyIdentity();
        String[] names = identity.split("\\s+");
        if (names.length < 2 || names[0].isBlank()) return emptyIdentity();
        return new StudentIdentity(String.join(" ", java.util.Arrays.copyOfRange(names, 1, names.length)),
                names[0], da);
    }

    /**
     * Crée une identité sans champs reconnus.
     * @return identité dont le nom, le prénom et le numéro sont vides
     */
    private static StudentIdentity emptyIdentity() {
        return new StudentIdentity("", "", "");
    }

    /**
     * Crée un dossier de copie vide et son entrée de base de données.
     * @param evaluation identifiant de l'évaluation
     * @param root dossier contenant les copies
     * @param nom nom de famille
     * @param prenom prénom
     * @return identifiant de la copie créée
     * @throws Exception si la création du dossier ou l'enregistrement échoue
     */
    public long createEmptyCopy(long evaluation, Path root, String nom, String prenom) throws Exception {
        return createEmptyCopy(evaluation, root, nom, prenom, "");
    }

    /**
     * Crée une copie physique en enregistrant aussi le numéro de DA facultatif.
     * @param evaluation identifiant de l'évaluation
     * @param root dossier contenant les copies
     * @param nom nom de famille
     * @param prenom prénom
     * @param da numéro étudiant facultatif
     * @return identifiant de la copie créée
     * @throws Exception si la création du dossier ou l'enregistrement échoue
     */
    public long createEmptyCopy(long evaluation, Path root, String nom, String prenom, String da) throws Exception {
        String studentName = requiredStudentName(nom, "nom");
        String studentFirstName = requiredStudentName(prenom, "prénom");
        String folderName = copyFolderName(studentName, studentFirstName);
        Path copiesRoot = directory(root.toString());
        Path folder = child(copiesRoot, folderName);
        Files.createDirectory(folder);
        try {
            return db.insert("INSERT INTO copie(evaluation_id,dossier,original,nom,prenom,da) VALUES(?,?,?,?,?,?)",
                    evaluation, folderName, folderName, studentName, studentFirstName, da.trim());
        } catch (Exception failure) {
            try {
                Files.delete(folder);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * Enregistre une copie vide sans créer de dossier physique.
     * @param evaluation identifiant de l'évaluation
     * @param nom nom de famille
     * @param prenom prénom
     * @return identifiant de la copie créée
     * @throws Exception si la validation ou l'enregistrement échoue
     */
    public long createEmptyCopyWithoutFolder(long evaluation, String nom, String prenom) throws Exception {
        return createEmptyCopyWithoutFolder(evaluation, nom, prenom, "");
    }

    /**
     * Enregistre une copie sans dossier avec son numéro de DA facultatif.
     * @param evaluation identifiant de l'évaluation
     * @param nom nom de famille
     * @param prenom prénom
     * @param da numéro étudiant facultatif
     * @return identifiant de la copie créée
     * @throws Exception si la validation ou l'enregistrement échoue
     */
    public long createEmptyCopyWithoutFolder(long evaluation, String nom, String prenom, String da) throws Exception {
        String studentName = requiredStudentName(nom, "nom");
        String studentFirstName = requiredStudentName(prenom, "prénom");
        String folderName = copyFolderName(studentName, studentFirstName);
        return db.insert("INSERT INTO copie(evaluation_id,dossier,original,nom,prenom,da) VALUES(?,?,?,?,?,?)",
                evaluation, folderName, folderName, studentName, studentFirstName, da.trim());
    }

    /**
     * Crée un dossier vide pour une équipe et enregistre son nom comme unique identité.
     * @param evaluation identifiant de l'évaluation
     * @param root dossier contenant les copies
     * @param name nom de l'équipe
     * @return identifiant de la copie créée
     * @throws Exception si la création du dossier ou l'enregistrement échoue
     */
    public long createEmptyTeamCopy(long evaluation, Path root, String name) throws Exception {
        String teamName = teamFolderName(name);
        Path copiesRoot = directory(root.toString());
        Path folder = child(copiesRoot, teamName);
        Files.createDirectory(folder);
        try {
            return db.insert(
                    "INSERT INTO copie(evaluation_id,dossier,original,nom,association_type) VALUES(?,?,?,?,?)",
                    evaluation, teamName, teamName, teamName, "EQUIPE");
        } catch (Exception failure) {
            try {
                Files.delete(folder);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * Enregistre une copie vide d'équipe sans créer de dossier physique.
     * @param evaluation identifiant de l'évaluation
     * @param name nom de l'équipe
     * @return identifiant de la copie créée
     * @throws Exception si la validation ou l'enregistrement échoue
     */
    public long createEmptyTeamCopyWithoutFolder(long evaluation, String name) throws Exception {
        String teamName = teamFolderName(name);
        return db.insert(
                "INSERT INTO copie(evaluation_id,dossier,original,nom,association_type) VALUES(?,?,?,?,?)",
                evaluation, teamName, teamName, teamName, "EQUIPE");
    }

    /**
     * Exige un nom d'élève non vide et le normalise pour les données persistées.
     * @param value nom ou prénom à vérifier
     * @param field description du champ
     * @return valeur sans espaces aux extrémités
     * @throws IllegalArgumentException si la valeur est absente ou vide
     */
    private static String requiredStudentName(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Le nom et le prénom sont obligatoires.");
        }
        return value.trim();
    }

    /**
     * Construit un nom de dossier valide sans créer le dossier correspondant.
     * @param nom nom de famille de l'élève
     * @param prenom prénom de l'élève
     * @return nom de dossier au format « nom, prénom »
     */
    private static String copyFolderName(String nom, String prenom) {
        String folderName = nom + ", " + prenom;
        return validFolderName(folderName,
                "Le nom ou le prénom contient un caractère interdit dans un nom de dossier Windows.");
    }

    /**
     * Normalise le nom d'équipe et vérifie qu'il peut aussi nommer un dossier sous Windows.
     * @param name nom d'équipe à vérifier
     * @return nom sans espaces aux extrémités
     * @throws IllegalArgumentException si le nom est vide ou invalide pour un dossier
     */
    private static String teamFolderName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Le nom de l'équipe est obligatoire.");
        }
        return validFolderName(name.trim(),
                "Le nom de l'équipe contient un caractère interdit dans un nom de dossier Windows.");
    }

    /**
     * Applique les restrictions Windows communes aux noms de dossiers de copie.
     * @param folderName nom de dossier à valider
     * @param errorMessage message à utiliser si le nom du dossier est invalide
     * @return nom de dossier validé
     * @throws IllegalArgumentException si le nom contient des caractères interdits
     */
    private static String validFolderName(String folderName, String errorMessage) {
        if (folderName.matches(".*[<>:\"/\\\\|?*\\p{Cntrl}].*") || folderName.endsWith(".")
                || folderName.endsWith(" ")) {
            throw new IllegalArgumentException(errorMessage);
        }
        return folderName;
    }

    /**
     * Renomme une copie et les fichiers portant le nom de l'élève, puis met à jour leur état en base.
     * En cas d'échec, tente de revenir aux noms précédents et signale explicitement toute annulation impossible.
     * @param root dossier contenant les copies
     * @param copy ligne SQLite de la copie, incluant son identifiant et ses noms de dossier
     * @param anonymise {@code true} pour anonymiser, {@code false} pour rétablir le nom original
     * @throws Exception si la copie, la destination, le déplacement ou la transaction est invalide
     */
    public void rename(Path root, Map<String, Object> copy, boolean anonymise) throws Exception {
        long id = ((Number) copy.get("id")).longValue();
        boolean anonymous = ((Number) copy.get("anonyme")).intValue() != 0;
        if (anonymous == anonymise) throw new IllegalArgumentException(anonymise ? "Cette copie est déjà anonymisée." : "Cette copie n'est pas anonymisée.");
        String oldName = copy.get("dossier").toString();
        String newName = anonymise ? uniqueAnonymousName(root) : copy.get("original").toString();
        Path from = child(root, oldName), to = child(root, newName);
        if (!Files.isDirectory(from, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Dossier de copie introuvable ou lien symbolique : " + from);
        if (Files.exists(to, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Le dossier de destination existe déjà : " + to);

        List<FileRename> fileRenames = anonymise
                ? planFileRenames(from, Objects.toString(copy.get("nom"), ""),
                        Objects.toString(copy.get("prenom"), ""), newName)
                : db.query("SELECT chemin_original,chemin_anonyme FROM copie_fichier_anonyme WHERE copie_id=?",
                        id).stream().map(row -> new FileRename(Path.of(row.get("chemin_original").toString()),
                        Path.of(row.get("chemin_anonyme").toString()))).toList();
        validateFileRenames(from, fileRenames, anonymise);
        db.beginTransaction();
        boolean moved = false;
        List<FileRename> renamedFiles = new ArrayList<>();
        try {
            if (anonymise) {
                for (FileRename rename : fileRenames) {
                    db.execute("INSERT INTO copie_fichier_anonyme(copie_id,chemin_original,chemin_anonyme) VALUES(?,?,?)",
                            id, rename.original().toString(), rename.anonymised().toString());
                }
            }
            db.execute("UPDATE copie SET dossier=?,anonyme=? WHERE id=?", newName, anonymise ? 1 : 0, id);
            for (FileRename rename : fileRenames) {
                Path source = resolveFile(from, anonymise ? rename.original() : rename.anonymised());
                Path target = resolveFile(from, anonymise ? rename.anonymised() : rename.original());
                Files.move(source, target);
                renamedFiles.add(rename);
            }
            Files.move(from, to);
            moved = true;
            if (!anonymise) db.execute("DELETE FROM copie_fichier_anonyme WHERE copie_id=?", id);
            db.commit();
        } catch (Exception e) {
            try { db.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
            boolean restoredFolder = !moved;
            if (moved) {
                try {
                    Files.move(to, from);
                    restoredFolder = true;
                } catch (IOException rollback) {
                    e.addSuppressed(rollback);
                }
            }
            Path fileRoot = restoredFolder ? from : to;
            for (int index = renamedFiles.size() - 1; index >= 0; index--) {
                FileRename rename = renamedFiles.get(index);
                try {
                    Path changed = resolveFile(fileRoot, anonymise ? rename.anonymised() : rename.original());
                    Path previous = resolveFile(fileRoot, anonymise ? rename.original() : rename.anonymised());
                    Files.move(changed, previous);
                } catch (IOException rollback) {
                    e.addSuppressed(rollback);
                }
            }
            if (e.getSuppressed().length != 0) {
                throw new IOException("Échec du renommage ou de sa restauration. Vérifiez manuellement : "
                        + from + " et " + to, e);
            }
            throw e;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Génère un alias court, libre en base et sur le système de fichiers.
     * @param root dossier contenant les copies
     * @return nom anonymisé disponible
     * @throws Exception si la vérification échoue ou si aucun alias n'est trouvé
     */
    private String uniqueAnonymousName(Path root) throws Exception {
        for (int attempt = 0; attempt < 256; attempt++) {
            StringBuilder alias = new StringBuilder(4);
            for (int index = 0; index < 4; index++) {
                alias.append(ALIAS_CHARACTERS[ALIAS_RANDOM.nextInt(ALIAS_CHARACTERS.length)]);
            }
            String name = ANONYMOUS_PREFIX + alias;
            if (db.query("SELECT id FROM copie WHERE dossier=? OR original=?", name, name).isEmpty()
                    && !Files.exists(child(root, name), LinkOption.NOFOLLOW_LINKS)) {
                return name;
            }
        }
        throw new IOException("Impossible de générer un alias anonyme unique après plusieurs tentatives.");
    }

    /**
     * Prépare les changements de nom de fichiers sans toucher au disque.
     * @param copy dossier racine de la copie
     * @param nom nom de famille de l'élève
     * @param prenom prénom de l'élève
     * @param anonymousName nom anonymisé attribué à la copie
     * @return renommages prévus, exprimés relativement à la copie
     * @throws IOException si le parcours échoue ou si une destination est en conflit
     */
    private static List<FileRename> planFileRenames(Path copy, String nom, String prenom, String anonymousName)
            throws IOException {
        Pattern namePattern = studentNamePattern(nom, prenom);
        if (namePattern == null) return List.of();
        List<FileRename> renames = new ArrayList<>();
        Set<Path> destinations = new HashSet<>();
        try (Stream<Path> entries = Files.walk(copy)) {
            for (Path file : entries.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted().toList()) {
                String originalName = file.getFileName().toString();
                String anonymousFileName = namePattern.matcher(originalName)
                        .replaceAll(Matcher.quoteReplacement(anonymousName));
                if (originalName.equals(anonymousFileName)) continue;
                Path destination = file.resolveSibling(anonymousFileName);
                if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS) || !destinations.add(destination)) {
                    throw new IOException("Conflit de nom de document : " + destination);
                }
                renames.add(new FileRename(copy.relativize(file), copy.relativize(destination)));
            }
        }
        return List.copyOf(renames);
    }

    /**
     * Reconnaît le nom complet ou chaque nom/prénom isolé, sans remplacer des sous-chaînes.
     * @param nom nom de famille de l'élève
     * @param prenom prénom de l'élève
     * @return motif de recherche, ou {@code null} si les deux noms sont vides
     */
    private static Pattern studentNamePattern(String nom, String prenom) {
        List<String> alternatives = new ArrayList<>();
        if (!nom.isBlank() && !prenom.isBlank()) {
            String separator = "[\\s,._-]*";
            alternatives.add(Pattern.quote(nom) + separator + Pattern.quote(prenom));
            alternatives.add(Pattern.quote(prenom) + separator + Pattern.quote(nom));
        }
        if (!nom.isBlank()) alternatives.add(Pattern.quote(nom));
        if (!prenom.isBlank()) alternatives.add(Pattern.quote(prenom));
        if (alternatives.isEmpty()) return null;
        return Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])(?:" + String.join("|", alternatives)
                + ")(?![\\p{L}\\p{N}])");
    }

    /**
     * Refuse les sources absentes, les liens symboliques et les destinations déjà occupées.
     * @param copy dossier racine de la copie
     * @param renames changements de noms de fichiers prévus
     * @param anonymise indique s'il s'agit d'une anonymisation plutôt que d'une restauration
     * @throws IOException si un chemin est invalide ou si un renommage est impossible
     */
    private static void validateFileRenames(Path copy, List<FileRename> renames, boolean anonymise)
            throws IOException {
        Set<Path> destinations = new HashSet<>();
        for (FileRename rename : renames) {
            Path source = resolveFile(copy, anonymise ? rename.original() : rename.anonymised());
            Path target = resolveFile(copy, anonymise ? rename.anonymised() : rename.original());
            if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Document à renommer introuvable ou lien symbolique : " + source);
            }
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) || !destinations.add(target)) {
                throw new IOException("Conflit de nom de document : " + target);
            }
        }
    }

    /**
     * Résout un chemin de fichier enregistré en base sans autoriser de traversée ni de lien symbolique.
     * @param root dossier racine de la copie
     * @param relative chemin relatif du fichier enregistré
     * @return chemin absolu normalisé dans la copie
     * @throws IOException si le chemin est invalide, inaccessible ou traverse un lien symbolique
     */
    private static Path resolveFile(Path root, Path relative) throws IOException {
        Path copy = root.toAbsolutePath().normalize();
        if (relative.isAbsolute() || !relative.equals(relative.normalize())) {
            throw new IOException("Chemin de document invalide : " + relative);
        }
        Path file = copy.resolve(relative).normalize();
        if (!file.startsWith(copy) || file.equals(copy)) throw new IOException("Chemin de document hors de la copie.");
        Path parent = file.getParent();
        Path current = copy;
        for (Path part : copy.relativize(parent)) {
            current = current.resolve(part);
            if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Dossier de document inaccessible ou lien symbolique : " + current);
            }
        }
        if (Files.isSymbolicLink(file)) throw new IOException("Document symbolique refusé : " + file);
        return file;
    }

    /**
     * Liste tous les sous-dossiers disponibles sans suivre les liens symboliques.
     * @param copy dossier racine de la copie
     * @return sous-dossiers accessibles à sélectionner
     * @throws IOException si un dossier ne peut pas être lu
     */
    public static List<Path> flattenOptions(Path copy) throws IOException {
        if (!Files.isDirectory(copy, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Dossier de copie inaccessible : " + copy);
        try (Stream<Path> entries = Files.walk(copy)) {
            return entries.filter(path -> !path.equals(copy))
                    .filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted().toList();
        }
    }

    /**
     * Retourne les sous-chemins disponibles en ignorant le nom du premier sous-dossier.
     * @param copies racines des copies à aplatir ensemble
     * @return sous-chemins triés par ordre lexicographique
     * @throws IOException si une racine de copie ne peut pas être lue
     */
    public static List<Path> flattenOptionsIgnoringFirstLevel(List<Path> copies) throws IOException {
        Set<Path> options = new HashSet<>();
        for (Path copy : copies) {
            Path root = copy.toAbsolutePath().normalize();
            for (Path option : flattenOptions(root)) {
                Path relative = root.relativize(option);
                if (relative.getNameCount() > 1) {
                    options.add(relative.subpath(1, relative.getNameCount()));
                }
            }
        }
        return options.stream()
                .sorted(Comparator.comparing(Path::toString)).toList();
    }

    /**
     * Trouve les sous-dossiers correspondant au chemin après le premier niveau.
     * @param copy racine d'une copie
     * @param relative sous-chemin choisi après le premier niveau
     * @return dossiers correspondants, triés par chemin
     * @throws IOException si la racine est inaccessible ou le sous-chemin invalide
     */
    public static List<Path> matchingFlattenOptions(Path copy, Path relative) throws IOException {
        Path suffix = relative.normalize();
        if (relative.isAbsolute() || !relative.equals(suffix) || suffix.getNameCount() == 0
                || suffix.getName(0).toString().equals("..")) {
            throw new IOException("Sélectionnez un sous-dossier relatif valide.");
        }
        Path root = copy.toAbsolutePath().normalize();
        return flattenOptions(root).stream()
                .filter(option -> {
                    Path path = root.relativize(option);
                    return path.getNameCount() > 1
                            && path.subpath(1, path.getNameCount()).equals(suffix);
                })
                .sorted().toList();
    }

    /**
     * Prépare un aperçu du contenu à conserver et de l'ensemble du dossier à supprimer.
     * @param copy dossier racine de la copie
     * @param selected sous-dossier dont le contenu sera conservé
     * @return instantané à vérifier au moment de l'aplatissement
     * @throws IOException si le sous-dossier n'appartient pas à la copie ou est inaccessible
     */
    public static FlattenPlan flattenPlan(Path copy, Path selected) throws IOException {
        Path root = copy.toAbsolutePath().normalize();
        Path folder = selected.toAbsolutePath().normalize();
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Dossier de copie inaccessible : " + root);
        if (folder.equals(root) || !folder.startsWith(root) || !flattenOptions(root).contains(folder)) {
            throw new IOException("Sélectionnez un sous-dossier de la copie.");
        }
        List<Path> snapshot;
        try (Stream<Path> entries = Files.walk(root)) {
            snapshot = entries.sorted().toList();
        }
        return new FlattenPlan(root, folder, snapshot);
    }

    /**
     * Remonte le contenu sélectionné à la racine et supprime tous les autres éléments.
     * @param plan aperçu confirmé par l'utilisateur
     * @throws IOException si le contenu a changé ou si un déplacement ou une restauration échoue
     */
    public static void flatten(FlattenPlan plan) throws IOException {
        Path copy = plan.copy();
        validateFlattenPlan(plan);
        Path selected = plan.selected();
        Path staging = Files.createTempDirectory(copy.getParent(), ".flatten-");
        Path stagedSelected = staging.resolve(copy.relativize(selected));
        List<Path> staged = new ArrayList<>();
        List<Path> promoted = new ArrayList<>();
        try {
            for (Path entry : list(copy)) {
                Files.move(entry, staging.resolve(entry.getFileName()));
                staged.add(entry);
            }
            for (Path entry : list(stagedSelected)) {
                Files.move(entry, copy.resolve(entry.getFileName()));
                promoted.add(entry.getFileName());
            }
        } catch (IOException failure) {
            boolean restored = true;
            for (Path name : promoted) {
                try {
                    Files.move(copy.resolve(name), stagedSelected.resolve(name));
                } catch (IOException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                    restored = false;
                }
            }
            for (Path entry : staged) {
                try {
                    Files.move(staging.resolve(entry.getFileName()), entry);
                } catch (IOException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                    restored = false;
                }
            }
            if (restored) {
                try {
                    deleteTree(staging);
                } catch (IOException cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw new IOException("Aplatissement interrompu ; vérifiez la copie et les erreurs de restauration.", failure);
        }
        deleteTree(staging);
    }

    /**
     * Vérifie toutes les copies avant d'en aplatir une seule.
     * @param plans aperçus confirmés pour les copies
     * @throws IOException si un aperçu est périmé ou si une racine est répétée
     */
    public static void flattenAll(List<FlattenPlan> plans) throws IOException {
        if (plans.isEmpty()) throw new IOException("Aucune copie à aplatir.");
        Set<Path> roots = new HashSet<>();
        for (FlattenPlan plan : plans) {
            Path root = plan.copy().toAbsolutePath().normalize();
            if (!roots.add(root)) throw new IOException("Une copie apparaît plusieurs fois dans l'aplatissement.");
            validateFlattenPlan(plan);
        }
        for (FlattenPlan plan : plans) flatten(plan);
    }

    /**
     * Vérifie que le contenu de la copie correspond toujours à l'aperçu.
     * @param plan aperçu à vérifier
     * @throws IOException si la copie est inaccessible ou a changé depuis l'aperçu
     */
    private static void validateFlattenPlan(FlattenPlan plan) throws IOException {
        Path copy = plan.copy();
        if (!Files.isDirectory(copy, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Dossier de copie inaccessible : " + copy);
        List<Path> currentSnapshot;
        try (Stream<Path> entries = Files.walk(copy)) {
            currentSnapshot = entries.sorted().toList();
        }
        if (!currentSnapshot.equals(plan.snapshot())
                || !flattenOptions(copy).contains(plan.selected())) {
            throw new IOException("Le contenu a changé depuis l'aperçu ; recommencez.");
        }
    }

    /**
     * Énumère les entrées immédiates d'un dossier.
     * @param directory dossier à parcourir
     * @return chemins des entrées
     * @throws IOException si le dossier ne peut pas être lu
     */
    private static List<Path> list(Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.toList();
        }
    }

    /**
     * Supprime un arbre temporaire sans suivre les liens symboliques qu'il pourrait contenir.
     * @param directory dossier racine de l'arbre à supprimer
     * @throws IOException si le parcours ou la suppression échoue
     */
    private static void deleteTree(Path directory) throws IOException {
        try (Stream<Path> entries = Files.walk(directory)) {
            for (Path entry : entries.sorted(Comparator.reverseOrder()).toList()) Files.delete(entry);
        }
    }
}
