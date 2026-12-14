package ca.gestioncorrection;

import ca.gestioncorrection.persistence.Database;
import ca.gestioncorrection.persistence.EncryptedDatabase;
import ca.gestioncorrection.service.DocxExporter;
import ca.gestioncorrection.service.CopyFileService;
import ca.gestioncorrection.service.GridDocxImporter;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Vérifie les opérations de persistance, de fichiers et d'export sur des données temporaires.
 *
 * @author AI
 */
class WorkflowTest {
    @TempDir Path temp;
    /** Clé fictive utilisée uniquement pour les bases temporaires des tests. */
    private static final String TEST_KEY = "0123456789abcdef".repeat(4);

    /** Crée et rouvre une nouvelle base chiffrée avec une configuration UTF-8 Windows. */
    @Test void createsEncryptedDatabaseWithUtf8Bom() throws Exception {
        Path env = temp.resolve(".env");
        Files.writeString(env, "\uFEFFDB_KEY=" + TEST_KEY + "\n");
        try (Database database = EncryptedDatabase.open(temp, env)) {
            database.insert("INSERT INTO session(nom) VALUES(?)", "Nouvelle session");
        }
        try (Database database = EncryptedDatabase.open(temp, env)) {
            assertEquals("Nouvelle session", database.query("SELECT nom FROM session").get(0).get("nom"));
        }
        assertThrows(SQLException.class, () -> new Database(temp.resolve("correction-encrypted.db"), "f".repeat(64)));
        Files.delete(temp.resolve("correction-encrypted.db"));
        assertThrows(java.io.IOException.class, () -> EncryptedDatabase.open(temp, env));
    }

    /** Vérifie la migration d'un instantané, le chiffrement et la conservation de l'original. */
    @Test void migratesPlainDatabaseAndRequiresTheCorrectKey() throws Exception {
        Path original = temp.resolve("correction.db");
        Path env = temp.resolve(".env");
        Files.writeString(env, "DB_KEY=" + TEST_KEY + "\n");
        try (Connection source = DriverManager.getConnection("jdbc:sqlite:" + original);
             Statement statement = source.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("CREATE TABLE session (id INTEGER PRIMARY KEY, nom TEXT NOT NULL)");
            statement.execute("INSERT INTO session(nom) VALUES ('Données originales')");
            try (Database migrated = EncryptedDatabase.open(temp, env)) {
                assertEquals("Données originales", migrated.query("SELECT nom FROM session").get(0).get("nom"));
                migrated.execute("UPDATE session SET nom='Données modifiées'");
            }
            try (var rows = statement.executeQuery("SELECT nom FROM session")) {
                assertTrue(rows.next());
                assertEquals("Données originales", rows.getString(1));
            }
        }
        Path encrypted = temp.resolve("correction-encrypted.db");
        try (Database reopened = EncryptedDatabase.open(temp, env)) {
            assertEquals("Données modifiées", reopened.query("SELECT nom FROM session").get(0).get("nom"));
        }
        assertThrows(SQLException.class, () -> new Database(encrypted, "f".repeat(64)));
        assertThrows(SQLException.class, () -> {
            try (Connection plain = DriverManager.getConnection("jdbc:sqlite:" + encrypted);
                 Statement statement = plain.createStatement()) {
                statement.executeQuery("SELECT * FROM session").close();
            }
        });
    }

