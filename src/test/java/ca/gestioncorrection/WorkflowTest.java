package ca.gestioncorrection;

import ca.gestioncorrection.persistence.Database;
import ca.gestioncorrection.persistence.EncryptedDatabase;
import ca.gestioncorrection.service.DocxExporter;
import ca.gestioncorrection.service.CopyFileService;
import ca.gestioncorrection.service.CorrectionTransfer;
import ca.gestioncorrection.service.GridDocxImporter;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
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

    /** Transfère toutes les données de correction sans toucher au plagiat ni aux modèles partagés. */
    @Test void transfersCorrectionsAtomically() throws Exception {
        try (Database db = new Database(temp.resolve("transfer.db"), TEST_KEY)) {
            long evaluation = evaluation(db, temp, temp);
            long otherEvaluation = evaluation(db, temp, temp);
            long source = db.insert("INSERT INTO copie(evaluation_id,dossier,original,plagiat) VALUES(?,?,?,1)",
                    evaluation, "source", "source");
            long target = db.insert("INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    evaluation, "target", "target");
            long other = db.insert("INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    otherEvaluation, "other", "other");
            long criterion = db.insert("INSERT INTO critere(evaluation_id,nom,indicateur,ponderation) VALUES(?,?,?,?)",
                    evaluation, "Critère", "Indicateur", 10);
            long indicator = ((Number) db.query("SELECT id FROM indicateur WHERE critere_id=?", criterion)
                    .get(0).get("id")).longValue();
            long level = db.insert("INSERT INTO niveau(evaluation_id,nom) VALUES(?,?)", evaluation, "Niveau");
            long block = db.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                    criterion, level, "Bloc");
            long comment = db.insert("INSERT INTO commentaire(critere_id,texte,perte,masque) VALUES(?,?,?,1)",
                    criterion, "Commentaire", 2);
            long deduction = db.insert("INSERT INTO deduction(evaluation_id,texte,perte) VALUES(?,?,?)",
                    evaluation, "Déduction", 1);
            db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?),(?,?,?)",
                    source, "C:" + criterion, 8, source, "I:" + criterion + ":" + indicator, 3);
            db.execute("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)", source, criterion, block);
            db.execute("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id,perte_override) "
                    + "VALUES(?,?,?,?)", source, criterion, comment, 1.5);
            db.execute("INSERT INTO deduction_choisie(copie_id,deduction_id,perte_override) VALUES(?,?,?)",
                    source, deduction, 0.5);
            db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)", target, "ancienne", 1);
            CorrectionTransfer transfer = new CorrectionTransfer(db);
            assertTrue(transfer.hasCorrection(target));
            assertFalse(transfer.hasCorrection(other));
            assertThrows(IllegalArgumentException.class, () -> transfer.transfer(source, source, true, true));
            assertThrows(IllegalArgumentException.class, () -> transfer.transfer(source, other, true, true));
            assertThrows(IllegalStateException.class, () -> transfer.transfer(source, target, true, false));

            db.execute("CREATE TRIGGER fail_transfer BEFORE INSERT ON commentaire_choisi "
                    + "WHEN NEW.copie_id=" + target + " BEGIN SELECT RAISE(ABORT,'échec simulé'); END");
            assertThrows(SQLException.class, () -> transfer.transfer(source, target, true, true));
            assertEquals(1, db.query("SELECT * FROM note WHERE copie_id=? AND cible='ancienne'", target).size());
            assertTrue(transfer.hasCorrection(source));
            assertEquals(0, db.query("SELECT * FROM choix WHERE copie_id=?", target).size());
            db.execute("DROP TRIGGER fail_transfer");

            transfer.transfer(source, target, false, true);
            for (String selection : List.of("note ORDER BY cible", "choix ORDER BY critere_id,bloc_id",
                    "commentaire_choisi ORDER BY critere_id,commentaire_id",
                    "deduction_choisie ORDER BY deduction_id")) {
                String columns = selection.startsWith("note ") ? "cible,points"
                        : selection.startsWith("choix ") ? "critere_id,bloc_id,serie_id"
                        : selection.startsWith("commentaire") ? "critere_id,commentaire_id,perte_override"
                        : "deduction_id,perte_override";
                String[] parts = selection.split(" ORDER BY ");
                String sql = "SELECT " + columns + " FROM " + parts[0] + " WHERE copie_id=? ORDER BY " + parts[1];
                assertEquals(db.query(sql, source), db.query(sql, target));
            }
            assertEquals(1, ((Number) db.query("SELECT plagiat FROM copie WHERE id=?", source)
                    .get(0).get("plagiat")).intValue());
            assertEquals(0, ((Number) db.query("SELECT plagiat FROM copie WHERE id=?", target)
                    .get(0).get("plagiat")).intValue());
            transfer.transfer(source, target, true, true);
            assertFalse(transfer.hasCorrection(source));
            assertTrue(transfer.hasCorrection(target));
            assertEquals(1, db.query("SELECT * FROM commentaire WHERE id=?", comment).size());
            assertEquals(1, db.query("SELECT * FROM deduction WHERE id=?", deduction).size());
        }
    }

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

    /** Migre les anciennes associations comme des personnes et valide le type équipe. */
    @Test void migratesMissingCopyAssociationType() throws Exception {
        Path databaseFile = temp.resolve("legacy-copy-association.db");
        long copy;
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            long evaluation = evaluation(database, temp, temp);
            copy = database.insert("INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    evaluation, "copie", "copie");
            database.execute("ALTER TABLE copie DROP COLUMN association_type");
        }
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            assertEquals("PERSONNE", database.query("SELECT association_type FROM copie WHERE id=?", copy)
                    .get(0).get("association_type"));
            database.execute("UPDATE copie SET association_type='EQUIPE',nom=?,prenom='',da='' WHERE id=?",
                    "Équipe A", copy);
            assertEquals("EQUIPE", database.query("SELECT association_type FROM copie WHERE id=?", copy)
                    .get(0).get("association_type"));
            assertThrows(SQLException.class,
                    () -> database.execute("UPDATE copie SET association_type='AUTRE' WHERE id=?", copy));
        }
    }

    /** Ajoute le statut masqué aux commentaires d'une base existante sans modifier leurs sélections. */
    @Test void migratesCommentVisibilityColumn() throws Exception {
        Path databaseFile = temp.resolve("legacy-comment-visibility.db");
        long comment;
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            long evaluation = evaluation(database, temp, temp);
            long criterion = database.insert(
                    "INSERT INTO critere(evaluation_id,nom,indicateur,ponderation) VALUES(?,?,?,?)",
                    evaluation, "Critère", "Indicateur", 10);
            comment = database.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    criterion, "Commentaire conservé", 2);
            database.execute("ALTER TABLE commentaire DROP COLUMN masque");
        }
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            assertEquals(0, ((Number) database.query(
                    "SELECT masque FROM commentaire WHERE id=?", comment).get(0).get("masque")).intValue());
            database.execute("UPDATE commentaire SET masque=1 WHERE id=?", comment);
        }
        try (Database database = new Database(databaseFile, TEST_KEY)) {
            assertEquals(1, ((Number) database.query(
                    "SELECT masque FROM commentaire WHERE id=?", comment).get(0).get("masque")).intValue());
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

    /** Vérifie que la réinitialisation supprime la grille et ses corrections, mais conserve les déductions. */
    @Test void resetGridClearsCorrectionDataAndPreservesDeductions() throws Exception {
        try (Database db = new Database(temp.resolve("reset-grid.db"), TEST_KEY)) {
            long evaluationId = evaluation(db, temp, temp);
            long levelId = db.insert(
                    "INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    evaluationId, "Niveau", 0, 10);
            long criterionId = db.insert(
                    "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                    evaluationId, "Région", "Critère", "Indicateur", 10);
            long indicatorId = ((Number) db.query(
                    "SELECT id FROM indicateur WHERE critere_id=?", criterionId).get(0).get("id")).longValue();
            long seriesId = ((Number) db.query(
                    "SELECT id FROM serie_bloc WHERE indicateur_id=?", indicatorId).get(0).get("id")).longValue();
            long blockId = db.insert(
                    "INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                    criterionId, seriesId, levelId, "Bloc");
            long commentId = db.insert(
                    "INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    criterionId, "Commentaire", 1);
            long copyId = db.insert(
                    "INSERT INTO copie(evaluation_id,dossier,original,nom,prenom) VALUES(?,?,?,?,?)",
                    evaluationId, "copie", "copie", "Élève", "Test");
            db.insert("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                    copyId, criterionId, blockId);
            db.insert("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                    copyId, criterionId, commentId);
            db.insert("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                    copyId, "C:" + criterionId, 5);
            db.insert("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                    copyId, "I:" + criterionId + ":" + indicatorId, 5);
            db.insert("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                    copyId, "R:Région", 5);
            long deductionId = db.insert(
                    "INSERT INTO deduction(evaluation_id,texte,perte) VALUES(?,?,?)",
                    evaluationId, "Retard", 2);
            db.insert("INSERT INTO deduction_choisie(copie_id,deduction_id) VALUES(?,?)",
                    copyId, deductionId);
            db.execute("INSERT INTO grille_lock(evaluation_id,locked) VALUES(?,1)", evaluationId);

            GridDocxImporter importer = new GridDocxImporter();
            assertThrows(IllegalArgumentException.class, () -> importer.resetGrid(db, evaluationId));
            assertEquals(1, db.query("SELECT id FROM critere WHERE id=?", criterionId).size());

            db.execute("UPDATE grille_lock SET locked=0 WHERE evaluation_id=?", evaluationId);
            importer.resetGrid(db, evaluationId);

            assertTrue(db.query("SELECT id FROM niveau WHERE evaluation_id=?", evaluationId).isEmpty());
            assertTrue(db.query("SELECT id FROM critere WHERE evaluation_id=?", evaluationId).isEmpty());
            assertTrue(db.query("SELECT id FROM indicateur WHERE critere_id=?", criterionId).isEmpty());
            assertTrue(db.query("SELECT id FROM serie_bloc WHERE indicateur_id=?", indicatorId).isEmpty());
            assertTrue(db.query("SELECT id FROM commentaire WHERE critere_id=?", criterionId).isEmpty());
            assertTrue(db.query("SELECT * FROM choix WHERE copie_id=?", copyId).isEmpty());
            assertTrue(db.query("SELECT * FROM commentaire_choisi WHERE copie_id=?", copyId).isEmpty());
            assertTrue(db.query("SELECT * FROM note WHERE copie_id=?", copyId).isEmpty());
            assertEquals(1, db.query("SELECT id FROM deduction WHERE id=?", deductionId).size());
            assertEquals(1, db.query("SELECT * FROM deduction_choisie WHERE copie_id=?", copyId).size());
        }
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

    /** Vérifie qu'une base existante conserve ses niveaux pendant la migration de plages facultatives. */
    @Test void migratesExistingLevelRangesToNullableColumns() throws Exception {
        Path databaseFile = temp.resolve("legacy-levels.db");
        long evaluationId;
        try (Database db = new Database(databaseFile, TEST_KEY)) {
            evaluationId = evaluation(db, temp, temp);
            db.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    evaluationId, "Ancien niveau", 2, 8);
            db.execute("DROP TABLE niveau");
            db.execute("CREATE TABLE niveau (id INTEGER PRIMARY KEY, evaluation_id INTEGER NOT NULL "
                    + "REFERENCES evaluation(id), nom TEXT NOT NULL, minimum REAL NOT NULL, maximum REAL NOT NULL)");
            db.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    evaluationId, "Ancien niveau", 2, 8);
        }

        try (Database db = new Database(databaseFile, TEST_KEY)) {
            Map<String, Object> level = db.query(
                    "SELECT nom,minimum,maximum FROM niveau WHERE evaluation_id=?", evaluationId).get(0);
            assertEquals("Ancien niveau", level.get("nom"));
            assertEquals(2.0, ((Number) level.get("minimum")).doubleValue());
            assertEquals(8.0, ((Number) level.get("maximum")).doubleValue());
            assertEquals(0, ((Number) db.query("PRAGMA table_info(niveau)").stream()
                    .filter(column -> "minimum".equals(column.get("name"))).findFirst().orElseThrow()
                    .get("notnull")).intValue());
            db.saveLevel(evaluationId, null, "Niveau qualitatif", null, null);
            assertTrue(db.query("SELECT id FROM niveau WHERE nom=?", "Niveau qualitatif").size() == 1);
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
            assertEquals(1, db.query("SELECT ch.serie_id FROM choix ch JOIN serie_bloc sb "
                            + "ON sb.id=ch.serie_id JOIN indicateur i ON i.id=sb.indicateur_id "
                            + "WHERE ch.copie_id=? AND ch.critere_id=? AND i.texte=?",
                    copy, criterion, "Indicateur").size());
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
        long indicator;
        try (Database db = new Database(databaseFile, TEST_KEY)) {
            long evaluation = evaluation(db, temp, temp);
            copy = db.insert("INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    evaluation, "copy", "copy");
            long level = db.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    evaluation, "Niveau", 0, 100);
            criterion = db.insert("INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                    evaluation, "", "Critère", "Indicateur", 10);
            indicator = ((Number) db.query("SELECT id FROM indicateur WHERE critere_id=?", criterion)
                    .get(0).get("id")).longValue();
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
            db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                    copy, "I:" + indicator, 6);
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
            assertEquals(criterion, ((Number) db.query(
                    "SELECT critere_id FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?",
                    copy, comment).get(0).get("critere_id")).longValue());
            assertEquals(6.0, ((Number) db.query(
                    "SELECT points FROM note WHERE copie_id=? AND cible=?",
                    copy, "I:" + criterion + ":" + indicator).get(0).get("points")).doubleValue());
            assertTrue(db.query("PRAGMA foreign_key_check").isEmpty());
        }
    }

    /** Vérifie qu'une copie peut être enregistrée sans créer de dossier physique. */
    @Test void registersEmptyCopyWithoutFolder() throws Exception {
        try (Database db = new Database(temp.resolve("copy-without-folder.db"), TEST_KEY)) {
            long evaluationId = evaluation(db, temp, temp);
            long copyId = new CopyFileService(db).createEmptyCopyWithoutFolder(
                    evaluationId, "  Exemple  ", "  Élève ");

            Map<String, Object> copy = db.query("SELECT * FROM copie WHERE id=?", copyId).get(0);
            assertEquals("Exemple, Élève", copy.get("dossier"));
            assertEquals("Exemple, Élève", copy.get("original"));
            assertEquals("Exemple", copy.get("nom"));
            assertEquals("Élève", copy.get("prenom"));
            assertFalse(Files.exists(temp.resolve("Exemple, Élève")));
        }
    }

    /** Crée une copie d'équipe avec ou sans dossier physique en conservant uniquement son nom. */
    @Test void registersEmptyTeamCopyWithOrWithoutFolder() throws Exception {
        Path copies = Files.createDirectory(temp.resolve("empty-team-copies"));
        try (Database db = new Database(temp.resolve("empty-team-copy.db"), TEST_KEY)) {
            long evaluationId = evaluation(db, copies, temp);
            CopyFileService service = new CopyFileService(db);

            long withFolder = service.createEmptyTeamCopy(evaluationId, copies, "  Équipe physique  ");
            long withoutFolder = service.createEmptyTeamCopyWithoutFolder(evaluationId, "Équipe sans dossier");

            Map<String, Object> physical = db.query("SELECT * FROM copie WHERE id=?", withFolder).get(0);
            assertEquals("EQUIPE", physical.get("association_type"));
            assertEquals("Équipe physique", physical.get("nom"));
            assertEquals("", physical.get("prenom"));
            assertEquals("", physical.get("da"));
            assertTrue(Files.isDirectory(copies.resolve("Équipe physique")));
            Map<String, Object> virtual = db.query("SELECT * FROM copie WHERE id=?", withoutFolder).get(0);
            assertEquals("EQUIPE", virtual.get("association_type"));
            assertEquals("Équipe sans dossier", virtual.get("nom"));
            assertEquals("", virtual.get("prenom"));
            assertEquals("", virtual.get("da"));
            assertFalse(Files.exists(copies.resolve("Équipe sans dossier")));
        }
    }

    /** Vérifie les quatre formats choisis et l'import sans association pour un nom incompatible. */
    @Test void scansUsingSelectedStudentNameFormat() throws Exception {
        Path copies = Files.createDirectory(temp.resolve("formatted-copies"));
        for (String folder : List.of(
                "Jean Pierre Tremblay (1234567)",
                "Tremblay, Jean Pierre (1234567)",
                "Jean Pierre Tremblay",
                "Tremblay, Jean Pierre",
                "Dossier",
                "Tremblay, Jean (1234567)")) {
            Files.createDirectory(copies.resolve(folder));
        }

        try (Database db = new Database(temp.resolve("formatted-copy-import.db"), TEST_KEY)) {
            CopyFileService service = new CopyFileService(db);
            List<CopyFileService.StudentNameFormat> formats = List.of(
                    CopyFileService.StudentNameFormat.FIRST_LAST_WITH_DA,
                    CopyFileService.StudentNameFormat.LAST_FIRST_WITH_DA,
                    CopyFileService.StudentNameFormat.FIRST_LAST,
                    CopyFileService.StudentNameFormat.LAST_FIRST);
            List<String> matchingFolders = List.of(
                    "Jean Pierre Tremblay (1234567)",
                    "Tremblay, Jean Pierre (1234567)",
                    "Jean Pierre Tremblay",
                    "Tremblay, Jean Pierre");
            List<String> expectedLastNames = List.of(
                    "Pierre Tremblay", "Tremblay Pierre", "Pierre Tremblay", "Tremblay Pierre");
            List<String> expectedFirstNames = List.of("Jean", "Jean", "Jean", "Jean");
            List<String> expectedDa = List.of("1234567", "1234567", "", "");

            for (int index = 0; index < formats.size(); index++) {
                long evaluationId = evaluation(db, temp, temp);
                service.scan(evaluationId, copies, formats.get(index));
                Map<String, Object> match = db.query(
                        "SELECT nom,prenom,da FROM copie WHERE evaluation_id=? AND dossier=?",
                        evaluationId, matchingFolders.get(index)).get(0);
                assertEquals(expectedLastNames.get(index), match.get("nom"));
                assertEquals(expectedFirstNames.get(index), match.get("prenom"));
                assertEquals(expectedDa.get(index), match.get("da"));
                Map<String, Object> invalid = db.query(
                        "SELECT nom,prenom,da FROM copie WHERE evaluation_id=? AND dossier='Dossier'",
                        evaluationId).get(0);
                assertEquals("", invalid.get("nom"));
                assertEquals("", invalid.get("prenom"));
                assertEquals("", invalid.get("da"));
            }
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

    /** Vérifie qu'une équipe est anonymisée et désanonymisée par son nom unique. */
    @Test void anonymizesTeamNameInCopyFiles() throws Exception {
        Path copies = Files.createDirectory(temp.resolve("team-copies"));
        Path folder = Files.createDirectory(copies.resolve("Équipe A"));
        Files.writeString(folder.resolve("Équipe A - travail.docx"), "document");

        try (Database database = new Database(temp.resolve("team-copy.db"), TEST_KEY)) {
            long evaluation = evaluation(database, copies, temp);
            long copyId = database.insert(
                    "INSERT INTO copie(evaluation_id,dossier,original,nom,association_type) VALUES(?,?,?,?,?)",
                    evaluation, "Équipe A", "Équipe A", "Équipe A", "EQUIPE");
            CopyFileService service = new CopyFileService(database);
            Map<String, Object> copy = database.query("SELECT * FROM copie WHERE id=?", copyId).get(0);

            service.rename(copies, copy, true);

            Map<String, Object> anonymous = database.query("SELECT * FROM copie WHERE id=?", copyId).get(0);
            String alias = anonymous.get("dossier").toString();
            assertTrue(Files.exists(copies.resolve(alias).resolve(alias + " - travail.docx")));
            assertFalse(Files.exists(folder.resolve("Équipe A - travail.docx")));

            service.rename(copies, anonymous, false);

            assertTrue(Files.exists(folder.resolve("Équipe A - travail.docx")));
            assertEquals(0, ((Number) database.query("SELECT anonyme FROM copie WHERE id=?", copyId)
                    .get(0).get("anonyme")).intValue());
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
            db.insert("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id,perte_override) "
                            + "VALUES(?,?,?,?)", copy, c, comment, 3);
            db.execute("UPDATE commentaire SET masque=1 WHERE id=?", comment);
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
            assertEquals(List.of(List.of("Travail satisfaisant", "Autre travail satisfaisant"),
                    List.of("Travail à améliorer")),
                    imported.blocksByLevel());
            assertEquals(List.of(new GridDocxImporter.Comment("Justification absente\nà préciser", 3)),
                    imported.comments());
            assertEquals("CRITERE", imported.pointsMode());
            assertEquals("Exactitude\nClarté", imported.indicators().get(0).text());
            assertEquals("Série 1", imported.indicators().get(0).series().get(0).name());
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
                assertTrue(table.getRow(0).getCell(3).getText().contains("Bien"));
                assertTrue(table.getRow(0).getCell(4).getText().contains("À améliorer"));
                var row = table.getRow(1);
                assertTrue(row.getCell(0).getText().contains("Points de la région : 18"));
                assertTrue(row.getCell(0).getText().contains("Analyse — Qualité"));
                assertEquals("Exactitude\nClarté", row.getCell(1).getText());
                assertFalse(row.getCell(1).getText().contains("Mode de points"));
                assertFalse(row.getCell(1).getText().contains("Indicateur 1"));
                assertFalse(row.getCell(1).getText().contains("Série 1"));
                assertEquals("7 / 25", row.getCell(2).getText());
                assertTrue(row.getCell(3).getText().contains("Travail satisfaisant"));
                assertTrue(row.getCell(4).getText().contains("Travail à améliorer"));
                assertTrue(row.getCell(3).getText().contains("Autre travail satisfaisant"));
                assertFalse(row.getCell(3).getText().contains("[X]"));
                assertEquals("FFF2CC", row.getCell(3).getColor());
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
            long teamCopyId = db.insert(
                    "INSERT INTO copie(evaluation_id,dossier,original,nom,association_type) VALUES(?,?,?,?,?)",
                    e, "Équipe Alpha", "Équipe Alpha", "Équipe Alpha", "EQUIPE");
            Map<String,Object> teamCopy = db.query("SELECT * FROM copie WHERE id=?", teamCopyId).get(0);
            assertEquals("Équipe Alpha.docx", DocxExporter.filename(teamCopy));
            Path teamFile = new DocxExporter(db).export(evaluation, teamCopy);
            assertEquals("Équipe Alpha.docx", teamFile.getFileName().toString());
            assertThrows(IllegalArgumentException.class, () -> DocxExporter.filename("../X", "Y"));
            assertThrows(IllegalArgumentException.class,
                    () -> DocxExporter.filename(Map.of("association_type", "EQUIPE", "nom", "../X",
                            "prenom", "", "dossier", "Équipe Alpha")));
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
            db.execute("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                    sourceCopy, sourceCriterion, firstComment);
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
            db.execute("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                    targetCopy, oldCriterion, oldComment);
            db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                    targetCopy, "C:" + oldCriterion, 8);

            Map<String, Object> source = db.query(
                    "SELECT * FROM evaluation WHERE id=?", sourceEvaluation).get(0);
            Path file = new DocxExporter(db).exportEmptyGrid(source, exports.resolve("grille vide.docx"));
            GridDocxImporter importer = new GridDocxImporter();
            GridDocxImporter.Grid grid = importer.read(file);
            assertEquals(List.of("Bien", "À améliorer"),
                    grid.levels().stream().map(GridDocxImporter.Level::name).toList());
            assertEquals(1, grid.criteria().size());
            GridDocxImporter.Criterion criterion = grid.criteria().get(0);
            assertEquals("Analyse", criterion.region());
            assertEquals("Qualité", criterion.name());
            assertEquals("Exactitude\nClarté", criterion.indicator());
            assertEquals("CRITERE", criterion.pointsMode());
            assertEquals(1, criterion.indicators().size());
            assertEquals(1, criterion.indicators().get(0).series().size());
            assertEquals(25, criterion.weight());
            assertEquals(List.of(List.of("Travail satisfaisant"), List.of("Travail à améliorer")),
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

    /** Vérifie le regroupement des lignes fusionnées à l'import et leur fusion à l'export. */
    @Test void docxRoundTripsMultipleIndicatorsAndBlockSeries() throws Exception {
        try (Database db = new Database(temp.resolve("hierarchy-docx.db"), TEST_KEY)) {
            long sourceEvaluation = evaluation(db, temp, temp);
            long targetEvaluation = evaluation(db, temp, temp);
            long firstLevel = db.insert(
                    "INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    sourceEvaluation, "Débutant", 0, 50);
            long secondLevel = db.insert(
                    "INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    sourceEvaluation, "Avancé", 51, 100);
            long criterion = db.insert(
                    "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation,mode_points) "
                            + "VALUES(?,?,?,?,?,?)",
                    sourceEvaluation, "Analyse", "Qualité", "Analyse\ncritique", 25, "INDICATEUR");
            long firstIndicator = ((Number) db.query(
                    "SELECT id FROM indicateur WHERE critere_id=?", criterion).get(0).get("id")).longValue();
            long firstSeries = ((Number) db.query(
                    "SELECT id FROM serie_bloc WHERE indicateur_id=?", firstIndicator).get(0).get("id")).longValue();
            db.execute("UPDATE serie_bloc SET nom=? WHERE id=?", "Éléments A", firstSeries);
            db.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                    criterion, firstSeries, firstLevel, "Bloc A1\navec détail");
            db.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                    criterion, firstSeries, secondLevel, "Bloc A2");
            long secondSeries = db.insert(
                    "INSERT INTO serie_bloc(indicateur_id,nom,ordre) VALUES(?,?,?)",
                    firstIndicator, "Éléments B", 2);
            db.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                    criterion, secondSeries, firstLevel, "Bloc B1");
            long secondIndicator = db.insert(
                    "INSERT INTO indicateur(critere_id,texte,ordre) VALUES(?,?,?)",
                    criterion, "Justification", 2);
            long thirdSeries = ((Number) db.query(
                    "SELECT id FROM serie_bloc WHERE indicateur_id=?", secondIndicator).get(0).get("id")).longValue();
            db.execute("UPDATE serie_bloc SET nom=? WHERE id=?", "Série justification", thirdSeries);
            db.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                    criterion, thirdSeries, secondLevel, "Bloc J2");

            Map<String, Object> evaluation = db.query(
                    "SELECT * FROM evaluation WHERE id=?", sourceEvaluation).get(0);
            Path file = new DocxExporter(db).exportEmptyGrid(evaluation, temp.resolve("hierarchie.docx"));
            try (XWPFDocument document = new XWPFDocument(Files.newInputStream(file))) {
                var documentXmlErrors = new java.util.ArrayList<org.apache.xmlbeans.XmlError>();
                assertTrue(document.getDocument().validate(
                        new org.apache.xmlbeans.XmlOptions().setErrorListener(documentXmlErrors)),
                        documentXmlErrors.toString());
                XWPFTable table = document.getTables().get(0);
                assertEquals(4, table.getRows().size());
                assertAllCellsContainParagraphs(table);
                var tableXmlErrors = new java.util.ArrayList<org.apache.xmlbeans.XmlError>();
                assertTrue(table.getCTTbl().validate(
                        new org.apache.xmlbeans.XmlOptions().setErrorListener(tableXmlErrors)),
                        tableXmlErrors.toString());
                assertEquals("pct", table.getCTTbl().getTblPr().getTblW().getType().toString());
                assertEquals("5000", table.getCTTbl().getTblPr().getTblW().getW().toString());
                assertEquals("Avancé", table.getRow(0).getCell(3).getText().split("\\n")[0]);
                assertEquals("Débutant", table.getRow(0).getCell(4).getText().split("\\n")[0]);
                int tableWidth = 0;
                for (int column = 0; column < table.getRow(0).getTableCells().size(); column++) {
                    var cellWidth = table.getRow(0).getCell(column).getCTTc().getTcPr().getTcW();
                    String percentageWidth = cellWidth.getW().toString();
                    assertEquals("pct", cellWidth.getType().toString());
                    tableWidth += Integer.parseInt(percentageWidth);
                    for (XWPFTableRow row : table.getRows()) {
                        assertEquals(percentageWidth,
                                row.getCell(column).getCTTc().getTcPr().getTcW().getW().toString());
                    }
                }
                assertEquals(5000, tableWidth);
                assertEquals(table.getRow(0).getTableCells().size(),
                        table.getCTTbl().getTblGrid().sizeOfGridColArray());
                int gridWidth = 0;
                for (int column = 0; column < table.getCTTbl().getTblGrid().sizeOfGridColArray(); column++) {
                    gridWidth += Integer.parseInt(
                            table.getCTTbl().getTblGrid().getGridColArray(column).getW().toString());
                }
                assertEquals(14760, gridWidth);
                assertMergedCell(table.getRow(1).getCell(0), STMerge.RESTART);
                assertMergedCell(table.getRow(2).getCell(0), STMerge.CONTINUE);
                assertMergedCell(table.getRow(3).getCell(0), STMerge.CONTINUE);
                assertMergedCell(table.getRow(1).getCell(2), STMerge.RESTART);
                assertMergedCell(table.getRow(2).getCell(2), STMerge.CONTINUE);
                assertMergedCell(table.getRow(3).getCell(2), STMerge.CONTINUE);
                assertMergedCell(table.getRow(1).getCell(1), STMerge.RESTART);
                assertMergedCell(table.getRow(2).getCell(1), STMerge.CONTINUE);
                assertMergedCell(table.getRow(3).getCell(1), STMerge.RESTART);
                assertMergedCell(table.getRow(1).getCell(5), STMerge.RESTART);
                assertMergedCell(table.getRow(2).getCell(5), STMerge.CONTINUE);
                assertMergedCell(table.getRow(3).getCell(5), STMerge.CONTINUE);
            }
            long copyId = db.insert("INSERT INTO copie(evaluation_id,dossier,original) VALUES(?,?,?)",
                    sourceEvaluation, "copie", "copie");
            Map<String, Object> copy = db.query("SELECT * FROM copie WHERE id=?", copyId).get(0);
            Path gradedFile = new DocxExporter(db).export(evaluation, copy);
            try (XWPFDocument document = new XWPFDocument(Files.newInputStream(gradedFile))) {
                assertAllCellsContainParagraphs(document.getTables().get(0));
                var documentXmlErrors = new java.util.ArrayList<org.apache.xmlbeans.XmlError>();
                assertTrue(document.getDocument().validate(
                        new org.apache.xmlbeans.XmlOptions().setErrorListener(documentXmlErrors)),
                        documentXmlErrors.toString());
                assertTrue(document.getParagraphs().stream()
                        .noneMatch(paragraph -> paragraph.getText().startsWith("Déductions :")));
            }
            GridDocxImporter importer = new GridDocxImporter();
            GridDocxImporter.Grid importedGrid = importer.read(file);
            assertEquals(List.of("Avancé", "Débutant"),
                    importedGrid.levels().stream().map(GridDocxImporter.Level::name).toList());
            GridDocxImporter.Criterion imported = importedGrid.criteria().get(0);
            assertEquals("CRITERE", imported.pointsMode());
            assertEquals(List.of("Analyse\ncritique", "Justification"),
                    imported.indicators().stream().map(GridDocxImporter.Indicator::text).toList());
            assertEquals(List.of("Série 1", "Série 2"),
                    imported.indicators().get(0).series().stream()
                            .map(GridDocxImporter.Series::name).toList());
            assertEquals(List.of("Bloc A2"), imported.indicators().get(0)
                    .series().get(0).blocksByLevel().get(0));
            assertEquals(List.of("Bloc A1\navec détail"), imported.indicators().get(0)
                    .series().get(0).blocksByLevel().get(1));
            assertEquals(List.of("Bloc J2"), imported.indicators().get(1)
                    .series().get(0).blocksByLevel().get(0));

            importer.importInto(db, targetEvaluation, importer.read(file), false);
            long importedCriterion = ((Number) db.query(
                    "SELECT id FROM critere WHERE evaluation_id=?", targetEvaluation).get(0).get("id")).longValue();
            assertEquals("CRITERE", db.query(
                    "SELECT mode_points FROM critere WHERE id=?", importedCriterion).get(0).get("mode_points"));
            assertEquals(2, db.query(
                    "SELECT id FROM indicateur WHERE critere_id=?", importedCriterion).size());
            assertEquals(3, db.query("SELECT sb.id FROM serie_bloc sb JOIN indicateur i "
                    + "ON i.id=sb.indicateur_id WHERE i.critere_id=?", importedCriterion).size());
            assertEquals(4, db.query("SELECT id FROM bloc WHERE critere_id=?", importedCriterion).size());
        }
    }

    /** Vérifie les pondérations par indicateur de la grille fournie et les dimensions exportées. */
    @Test void importsIndicatorPointsFromSampleGridAndExportsConsistentTableRows() throws Exception {
        Path source = temp.resolve("Grille.docx");
        try (var fixture = WorkflowTest.class.getResourceAsStream("/Grille.docx")) {
            assertNotNull(fixture);
            Files.copy(fixture, source);
        }

        GridDocxImporter importer = new GridDocxImporter();
        GridDocxImporter.Grid grid = importer.read(source);
        GridDocxImporter.Criterion first = grid.criteria().get(0);
        assertEquals("INDICATEUR", first.pointsMode());
        assertEquals(14.0, first.weight());
        assertEquals(List.of(8.0, 6.0),
                first.indicators().stream().map(GridDocxImporter.Indicator::weight).toList());
        GridDocxImporter.Criterion last = grid.criteria().get(grid.criteria().size() - 1);
        assertEquals(15.0, last.weight());
        assertEquals(List.of(2.0, 5.0, 3.0, 5.0),
                last.indicators().stream().map(GridDocxImporter.Indicator::weight).toList());

        try (Database db = new Database(temp.resolve("indicator-points.db"), TEST_KEY)) {
            long evaluationId = evaluation(db, temp, temp);
            importer.importInto(db, evaluationId, grid, false);
            long firstCriterionId = ((Number) db.query(
                    "SELECT id FROM critere WHERE evaluation_id=? ORDER BY id LIMIT 1", evaluationId)
                    .get(0).get("id")).longValue();
            assertEquals(14.0, ((Number) db.query(
                    "SELECT ponderation FROM critere WHERE id=?", firstCriterionId).get(0).get("ponderation"))
                    .doubleValue());
            assertEquals(List.of(8.0, 6.0), db.query(
                    "SELECT ponderation FROM indicateur WHERE critere_id=? ORDER BY ordre,id", firstCriterionId)
                    .stream().map(row -> ((Number) row.get("ponderation")).doubleValue()).toList());

            Map<String, Object> evaluation = db.query(
                    "SELECT * FROM evaluation WHERE id=?", evaluationId).get(0);
            Path exported = new DocxExporter(db).exportEmptyGrid(evaluation, temp.resolve("indicator-points.docx"));
            try (XWPFDocument document = new XWPFDocument(Files.newInputStream(exported))) {
                XWPFTable table = document.getTables().get(0);
                int columnCount = table.getRow(0).getTableCells().size();
                assertEquals(8, columnCount);
                assertEquals(17, table.getRows().size());
                assertTrue(table.getRows().stream()
                        .allMatch(row -> row.getTableCells().size() == columnCount));
            }
            GridDocxImporter.Criterion roundTrip = importer.read(exported).criteria().get(0);
            assertEquals(14.0, roundTrip.weight());
            assertEquals(List.of(8.0, 6.0),
                    roundTrip.indicators().stream().map(GridDocxImporter.Indicator::weight).toList());
        }
    }

    @Test void importsPlainIndicatorRowsUnderAMergedCriterionCell() throws Exception {
        Path file = temp.resolve("merged-criterion.docx");
        try (XWPFDocument document = new XWPFDocument()) {
            document.createParagraph().createRun().setText("Grille de correction — Exemple");
            XWPFTable table = document.createTable(3, 5);
            setCell(table.getRow(0), 0, "Critère");
            setCell(table.getRow(0), 1, "Indicateur");
            setCell(table.getRow(0), 2, "Points (obtenus / pondération)");
            setCell(table.getRow(0), 3, "Niveau [0 – 10]");
            setCell(table.getRow(0), 4, "Commentaire");
            setCell(table.getRow(1), 0, "Analyse — Qualité");
            setCell(table.getRow(1), 1, "Exactitude");
            setCell(table.getRow(1), 2, "— / 25");
            setCell(table.getRow(1), 3, "Réponse précise");
            setCell(table.getRow(1), 4, "(-2) Justification manquante");
            setVerticalMerge(table.getRow(1).getCell(0), true);
            setCell(table.getRow(2), 1, "Clarté");
            setCell(table.getRow(2), 3, "Réponse claire");
            setVerticalMerge(table.getRow(2).getCell(0), false);
            try (var output = Files.newOutputStream(file)) {
                document.write(output);
            }
        }

        GridDocxImporter.Criterion criterion = new GridDocxImporter().read(file).criteria().get(0);
        assertEquals("Analyse", criterion.region());
        assertEquals("Qualité", criterion.name());
        assertEquals(25, criterion.weight());
        assertEquals(List.of("Exactitude", "Clarté"),
                criterion.indicators().stream().map(GridDocxImporter.Indicator::text).toList());
        assertEquals(List.of("Réponse précise"),
                criterion.indicators().get(0).series().get(0).blocksByLevel().get(0));
        assertEquals(List.of("Réponse claire"),
                criterion.indicators().get(1).series().get(0).blocksByLevel().get(0));
        assertEquals(List.of(new GridDocxImporter.Comment("Justification manquante", 2)),
                criterion.comments());
    }

    /** Vérifie le découpage des séries par ligne vide et le tiret comme bloc absent. */
    @Test void importsSeriesSeparatedByBlankLinesAndHyphenAsEmptyBlock() throws Exception {
        Path file = temp.resolve("series-in-columns.docx");
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFTable table = document.createTable(2, 5);
            setCell(table.getRow(0), 0, "Critère");
            setCell(table.getRow(0), 1, "Indicateur");
            setCell(table.getRow(0), 2, "Points");
            setCell(table.getRow(0), 3, "Niveau 1");
            setCell(table.getRow(0), 4, "Niveau 2");
            setCell(table.getRow(1), 0, "Projet — Qualité");
            setCell(table.getRow(1), 1, "Indicateur");
            setCell(table.getRow(1), 2, "10");
            setCell(table.getRow(1), 3, "Bloc série 1\n\nBloc série 2");
            setCell(table.getRow(1), 4, "-\n\nBloc série 2 niveau 2");
            try (var output = Files.newOutputStream(file)) {
                document.write(output);
            }
        }

        GridDocxImporter.Criterion criterion = new GridDocxImporter().read(file).criteria().get(0);
        List<GridDocxImporter.Series> series = criterion.indicators().get(0).series();
        assertEquals(List.of("Série 1", "Série 2"), series.stream()
                .map(GridDocxImporter.Series::name).toList());
        assertEquals(List.of(List.of("Bloc série 1"), List.of()), series.get(0).blocksByLevel());
        assertEquals(List.of(List.of("Bloc série 2"), List.of("Bloc série 2 niveau 2")),
                series.get(1).blocksByLevel());
    }

    /** Vérifie qu'une série peut ne contenir aucun bloc pour un niveau intermédiaire. */
    @Test void docxRoundTripsSeriesWithMissingLevelBlocks() throws Exception {
        try (Database db = new Database(temp.resolve("missing-level-blocks.db"), TEST_KEY)) {
            long sourceEvaluation = evaluation(db, temp, temp);
            long targetEvaluation = evaluation(db, temp, temp);
            List<Long> levels = new java.util.ArrayList<>();
            for (int level = 1; level <= 4; level++) {
                levels.add(db.insert(
                        "INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                        sourceEvaluation, "Niveau " + level, (level - 1) * 10, level * 10 - 1));
            }
            long criterion = db.insert(
                    "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                    sourceEvaluation, "", "Critère", "Indicateur", 10);
            long indicator = ((Number) db.query(
                    "SELECT id FROM indicateur WHERE critere_id=?", criterion).get(0).get("id")).longValue();
            long series = ((Number) db.query(
                    "SELECT id FROM serie_bloc WHERE indicateur_id=?", indicator).get(0).get("id")).longValue();
            for (int levelIndex : List.of(0, 1, 3)) {
                db.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                        criterion, series, levels.get(levelIndex), "Bloc au niveau " + (levelIndex + 1));
            }

            Map<String, Object> evaluation = db.query(
                    "SELECT * FROM evaluation WHERE id=?", sourceEvaluation).get(0);
            Path file = new DocxExporter(db).exportEmptyGrid(evaluation, temp.resolve("niveaux-partiels.docx"));
            GridDocxImporter importer = new GridDocxImporter();
            GridDocxImporter.Criterion imported = importer.read(file).criteria().get(0);
            assertEquals(List.of(List.of("Bloc au niveau 4"), List.of(), List.of("Bloc au niveau 2"),
                    List.of("Bloc au niveau 1")),
                    imported.indicators().get(0).series().get(0).blocksByLevel());

            importer.importInto(db, targetEvaluation, importer.read(file), false);
            long importedCriterion = ((Number) db.query(
                    "SELECT id FROM critere WHERE evaluation_id=?", targetEvaluation).get(0).get("id")).longValue();
            assertEquals(3, db.query("SELECT id FROM bloc WHERE critere_id=?", importedCriterion).size());
            assertEquals(0, db.query("SELECT b.id FROM bloc b JOIN niveau n ON n.id=b.niveau_id "
                    + "WHERE b.critere_id=? AND n.nom=?", importedCriterion, "Niveau 3").size());
        }
    }

    /** Vérifie qu'une grille sans colonne de commentaires s'importe sans commentaire. */
    @Test void docxImportsGridWithoutCommentColumn() throws Exception {
        try (Database db = new Database(temp.resolve("optional-comments.db"), TEST_KEY)) {
            long sourceEvaluation = evaluation(db, temp, temp);
            long targetEvaluation = evaluation(db, temp, temp);
            db.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    sourceEvaluation, "Niveau 1", 0, 10);
            long criterion = db.insert(
                    "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                    sourceEvaluation, "", "Critère", "Indicateur", 10);
            db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    criterion, "Commentaire absent du document", 1);
            Map<String, Object> evaluation = db.query(
                    "SELECT * FROM evaluation WHERE id=?", sourceEvaluation).get(0);
            Path exported = new DocxExporter(db).exportEmptyGrid(evaluation, temp.resolve("avec-commentaires.docx"));
            Path withoutComments = temp.resolve("sans-colonne-commentaires.docx");
            try (XWPFDocument document = new XWPFDocument(Files.newInputStream(exported))) {
                for (XWPFTableRow row : document.getTables().get(0).getRows()) {
                    row.removeCell(row.getTableCells().size() - 1);
                }
                try (var output = Files.newOutputStream(withoutComments)) {
                    document.write(output);
                }
            }

            GridDocxImporter importer = new GridDocxImporter();
            GridDocxImporter.Grid grid = importer.read(withoutComments);
            assertEquals(List.of("Niveau 1"), grid.levels().stream().map(GridDocxImporter.Level::name).toList());
            assertTrue(grid.criteria().get(0).comments().isEmpty());
            importer.importInto(db, targetEvaluation, grid, false);
            assertEquals(0, db.query("SELECT cm.id FROM commentaire cm JOIN critere cr "
                    + "ON cr.id=cm.critere_id WHERE cr.evaluation_id=?", targetEvaluation).size());
        }
    }

    /** Vérifie l'import et le réexport d'une grille qualitative sans titre, plages ni commentaires. */
    @Test void docxRoundTripsTitlelessQualitativeLevelsWithoutComments() throws Exception {
        Path file = temp.resolve("grille-qualitative.docx");
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFTable table = document.createTable(3, 5);
            setCell(table.getRow(0), 0, "Critère");
            setCell(table.getRow(0), 1, "Indicateur");
            setCell(table.getRow(0), 2, "Points");
            setCell(table.getRow(0), 3, "Réalisé");
            setCell(table.getRow(0), 4, "En progression");
            setCell(table.getRow(1), 0, "Projet — Qualité");
            setCell(table.getRow(1), 1, "Exactitude");
            setCell(table.getRow(1), 2, "10");
            setCell(table.getRow(1), 3, "Réponse précise");
            setCell(table.getRow(1), 4, "Réponse incomplète");
            setVerticalMerge(table.getRow(1).getCell(0), true);
            setCell(table.getRow(2), 0, "");
            setCell(table.getRow(2), 1, "Clarté");
            setCell(table.getRow(2), 2, "");
            setCell(table.getRow(2), 3, "Réponse claire");
            setCell(table.getRow(2), 4, "Réponse confuse");
            setVerticalMerge(table.getRow(2).getCell(0), false);
            try (var output = Files.newOutputStream(file)) {
                document.write(output);
            }
        }

        GridDocxImporter importer = new GridDocxImporter();
        GridDocxImporter.Grid grid = importer.read(file);
        assertEquals(List.of("Réalisé", "En progression"),
                grid.levels().stream().map(GridDocxImporter.Level::name).toList());
        assertTrue(grid.levels().stream().allMatch(level -> level.minimum() == null && level.maximum() == null));
        assertEquals(List.of("Exactitude", "Clarté"),
                grid.criteria().get(0).indicators().stream().map(GridDocxImporter.Indicator::text).toList());
        assertTrue(grid.criteria().get(0).comments().isEmpty());
        GridDocxImporter.Grid configured = importer.withLevelIntervals(grid, List.of(
                new GridDocxImporter.Level("Réalisé", 5.0, 10.0),
                new GridDocxImporter.Level("En progression", 0.0, 4.0)), true);
        assertEquals(List.of("En progression", "Réalisé"),
                configured.levels().stream().map(GridDocxImporter.Level::name).toList());
        assertEquals(List.of(List.of("Réponse incomplète"), List.of("Réponse précise")),
                configured.criteria().get(0).indicators().get(0).series().get(0).blocksByLevel());
        assertThrows(IllegalArgumentException.class, () -> importer.withLevelIntervals(grid, List.of(
                new GridDocxImporter.Level("Réalisé", 0.0, 5.0),
                new GridDocxImporter.Level("En progression", 5.0, 10.0)), false));
        try (Database db = new Database(temp.resolve("qualitative-grid.db"), TEST_KEY)) {
            long evaluationId = evaluation(db, temp, temp);
            importer.importInto(db, evaluationId, configured, false);
            assertEquals(2, db.query("SELECT id FROM niveau WHERE evaluation_id=?", evaluationId).size());
            assertEquals(1, db.query("SELECT id FROM critere WHERE evaluation_id=?", evaluationId).size());
            assertEquals(4, db.query("SELECT id FROM bloc WHERE critere_id IN "
                    + "(SELECT id FROM critere WHERE evaluation_id=?)", evaluationId).size());
            Map<String, Object> evaluation = db.query(
                    "SELECT * FROM evaluation WHERE id=?", evaluationId).get(0);
            Path exported = new DocxExporter(db).exportEmptyGrid(evaluation, temp.resolve("qualitative-export.docx"));
            GridDocxImporter.Grid roundTrip = importer.read(exported);
            assertEquals(List.of("Réalisé", "En progression"),
                    roundTrip.levels().stream().map(GridDocxImporter.Level::name).toList());
        }
    }

    /** Vérifie qu'une erreur de format identifie l'en-tête de niveau fautif et le format attendu. */
    @Test void docxImportExplainsInvalidLevelHeader() throws Exception {
        Path file = temp.resolve("en-tete-niveau-invalide.docx");
        try (XWPFDocument document = new XWPFDocument()) {
            document.createParagraph().createRun().setText("Grille de correction — Test");
            XWPFTable table = document.createTable(1, 4);
            setCell(table.getRow(0), 0, "Critère");
            setCell(table.getRow(0), 1, "Indicateur");
            setCell(table.getRow(0), 2, "Points");
            setCell(table.getRow(0), 3, "Réalisé [x – y]");
            try (var output = Files.newOutputStream(file)) {
                document.write(output);
            }
        }

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> new GridDocxImporter().read(file));
        assertTrue(error.getMessage().contains("Réalisé [x – y]"));
        assertTrue(error.getMessage().contains("nom [minimum – maximum]"));
    }

    /** Vérifie qu'une grille sans en-têtes reconnus signale le format de colonnes attendu. */
    @Test void docxImportExplainsInvalidHeaders() throws Exception {
        Path file = temp.resolve("en-tetes-grille-invalides.docx");
        try (XWPFDocument document = new XWPFDocument()) {
            document.createTable(1, 1);
            try (var output = Files.newOutputStream(file)) {
                document.write(output);
            }
        }

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> new GridDocxImporter().read(file));
        assertTrue(error.getMessage().contains("En-têtes de grille invalides"));
        assertTrue(error.getMessage().contains("Critère"));
    }

    /** Vérifie qu'une exportation répète la même définition pour chaque critère lié. */
    @Test void exportsLinkedCriteriaWithSharedRubric() throws Exception {
        try (Database db = new Database(temp.resolve("linked-export.db"), TEST_KEY)) {
            long evaluationId = evaluation(db, temp, temp);
            long levelId = db.insert(
                    "INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                    evaluationId, "Réussi", 0, 10);
            long rootId = db.insert(
                    "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation,mode_points) "
                            + "VALUES(?,?,?,?,?,?)",
                    evaluationId, "", "Question 1", "Explication", 8, "INDICATEUR");
            long indicatorId = ((Number) db.query(
                    "SELECT id FROM indicateur WHERE critere_id=?", rootId).get(0).get("id")).longValue();
            db.execute("UPDATE indicateur SET ponderation=? WHERE id=?", 8, indicatorId);
            long seriesId = ((Number) db.query(
                    "SELECT id FROM serie_bloc WHERE indicateur_id=?", indicatorId).get(0).get("id")).longValue();
            db.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                    rootId, seriesId, levelId, "Explication complète");
            db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    rootId, "Justifier la réponse", 1);
            long linkedId = db.insert("INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation,"
                            + "mode_points,rubrique_id) SELECT evaluation_id,region,?,?,ponderation,"
                            + "mode_points,? FROM critere WHERE id=?",
                    "Question 2", "Explication", rootId, rootId);

            Map<String, Object> evaluation = db.query(
                    "SELECT * FROM evaluation WHERE id=?", evaluationId).get(0);
            Path file = new DocxExporter(db).exportEmptyGrid(evaluation, temp.resolve("linked-export.docx"));
            GridDocxImporter.Grid imported = new GridDocxImporter().read(file);
            assertEquals(List.of("Question 1", "Question 2"),
                    imported.criteria().stream().map(GridDocxImporter.Criterion::name).toList());
            assertEquals(List.of(rootId), db.query(
                    "SELECT rubrique_id FROM critere WHERE id=?", linkedId).stream()
                    .map(row -> ((Number) row.get("rubrique_id")).longValue()).toList());
            for (GridDocxImporter.Criterion criterion : imported.criteria()) {
                assertEquals(8, criterion.weight());
                assertEquals("CRITERE", criterion.pointsMode());
                assertEquals("Explication", criterion.indicators().get(0).text());
                assertEquals(8, criterion.indicators().get(0).weight());
                assertEquals("Explication complète",
                        criterion.indicators().get(0).series().get(0).blocksByLevel().get(0).get(0));
                assertEquals(List.of(new GridDocxImporter.Comment("Justifier la réponse", 1)),
                        criterion.comments());
            }
            long copyId = db.insert(
                    "INSERT INTO copie(evaluation_id,dossier,original,nom,prenom) VALUES(?,?,?,?,?)",
                    evaluationId, "copie", "copie", "Élève", "Test");
            db.insert("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                    copyId, "I:" + rootId + ":" + indicatorId, 3);
            db.insert("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                    copyId, "I:" + linkedId + ":" + indicatorId, 5);
            Map<String, Object> copy = db.query("SELECT * FROM copie WHERE id=?", copyId).get(0);
            Path gradedFile = new DocxExporter(db).export(evaluation, copy);
            try (XWPFDocument document = new XWPFDocument(Files.newInputStream(gradedFile))) {
                XWPFTable table = document.getTables().get(0);
                assertEquals(3, table.getRows().size());
                assertEquals("3 / 8", table.getRow(1).getCell(2).getText());
                assertEquals("5 / 8", table.getRow(2).getCell(2).getText());
            }
        }
    }

    /** Remplace le texte d'une cellule de tableau dans les tests DOCX. */
    private static void setCell(XWPFTableRow row, int column, String text) {
        row.getCell(column).setText(text);
    }

    /** Vérifie que chaque cellule, même fusionnée, contient un paragraphe Word. */
    private static void assertAllCellsContainParagraphs(XWPFTable table) {
        for (XWPFTableRow row : table.getRows()) {
            for (XWPFTableCell cell : row.getTableCells()) {
                assertFalse(cell.getParagraphs().isEmpty(), "Une cellule de tableau n'a aucun paragraphe.");
            }
        }
    }

    /** Marque la cellule comme début ou continuation de fusion verticale pour les tests. */
    private static void setVerticalMerge(XWPFTableCell cell, boolean first) {
        CTTcPr properties = cell.getCTTc().isSetTcPr()
                ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
        properties.addNewVMerge().setVal(first ? STMerge.RESTART : STMerge.CONTINUE);
    }

    /** Vérifie le marqueur de fusion verticale d'une cellule DOCX. */
    private static void assertMergedCell(XWPFTableCell cell, STMerge.Enum expected) {
        assertTrue(cell.getCTTc().getTcPr().isSetVMerge());
        assertEquals(expected, cell.getCTTc().getTcPr().getVMerge().getVal());
    }
}