    /** Vérifie que les bases existantes reçoivent la colonne facultative du numéro de DA. */
    @Test void migratesMissingStudentNumberColumn() throws Exception {
        Path databaseFile = temp.resolve("legacy.db");
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            database.execute("ALTER TABLE copie DROP COLUMN da");
        }
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            assertTrue(database.query("PRAGMA table_info(copie)").stream()
                    .anyMatch(column -> "da".equals(column.get("name"))));
        }
    }

    /** Migre les anciennes copies sans les signaler ni perdre leurs notes. */
    @Test void migratesMissingPlagiarismFlag() throws Exception {
        Path databaseFile = temp.resolve("legacy-plagiarism.db");
        long copy;
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            long evaluation = evaluation(database, temp, temp);
            copy = database.insert("INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    evaluation, "copie", "copie");
            database.insert("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)", copy, "C:1", 7);
            database.execute("ALTER TABLE copie DROP COLUMN plagiat");
        }
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            assertEquals(0, ((Number) database.query("SELECT plagiat FROM copie WHERE id=?", copy)
                    .get(0).get("plagiat")).intValue());
            assertEquals(7, ((Number) database.query("SELECT points FROM note WHERE copie_id=?", copy)
                    .get(0).get("points")).intValue());
            database.execute("UPDATE copie SET plagiat=1 WHERE id=?", copy);
            assertThrows(SQLException.class, () -> database.execute("UPDATE copie SET plagiat=2 WHERE id=?", copy));
        }
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            assertEquals(1, ((Number) database.query("SELECT plagiat FROM copie WHERE id=?", copy)
                    .get(0).get("plagiat")).intValue());
        }
    }

    /** Migre les anciennes déductions numériques vers des commentaires sélectionnés par copie. */
    @Test void migratesLegacyDeductionsToReusableComments() throws Exception {
        Path databaseFile = temp.resolve("legacy-deduction.db");
        long copy;
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            long evaluation = evaluation(database, temp, temp);
            copy = database.insert(
                    "INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    evaluation, "copie", "copie");
            database.insert("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)", copy, "D:", -2);
        }
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            assertTrue(database.query("SELECT points FROM note WHERE copie_id=? AND cible='D:'", copy).isEmpty());
            Map<String, Object> migrated = database.query(
                    "SELECT d.texte,dc.perte_override FROM deduction_choisie dc "
                            + "JOIN deduction d ON d.id=dc.deduction_id WHERE dc.copie_id=?", copy).get(0);
            assertEquals("Déduction antérieure", migrated.get("texte"));
            assertEquals(2.0, ((Number) migrated.get("perte_override")).doubleValue());
        }
    }

    /** Refuse les clés invalides et ne restaure pas silencieusement une ancienne sauvegarde. */
    @Test void rejectsMissingKeyAndInterruptedMigration() throws Exception {
        Path env = temp.resolve(".env");
        Files.writeString(env, "DB_KEY=\n");
        assertThrows(IllegalArgumentException.class, () -> EncryptedDatabase.open(temp, env));
        assertFalse(Files.exists(temp.resolve("correction-encrypted.db")));
        Files.writeString(env, "DB_KEY=" + TEST_KEY + "\n");
        Files.createFile(temp.resolve("correction-encrypted.migration"));
        assertThrows(java.io.IOException.class, () -> EncryptedDatabase.open(temp, env));
        assertFalse(Files.exists(temp.resolve("correction-encrypted.db")));
    }

    /** Crée la hiérarchie minimale nécessaire aux tests de correction. */
    private long evaluation(Database db, Path copies, Path exports) throws Exception {
        long session = db.insert("INSERT INTO session(nom) VALUES(?)", "Automne");
        long course = db.insert("INSERT INTO cours(session_id,nom) VALUES(?,?)", session, "Java");
        return db.insert("INSERT INTO evaluation(cours_id,nom,copies,exports) VALUES(?,?,?,?)", course, "Examen", copies.toString(), exports.toString());
    }

    /** Vérifie les bornes inclusives et le refus des plages qui se chevauchent. */
    @Test void levelsCannotOverlapEvenAtBoundaries() throws Exception {
        try (Database db = new Database(temp.resolve("test.db"), TEST_KEY)) {
            long e = evaluation(db, temp, temp);
            db.saveLevel(e, null, "A", 0, 10);
            assertThrows(IllegalArgumentException.class, () -> db.saveLevel(e, null, "B", 10, 20));
            assertThrows(IllegalArgumentException.class, () -> db.saveLevel(e, null, "B", 5, 6));
            assertThrows(IllegalArgumentException.class, () -> db.saveLevel(e, null, "B", 20, 10));
            db.saveLevel(e, null, "B", 10.1, 20);
            long a = ((Number) db.query("SELECT id FROM niveau WHERE nom='A'").get(0).get("id")).longValue();
            db.saveLevel(e, a, "A", 0, 9);
            assertThrows(IllegalArgumentException.class, () -> db.saveLevel(e, a, "A", 0, 11));
        }
    }

    /** Vérifie la migration de l'ancienne clé unique et la prise en charge de choix multiples. */
    @Test void migratesLegacyChoiceKeyToMultipleSelections() throws Exception {
        Path databaseFile = temp.resolve("choices.db");
        long copy;
        long criterion;
        long secondBlock;
        try (Database db = new Database(databaseFile, TEST_KEY)) {
            long evaluation = evaluation(db, temp, temp);
            copy = db.insert("INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    evaluation, "copy", "copy");
            long level = db.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    evaluation, "Niveau", 0, 100);
            criterion = db.insert("INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                    evaluation, "", "Critère", "Indicateur", 10);
            long firstBlock = db.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                    criterion, level, "Premier");
            secondBlock = db.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                    criterion, level, "Deuxième");
            db.execute("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)", copy, criterion, firstBlock);
            db.execute("ALTER TABLE choix RENAME TO choix_legacy");
            db.execute("CREATE TABLE choix (copie_id INTEGER NOT NULL REFERENCES copie(id), "
                    + "critere_id INTEGER NOT NULL REFERENCES critere(id), bloc_id INTEGER NOT NULL REFERENCES bloc(id), "
                    + "PRIMARY KEY(copie_id,critere_id))");
            db.execute("INSERT INTO choix SELECT copie_id,critere_id,bloc_id FROM choix_legacy");
            db.execute("DROP TABLE choix_legacy");
        }

        try (Database db = new Database(databaseFile, TEST_KEY)) {
            assertEquals(1, db.query("SELECT bloc_id FROM choix WHERE copie_id=? AND critere_id=?",
                    copy, criterion).size());
            db.execute("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                    copy, criterion, secondBlock);
            assertEquals(2, db.query("SELECT bloc_id FROM choix WHERE copie_id=? AND critere_id=?",
                    copy, criterion).size());
        }
    }

    /** Vérifie que les commentaires d'anciens blocs sont conservés au niveau du critère. */
    @Test void migratesLegacyBlockCommentsToCriteria() throws Exception {
        Path databaseFile = temp.resolve("comments.db");
        long copy;
        long criterion;
        long comment;
        try (Database db = new Database(databaseFile, TEST_KEY)) {
            long evaluation = evaluation(db, temp, temp);
            copy = db.insert("INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    evaluation, "copy", "copy");
            long level = db.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    evaluation, "Niveau", 0, 100);
            criterion = db.insert("INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                    evaluation, "", "Critère", "Indicateur", 10);
            long block = db.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                    criterion, level, "Bloc");
            comment = 41;
            db.execute("DROP TABLE commentaire_choisi");
            db.execute("DROP TABLE commentaire");
            db.execute("CREATE TABLE commentaire (id INTEGER PRIMARY KEY, bloc_id INTEGER NOT NULL "
                    + "REFERENCES bloc(id), texte TEXT NOT NULL, perte REAL NOT NULL)");
            db.execute("CREATE TABLE commentaire_choisi (copie_id INTEGER NOT NULL REFERENCES copie(id), "
                    + "commentaire_id INTEGER NOT NULL REFERENCES commentaire(id), perte_override REAL, "
                    + "PRIMARY KEY(copie_id,commentaire_id))");
            db.execute("INSERT INTO commentaire(id,bloc_id,texte,perte) VALUES(?,?,?,?)",
                    comment, block, "Commentaire hérité", 2);
            db.execute("INSERT INTO commentaire_choisi(copie_id,commentaire_id,perte_override) VALUES(?,?,?)",
                    copy, comment, 3);
        }

        try (Database db = new Database(databaseFile, TEST_KEY)) {
            Map<String, Object> migrated = db.query("SELECT critere_id,texte,perte FROM commentaire WHERE id=?",
                    comment).get(0);
            assertEquals(criterion, ((Number) migrated.get("critere_id")).longValue());
            assertEquals("Commentaire hérité", migrated.get("texte"));
            assertEquals(2.0, ((Number) migrated.get("perte")).doubleValue());
            assertEquals(3.0, ((Number) db.query(
                    "SELECT perte_override FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?",
                    copy, comment).get(0).get("perte_override")).doubleValue());
            assertTrue(db.query("PRAGMA foreign_key_check").isEmpty());
        }
    }

    /** Vérifie l'import de 36 copies et la réversibilité sans écrasement des dossiers. */
    @Test void scans36CopiesAndReversesAnonymisationWithoutOverwrite() throws Exception {
        Path copies = Files.createDirectory(temp.resolve("copies"));
        for (int i = 0; i < 35; i++) Files.createDirectory(copies.resolve("Nom" + i + ", Prénom"));
        Files.createDirectory(copies.resolve("inconnu"));
        Files.createDirectory(copies.resolve("Jean Tremblay (1234567)"));
        Files.createDirectory(copies.resolve("Marie Curie"));
        Path namedCopy = copies.resolve("Nom0, Prénom");
        Files.writeString(namedCopy.resolve("Nom0, Prénom - travail.docx"), "document");
        Files.writeString(namedCopy.resolve("travail final.pdf"), "autre document");
        try (Database db = new Database(temp.resolve("test.db"), TEST_KEY)) {
            long e = evaluation(db, copies, temp);
            CopyFileService service = new CopyFileService(db);
            service.scan(e, copies); service.scan(e, copies);
            assertEquals(38, db.query("SELECT * FROM copie WHERE evaluation_id=?", e).size());
            Map<String,Object> copy = db.query("SELECT * FROM copie WHERE original=?", "Nom0, Prénom").get(0);
            assertEquals("Nom0", copy.get("nom")); assertEquals("Prénom", copy.get("prenom"));
            Map<String,Object> studentWithDa = db.query("SELECT * FROM copie WHERE original=?",
                    "Jean Tremblay (1234567)").get(0);
            assertEquals("Tremblay", studentWithDa.get("nom"));
            assertEquals("Jean", studentWithDa.get("prenom"));
            assertEquals("1234567", studentWithDa.get("da"));
            Map<String,Object> studentWithoutDa = db.query("SELECT * FROM copie WHERE original=?", "Marie Curie").get(0);
            assertEquals("Curie", studentWithoutDa.get("nom"));
            assertEquals("Marie", studentWithoutDa.get("prenom"));
            assertEquals("", studentWithoutDa.get("da"));
            assertEquals("", db.query("SELECT nom FROM copie WHERE original='inconnu'").get(0).get("nom"));
            service.rename(copies, copy, true);
            Map<String,Object> anonymous = db.query("SELECT * FROM copie WHERE id=?", copy.get("id")).get(0);
            String anonymousName = anonymous.get("dossier").toString();
            assertTrue(anonymousName.matches("Copie-[A-Z0-9]{4}"));
            assertTrue(Files.isDirectory(copies.resolve(anonymousName)));
            assertTrue(Files.exists(copies.resolve(anonymousName).resolve(anonymousName + " - travail.docx")));
            assertTrue(Files.exists(copies.resolve(anonymousName).resolve("travail final.pdf")));
            Files.createDirectory(copies.resolve("Nom0, Prénom"));
            assertThrows(Exception.class, () -> service.scan(e, copies));
            assertThrows(Exception.class, () -> service.rename(copies, anonymous, false));
            assertEquals(1, ((Number) db.query("SELECT anonyme FROM copie WHERE id=?", copy.get("id")).get(0).get("anonyme")).intValue());
            Files.delete(copies.resolve("Nom0, Prénom"));
            service.rename(copies, anonymous, false);
            assertTrue(Files.isDirectory(copies.resolve("Nom0, Prénom")));
            assertTrue(Files.exists(copies.resolve("Nom0, Prénom").resolve("Nom0, Prénom - travail.docx")));
            assertEquals(0, ((Number) db.query("SELECT anonyme FROM copie WHERE id=?", copy.get("id")).get(0).get("anonyme")).intValue());
        }
    }

    /** Vérifie que chaque anonymisation produit un alias unique de quatre caractères autorisés. */
    @Test void anonymizedAliasesAreUniqueFourCharacterCodes() throws Exception {
        Path copies = Files.createDirectory(temp.resolve("copies"));
        for (int index = 0; index < 12; index++) {
            Files.createDirectory(copies.resolve("Nom" + index + ", Prénom"));
        }
        try (Database db = new Database(temp.resolve("test.db"), TEST_KEY)) {
            long evaluation = evaluation(db, copies, temp);
            CopyFileService service = new CopyFileService(db);
            service.scan(evaluation, copies);
            for (Map<String, Object> copy : db.query("SELECT * FROM copie WHERE evaluation_id=?", evaluation)) {
                service.rename(copies, copy, true);
            }
            List<String> aliases = db.query("SELECT dossier FROM copie WHERE evaluation_id=? ORDER BY dossier",
                            evaluation).stream()
                    .map(row -> row.get("dossier").toString()).toList();
            assertEquals(12, aliases.stream().distinct().count());
            assertTrue(aliases.stream().allMatch(alias -> alias.matches("Copie-[A-Z0-9]{4}")));
        }
    }

    /** Vérifie que l'aplatissement respecte l'aperçu et conserve le contenu des fichiers. */
    @Test void flattenRequiresUnchangedPreviewAndPreservesContents() throws Exception {
        Path copy = Files.createDirectory(temp.resolve("copy"));
        Path deep = Files.createDirectories(copy.resolve("one").resolve("two").resolve("three"));
        Files.writeString(deep.resolve("a.txt"), "a");
        Files.writeString(deep.resolve("b.txt"), "b");
        CopyFileService.FlattenPlan plan = CopyFileService.flattenPlan(copy, deep);
        Files.writeString(copy.resolve("extra.txt"), "extra");
        assertThrows(Exception.class, () -> CopyFileService.flatten(plan));
        Files.delete(copy.resolve("extra.txt"));
        CopyFileService.flatten(plan);
        assertEquals("a", Files.readString(copy.resolve("a.txt")));
        assertEquals("b", Files.readString(copy.resolve("b.txt")));
        assertFalse(Files.exists(copy.resolve("one")));
    }

    /** Vérifie que le contenu du sous-dossier choisi remplace tout le reste à la racine. */
    @Test void flattenKeepsSelectedSubfolderAndDeletesOtherContents() throws Exception {
        Path copy = Files.createDirectory(temp.resolve("copy"));
        Files.writeString(copy.resolve("old-root.txt"), "remove");
        Files.writeString(Files.createDirectories(copy.resolve("other")).resolve("unselected.txt"), "remove");
        Path selected = Files.createDirectories(copy.resolve("upload").resolve("answers"));
        Files.writeString(selected.resolve("answer.docx"), "keep");
        Files.writeString(Files.createDirectories(selected.resolve("attachments")).resolve("diagram.pdf"), "keep");

        assertTrue(CopyFileService.flattenOptions(copy).contains(selected));
        CopyFileService.flatten(CopyFileService.flattenPlan(copy, selected));

        assertEquals("keep", Files.readString(copy.resolve("answer.docx")));
        assertEquals("keep", Files.readString(copy.resolve("attachments").resolve("diagram.pdf")));
        assertFalse(Files.exists(copy.resolve("old-root.txt")));
        assertFalse(Files.exists(copy.resolve("other")));
        assertFalse(Files.exists(copy.resolve("upload")));
    }

    /** Vérifie l'ignorance des noms de premier niveau et le traitement partiel des copies. */
    @Test void flattenAllIgnoresFirstLevelNamesAndSkipsMissingSubfolders() throws Exception {
        Path copies = Files.createDirectory(temp.resolve("copies"));
        Path first = Files.createDirectory(copies.resolve("first"));
        Path second = Files.createDirectory(copies.resolve("second"));
        Path missing = Files.createDirectory(copies.resolve("missing"));
        Path relative = Path.of("upload", "answers");
        Files.writeString(first.resolve("old-root.txt"), "remove");
        Files.writeString(Files.createDirectories(first.resolve("Student One").resolve(relative))
                .resolve("answer.txt"), "first");
        Files.writeString(Files.createDirectories(second.resolve("Student Two").resolve(relative))
                .resolve("answer.txt"), "second");
        Files.writeString(Files.createDirectories(missing.resolve("Student Three").resolve("other"))
                .resolve("unselected.txt"), "leave");

        assertTrue(CopyFileService.flattenOptionsIgnoringFirstLevel(List.of(first, second, missing))
                .contains(relative));
        List<Path> firstMatches = CopyFileService.matchingFlattenOptions(first, relative);
        List<Path> secondMatches = CopyFileService.matchingFlattenOptions(second, relative);
        assertEquals(1, firstMatches.size());
        assertEquals(1, secondMatches.size());
        assertTrue(CopyFileService.matchingFlattenOptions(missing, relative).isEmpty());
        List<CopyFileService.FlattenPlan> plans = List.of(
                CopyFileService.flattenPlan(first, firstMatches.get(0)),
                CopyFileService.flattenPlan(second, secondMatches.get(0)));
        CopyFileService.flattenAll(plans);

        assertEquals("first", Files.readString(first.resolve("answer.txt")));
        assertEquals("second", Files.readString(second.resolve("answer.txt")));
        assertFalse(Files.exists(first.resolve("Student One")));
        assertFalse(Files.exists(first.resolve("old-root.txt")));
        assertFalse(Files.exists(second.resolve("Student Two")));
        assertEquals("leave", Files.readString(missing.resolve("Student Three")
                .resolve("other").resolve("unselected.txt")));
    }

    /** Vérifie qu'un aperçu périmé empêche toute modification du lot. */
    @Test void flattenAllValidatesEveryPreviewBeforeChangingAnyCopy() throws Exception {
        Path copies = Files.createDirectory(temp.resolve("copies"));
        Path first = Files.createDirectory(copies.resolve("first"));
        Path second = Files.createDirectory(copies.resolve("second"));
        Path relative = Path.of("upload");
        Files.writeString(Files.createDirectories(first.resolve(relative)).resolve("answer.txt"), "first");
        Files.writeString(Files.createDirectories(second.resolve(relative)).resolve("answer.txt"), "second");
        List<CopyFileService.FlattenPlan> plans = List.of(
                CopyFileService.flattenPlan(first, first.resolve(relative)),
                CopyFileService.flattenPlan(second, second.resolve(relative)));
        Files.writeString(second.resolve("changed.txt"), "changed");

        assertThrows(IOException.class, () -> CopyFileService.flattenAll(plans));
        assertTrue(Files.exists(first.resolve(relative).resolve("answer.txt")));
        assertTrue(Files.exists(second.resolve(relative).resolve("answer.txt")));
    }

    /** Vérifie le contenu DOCX, les points manuels et une perte de commentaire personnalisée. */
    @Test void docxContainsGridSelectionManualPointsAndCommentOverride() throws Exception {
        Path copies = Files.createDirectory(temp.resolve("copies"));
        Path exports = Files.createDirectory(temp.resolve("exports"));
        try (Database db = new Database(temp.resolve("test.db"), TEST_KEY)) {
            long e = evaluation(db, copies, exports);
            long copy = db.insert("INSERT INTO copie(evaluation_id,dossier,original,nom,prenom) VALUES(?,?,?,?,?)", e, "one", "one", "Nom", "Prénom");
            long level = db.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)", e, "Bien", 5, 10);
            long lowerLevel = db.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    e, "À améliorer", 0, 4);
            long c = db.insert("INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                    e, "Analyse", "Qualité", "Exactitude\nClarté", 25);
            long b = db.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)", c, level, "Travail satisfaisant");
            long secondBlock = db.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)", c, level, "Autre travail satisfaisant");
            db.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                    c, lowerLevel, "Travail à améliorer");
            long comment = db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    c, "Justification absente\nà préciser", 2);
            db.insert("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)", copy, c, b);
            db.insert("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)", copy, c, secondBlock);
            db.insert("INSERT INTO commentaire_choisi(copie_id,commentaire_id,perte_override) VALUES(?,?,?)", copy, comment, 3);
            db.insert("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)", copy, "R:Analyse", 18);
            db.insert("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)", copy, "C:" + c, 7);
            long deduction = db.insert("INSERT INTO deduction(evaluation_id,texte,perte) VALUES(?,?,?)",
                    e, "Retard", 2);
            db.insert("INSERT INTO deduction_choisie(copie_id,deduction_id,perte_override) VALUES(?,?,?)",
                    copy, deduction, 3);
            long secondDeduction = db.insert(
                    "INSERT INTO deduction(evaluation_id,texte,perte) VALUES(?,?,?)", e, "Orthographe", 1);
            db.insert("INSERT INTO deduction_choisie(copie_id,deduction_id) VALUES(?,?)",
                    copy, secondDeduction);
            Map<String,Object> evaluation = db.query("SELECT * FROM evaluation WHERE id=?", e).get(0);
            Map<String,Object> student = db.query("SELECT * FROM copie WHERE id=?", copy).get(0);
            Path file = new DocxExporter(db).export(evaluation, student);
            GridDocxImporter.Criterion imported = new GridDocxImporter().read(file).criteria().get(0);
            assertEquals("Analyse", imported.region());
            assertEquals("Qualité", imported.name());
            assertEquals(List.of(List.of("Travail à améliorer"),
                    List.of("Travail satisfaisant", "Autre travail satisfaisant")),
                    imported.blocksByLevel());
            assertEquals(List.of(new GridDocxImporter.Comment("Justification absente\nà préciser", 3)),
                    imported.comments());
            assertEquals("Nom, Prénom.docx", file.getFileName().toString());
            try (XWPFDocument document = new XWPFDocument(Files.newInputStream(file))) {
                assertEquals("landscape", document.getDocument().getBody().getSectPr()
                        .getPgSz().getOrient().toString());
                assertEquals("15840", document.getDocument().getBody().getSectPr().getPgSz().getW().toString());
                assertEquals("12240", document.getDocument().getBody().getSectPr().getPgSz().getH().toString());
                assertEquals(1, document.getTables().size());
                var table = document.getTables().get(0);
                assertEquals(6, table.getRow(0).getTableCells().size());
                assertEquals(10, document.getParagraphs().get(0).getRuns().get(0).getFontSize());
                assertEquals(10, table.getRow(0).getCell(0).getParagraphs().get(0).getRuns().get(0).getFontSize());
                assertEquals("Critère", table.getRow(0).getCell(0).getText());
                assertTrue(table.getRow(0).getCell(3).getText().contains("À améliorer"));
                assertTrue(table.getRow(0).getCell(4).getText().contains("Bien"));
                var row = table.getRow(1);
                assertTrue(row.getCell(0).getText().contains("Points de la région : 18"));
                assertTrue(row.getCell(0).getText().contains("Analyse — Qualité"));
                assertEquals(List.of("Exactitude", "Clarté"), row.getCell(1).getParagraphs().stream()
                        .map(paragraph -> paragraph.getText()).toList());
                assertEquals("7 / 25", row.getCell(2).getText());
                assertEquals("Travail à améliorer", row.getCell(3).getText());
                assertTrue(row.getCell(4).getText().contains("Travail satisfaisant"));
                assertTrue(row.getCell(4).getText().contains("Autre travail satisfaisant"));
                assertFalse(row.getCell(4).getText().contains("[X]"));
                assertEquals("FFF2CC", row.getCell(4).getColor());
                assertTrue(row.getCell(5).getText().contains("(-3) Justification absente"));
                assertTrue(row.getCell(5).getText().contains("à préciser"));
                assertFalse(row.getCell(5).getText().contains("Perte :"));
                assertTrue(document.getParagraphs().stream().map(p -> p.getText())
                        .anyMatch(line -> line.equals("Cours : Java")));
                assertFalse(document.getParagraphs().stream().map(p -> p.getText())
                        .anyMatch(line -> line.startsWith("Étudiant :")));
                assertTrue(document.getParagraphs().stream().map(p -> p.getText())
                        .anyMatch(line -> line.equals("Déductions : (-3) Retard; (-1) Orthographe")));
                assertTrue(document.getParagraphs().stream().map(p -> p.getText())
                        .anyMatch(line -> line.equals("Note totale : 3 points")));
            }
            db.execute("UPDATE note SET points=? WHERE copie_id=? AND cible=?",
                    9, copy, "C:" + c);
            assertEquals(file, new DocxExporter(db).export(evaluation, student));
            try (XWPFDocument document = new XWPFDocument(Files.newInputStream(file))) {
                assertEquals("9 / 25", document.getTables().get(0).getRow(1).getCell(2).getText());
                assertTrue(document.getParagraphs().stream().map(p -> p.getText())
                        .anyMatch(line -> line.equals("Note totale : 5 points")));
            }
            db.execute("UPDATE copie SET plagiat=1 WHERE id=?", copy);
            assertEquals(file, new DocxExporter(db).export(evaluation, student));
            try (XWPFDocument document = new XWPFDocument(Files.newInputStream(file))) {
                assertTrue(document.getTables().isEmpty());
                assertEquals(List.of("Plagiat", "Note totale : 0 points"),
                        document.getParagraphs().stream().map(p -> p.getText()).toList());
            }
            assertEquals(9, ((Number) db.query("SELECT points FROM note WHERE copie_id=? AND cible=?",
                    copy, "C:" + c).get(0).get("points")).intValue());
            assertEquals(2, db.query("SELECT * FROM choix WHERE copie_id=?", copy).size());
            assertEquals(1, db.query("SELECT * FROM commentaire_choisi WHERE copie_id=?", copy).size());
            assertEquals(2, db.query("SELECT * FROM deduction_choisie WHERE copie_id=?", copy).size());
            db.execute("UPDATE copie SET plagiat=0 WHERE id=?", copy);
            assertEquals(file, new DocxExporter(db).export(evaluation, student));
            try (XWPFDocument document = new XWPFDocument(Files.newInputStream(file))) {
                assertEquals("9 / 25", document.getTables().get(0).getRow(1).getCell(2).getText());
                assertTrue(document.getParagraphs().stream().map(p -> p.getText())
                        .anyMatch(line -> line.equals("Note totale : 5 points")));
                assertTrue(document.getTables().get(0).getRow(1).getCell(5).getText()
                        .contains("(-3) Justification absente"));
            }
            long unassociatedCopyId = db.insert(
                    "INSERT INTO copie(evaluation_id,dossier,original,nom,prenom) VALUES(?,?,?,?,?)",
                    e, "copie sans association", "copie sans association", "", "");
            Map<String,Object> unassociatedCopy = db.query(
                    "SELECT * FROM copie WHERE id=?", unassociatedCopyId).get(0);
            assertEquals("copie sans association.docx", DocxExporter.filename(unassociatedCopy));
            Path unassociatedFile = new DocxExporter(db).export(evaluation, unassociatedCopy);
            assertEquals("copie sans association.docx", unassociatedFile.getFileName().toString());
            try (XWPFDocument document = new XWPFDocument(Files.newInputStream(unassociatedFile))) {
                assertTrue(document.getParagraphs().stream().map(p -> p.getText())
                        .anyMatch(line -> line.equals("Cours : Java")));
                assertFalse(document.getParagraphs().stream().map(p -> p.getText())
                        .anyMatch(line -> line.startsWith("Étudiant :")));
            }
            assertThrows(IllegalArgumentException.class, () -> DocxExporter.filename("../X", "Y"));
        }
    }

    /** Vérifie l'export vide, sa lecture et le remplacement transactionnel d'une grille. */
    @Test void emptyGridDocxCanBeImportedAndReplaceGrid() throws Exception {
        Path copies = Files.createDirectory(temp.resolve("copies"));
        Path exports = Files.createDirectory(temp.resolve("exports"));
        try (Database db = new Database(temp.resolve("test.db"), TEST_KEY)) {
            long sourceEvaluation = evaluation(db, copies, exports);
            long targetEvaluation = evaluation(db, copies, exports);
            long sourceCopy = db.insert(
                    "INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    sourceEvaluation, "source", "source");
            long lowerLevel = db.insert(
                    "INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    sourceEvaluation, "À améliorer", 0, 4);
            long upperLevel = db.insert(
                    "INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    sourceEvaluation, "Bien", 5, 10);
            long sourceCriterion = db.insert(
                    "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                    sourceEvaluation, "Analyse", "Qualité", "Exactitude\nClarté", 25);
            long lowerBlock = db.insert(
                    "INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                    sourceCriterion, lowerLevel, "Travail à améliorer");
            long upperBlock = db.insert(
                    "INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                    sourceCriterion, upperLevel, "Travail satisfaisant");
            long firstComment = db.insert(
                    "INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    sourceCriterion, "Justification absente\nà préciser", 2);
            db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    sourceCriterion, "Seconde raison", 1);
            db.execute("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                    sourceCopy, sourceCriterion, upperBlock);
            db.execute("INSERT INTO commentaire_choisi(copie_id,commentaire_id) VALUES(?,?)",
                    sourceCopy, firstComment);
            db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                    sourceCopy, "C:" + sourceCriterion, 7);

            long targetCopy = db.insert(
                    "INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    targetEvaluation, "target", "target");
            long oldLevel = db.insert(
                    "INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    targetEvaluation, "Ancien niveau", 0, 10);
            long oldCriterion = db.insert(
                    "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                    targetEvaluation, "", "Ancien critère", "Ancien indicateur", 10);
            long oldBlock = db.insert(
                    "INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                    oldCriterion, oldLevel, "Ancien bloc");
            long oldComment = db.insert(
                    "INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    oldCriterion, "Ancien commentaire", 1);
            db.execute("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                    targetCopy, oldCriterion, oldBlock);
            db.execute("INSERT INTO commentaire_choisi(copie_id,commentaire_id) VALUES(?,?)",
                    targetCopy, oldComment);
            db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                    targetCopy, "C:" + oldCriterion, 8);

            Map<String, Object> source = db.query(
                    "SELECT * FROM evaluation WHERE id=?", sourceEvaluation).get(0);
            Path file = new DocxExporter(db).exportEmptyGrid(source, exports.resolve("grille vide.docx"));
            GridDocxImporter importer = new GridDocxImporter();
            GridDocxImporter.Grid grid = importer.read(file);
            assertEquals(List.of("À améliorer", "Bien"),
                    grid.levels().stream().map(GridDocxImporter.Level::name).toList());
            assertEquals(1, grid.criteria().size());
            GridDocxImporter.Criterion criterion = grid.criteria().get(0);
            assertEquals("Analyse", criterion.region());
            assertEquals("Qualité", criterion.name());
            assertEquals("Exactitude\nClarté", criterion.indicator());
            assertEquals(25, criterion.weight());
            assertEquals(List.of(List.of("Travail à améliorer"), List.of("Travail satisfaisant")),
                    criterion.blocksByLevel());
            assertEquals(List.of(new GridDocxImporter.Comment("Justification absente\nà préciser", 2),
                    new GridDocxImporter.Comment("Seconde raison", 1)), criterion.comments());
            assertThrows(IllegalArgumentException.class,
                    () -> importer.importInto(db, targetEvaluation, grid, false));

            importer.importInto(db, targetEvaluation, grid, true);
            assertEquals(0, db.query("SELECT id FROM critere WHERE evaluation_id=? AND nom=?",
                    targetEvaluation, "Ancien critère").size());
            assertEquals(0, db.query("SELECT id FROM niveau WHERE evaluation_id=? AND nom=?",
                    targetEvaluation, "Ancien niveau").size());
            assertEquals(0, db.query("SELECT id FROM bloc WHERE texte=?", "Ancien bloc").size());
            assertEquals(0, db.query("SELECT id FROM commentaire WHERE texte=?", "Ancien commentaire").size());
            assertEquals(0, db.query("SELECT * FROM choix WHERE copie_id=?", targetCopy).size());
            assertEquals(0, db.query("SELECT * FROM commentaire_choisi WHERE copie_id=?", targetCopy).size());
            assertEquals(0, db.query("SELECT * FROM note WHERE copie_id=?", targetCopy).size());
            assertEquals(1, db.query(
                    "SELECT id FROM critere WHERE evaluation_id=? AND nom=?", targetEvaluation, "Qualité").size());
            assertEquals(2, db.query(
                    "SELECT id FROM bloc WHERE critere_id IN "
                            + "(SELECT id FROM critere WHERE evaluation_id=?)", targetEvaluation).size());
            assertEquals(2, db.query(
                    "SELECT id FROM commentaire WHERE critere_id IN "
                            + "(SELECT id FROM critere WHERE evaluation_id=?)", targetEvaluation).size());
        }
    }
}
