package ca.gestioncorrection.persistence;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.sqlite.mc.SQLiteMCChacha20Config;

/**
 * Gère la connexion SQLite, le schéma local et les requêtes paramétrées.
 * Les transactions explicites doivent toujours se terminer par {@link #endTransaction()}.
 *
 * @author AI
 */
public final class Database implements AutoCloseable {
    /** Connexion SQLite utilisée pour les requêtes et migrations. */
    private final Connection connection;

    /**
     * Ouvre la base, crée son dossier parent et initialise le schéma si nécessaire.
     * @param file chemin du fichier SQLite
     * @param key clé de chiffrement hexadécimale de 256 bits
     * @throws Exception si la création du dossier ou l'ouverture de la base échoue
     */
    public Database(Path file, String key) throws Exception {
        EncryptedDatabase.validateKey(key);
        Files.createDirectories(file.toAbsolutePath().getParent());
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath(),
                SQLiteMCChacha20Config.getDefault().withKey("raw:" + key).build().toProperties());
        try (Statement s = connection.createStatement()) {
            try (ResultSet version = s.executeQuery("SELECT sqlite3mc_version()")) {
                if (!version.next()) throw new SQLException("Le pilote SQLite ne prend pas en charge le chiffrement.");
            }
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("PRAGMA busy_timeout=5000");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS session (id INTEGER PRIMARY KEY, nom TEXT NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS cours (id INTEGER PRIMARY KEY, session_id INTEGER NOT NULL REFERENCES session(id), nom TEXT NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS evaluation (id INTEGER PRIMARY KEY, cours_id INTEGER NOT NULL REFERENCES cours(id), nom TEXT NOT NULL, copies TEXT NOT NULL DEFAULT '', exports TEXT NOT NULL DEFAULT '')");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS application_state (id INTEGER PRIMARY KEY CHECK(id=1), last_evaluation_id INTEGER NOT NULL REFERENCES evaluation(id))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS grille_lock (evaluation_id INTEGER PRIMARY KEY REFERENCES evaluation(id), locked INTEGER NOT NULL DEFAULT 0 CHECK(locked IN (0,1)))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS copie (id INTEGER PRIMARY KEY, evaluation_id INTEGER NOT NULL REFERENCES evaluation(id), dossier TEXT NOT NULL, original TEXT NOT NULL, nom TEXT NOT NULL DEFAULT '', prenom TEXT NOT NULL DEFAULT '', da TEXT NOT NULL DEFAULT '', association_type TEXT NOT NULL DEFAULT 'PERSONNE' CHECK(association_type IN ('PERSONNE','EQUIPE')), anonyme INTEGER NOT NULL DEFAULT 0, plagiat INTEGER NOT NULL DEFAULT 0 CHECK(plagiat IN (0,1)), UNIQUE(evaluation_id,dossier), UNIQUE(evaluation_id,original))");
            migrateStudentNumber();
            migratePlagiarismFlag();
            ensureColumn("copie", "association_type",
                    "TEXT NOT NULL DEFAULT 'PERSONNE' CHECK(association_type IN ('PERSONNE','EQUIPE'))");
            s.executeUpdate("CREATE UNIQUE INDEX IF NOT EXISTS copie_anonyme_dossier_unique ON copie(dossier) WHERE anonyme=1");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS copie_fichier_anonyme (copie_id INTEGER NOT NULL REFERENCES copie(id) ON DELETE CASCADE, chemin_original TEXT NOT NULL, chemin_anonyme TEXT NOT NULL, PRIMARY KEY(copie_id,chemin_original), UNIQUE(copie_id,chemin_anonyme))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS niveau (id INTEGER PRIMARY KEY, evaluation_id INTEGER NOT NULL REFERENCES evaluation(id), nom TEXT NOT NULL, minimum REAL, maximum REAL)");
            migrateOptionalLevelRanges();
            s.executeUpdate("CREATE TABLE IF NOT EXISTS critere (id INTEGER PRIMARY KEY, evaluation_id INTEGER NOT NULL REFERENCES evaluation(id), region TEXT NOT NULL DEFAULT '', nom TEXT NOT NULL, indicateur TEXT NOT NULL, ponderation REAL NOT NULL, mode_points TEXT NOT NULL DEFAULT 'CRITERE', rubrique_id INTEGER REFERENCES critere(id))");
            ensureColumn("critere", "mode_points", "TEXT NOT NULL DEFAULT 'CRITERE'");
            ensureColumn("critere", "rubrique_id", "INTEGER REFERENCES critere(id)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS indicateur (id INTEGER PRIMARY KEY, critere_id INTEGER NOT NULL REFERENCES critere(id), texte TEXT NOT NULL, ordre INTEGER NOT NULL DEFAULT 0, ponderation REAL)");
            ensureColumn("indicateur", "ponderation", "REAL");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS serie_bloc (id INTEGER PRIMARY KEY, indicateur_id INTEGER NOT NULL REFERENCES indicateur(id), nom TEXT NOT NULL, ordre INTEGER NOT NULL DEFAULT 0)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS bloc (id INTEGER PRIMARY KEY, critere_id INTEGER NOT NULL REFERENCES critere(id), serie_id INTEGER REFERENCES serie_bloc(id), niveau_id INTEGER NOT NULL REFERENCES niveau(id), texte TEXT NOT NULL)");
            ensureColumn("bloc", "serie_id", "INTEGER REFERENCES serie_bloc(id)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS choix (copie_id INTEGER NOT NULL REFERENCES copie(id), critere_id INTEGER NOT NULL REFERENCES critere(id), bloc_id INTEGER NOT NULL REFERENCES bloc(id), PRIMARY KEY(copie_id,critere_id,bloc_id))");
            migrateChoicesToMultipleSelection();
            ensureColumn("choix", "serie_id", "INTEGER REFERENCES serie_bloc(id)");
            migrateIndicatorSeries();
            s.executeUpdate("CREATE TABLE IF NOT EXISTS commentaire (id INTEGER PRIMARY KEY, critere_id INTEGER NOT NULL REFERENCES critere(id), indicateur_id INTEGER REFERENCES indicateur(id), texte TEXT NOT NULL, perte REAL NOT NULL, masque INTEGER NOT NULL DEFAULT 0 CHECK(masque IN (0,1)))");
            migrateCommentsToCriteria();
            ensureColumn("commentaire", "masque", "INTEGER NOT NULL DEFAULT 0 CHECK(masque IN (0,1))");
            ensureColumn("commentaire", "indicateur_id", "INTEGER REFERENCES indicateur(id)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS commentaire_choisi (copie_id INTEGER NOT NULL REFERENCES copie(id), critere_id INTEGER NOT NULL REFERENCES critere(id), commentaire_id INTEGER NOT NULL REFERENCES commentaire(id), perte_override REAL, PRIMARY KEY(copie_id,critere_id,commentaire_id))");
            migrateCommentChoicesToCriteria();
            s.executeUpdate("CREATE TABLE IF NOT EXISTS note (copie_id INTEGER NOT NULL REFERENCES copie(id), cible TEXT NOT NULL, points REAL NOT NULL, PRIMARY KEY(copie_id,cible))");
            migrateIndicatorNotesToCriteria();
            s.executeUpdate("CREATE TABLE IF NOT EXISTS deduction (id INTEGER PRIMARY KEY, evaluation_id INTEGER NOT NULL REFERENCES evaluation(id), texte TEXT NOT NULL, perte REAL NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS deduction_choisie (copie_id INTEGER NOT NULL REFERENCES copie(id), deduction_id INTEGER NOT NULL REFERENCES deduction(id), perte_override REAL, PRIMARY KEY(copie_id,deduction_id))");
            migrateLegacyDeductions();
        } catch (SQLException e) {
            try {
                connection.close();
            } catch (SQLException closeFailure) {
                e.addSuppressed(closeFailure);
            }
            throw e;
        }
    }

    /**
     * Convertit les déductions numériques existantes en commentaires de déduction sélectionnés.
     * @throws SQLException si la lecture ou la migration des déductions échoue
     */
    private void migrateLegacyDeductions() throws SQLException {
        List<Map<String, Object>> legacy = query(
                "SELECT n.copie_id,c.evaluation_id,n.points FROM note n "
                        + "JOIN copie c ON c.id=n.copie_id WHERE n.cible='D:'");
        if (legacy.isEmpty()) return;

        beginTransaction();
        try {
            for (Map<String, Object> row : legacy) {
                long evaluationId = ((Number) row.get("evaluation_id")).longValue();
                long copyId = ((Number) row.get("copie_id")).longValue();
                List<Map<String, Object>> templates = query(
                        "SELECT id FROM deduction WHERE evaluation_id=? AND texte=? ORDER BY id LIMIT 1",
                        evaluationId, "Déduction antérieure");
                long deductionId = templates.isEmpty()
                        ? insert("INSERT INTO deduction(evaluation_id,texte,perte) VALUES(?,?,?)",
                                evaluationId, "Déduction antérieure", 0)
                        : ((Number) templates.get(0).get("id")).longValue();
                double loss = Math.abs(((Number) row.get("points")).doubleValue());
                execute("INSERT OR REPLACE INTO deduction_choisie(copie_id,deduction_id,perte_override) VALUES(?,?,?)",
                        copyId, deductionId, loss);
            }
            execute("DELETE FROM note WHERE cible='D:'");
            commit();
        } catch (SQLException exception) {
            try {
                rollback();
            } catch (SQLException rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        } finally {
            endTransaction();
        }
    }

    /**
     * Ajoute le numéro de DA aux bases de copies créées avant sa prise en charge.
     * @throws SQLException si la modification du schéma échoue
     */
    private void migrateStudentNumber() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet columns = statement.executeQuery("PRAGMA table_info(copie)")) {
            while (columns.next()) {
                if ("da".equals(columns.getString("name"))) return;
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE copie ADD COLUMN da TEXT NOT NULL DEFAULT ''");
        }
    }

    /**
     * Ajoute le signalement de plagiat sans modifier les corrections existantes.
     * @throws SQLException si la modification du schéma échoue
     */
    private void migratePlagiarismFlag() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet columns = statement.executeQuery("PRAGMA table_info(copie)")) {
            while (columns.next()) {
                if ("plagiat".equals(columns.getString("name"))) return;
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE copie ADD COLUMN plagiat INTEGER NOT NULL DEFAULT 0 "
                    + "CHECK(plagiat IN (0,1))");
        }
    }

    /**
     * Rend facultatives les plages des niveaux qualitatifs sans perdre les anciennes valeurs.
     * @throws SQLException si la migration des niveaux échoue
     */
    private void migrateOptionalLevelRanges() throws SQLException {
        boolean requiresMigration = false;
        try (Statement statement = connection.createStatement();
             ResultSet columns = statement.executeQuery("PRAGMA table_info(niveau)")) {
            while (columns.next()) {
                String name = columns.getString("name");
                if (("minimum".equals(name) || "maximum".equals(name))
                        && columns.getInt("notnull") != 0) {
                    requiresMigration = true;
                }
            }
        }
        if (!requiresMigration) return;

        boolean foreignKeysEnabled;
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("PRAGMA foreign_keys")) {
            foreignKeysEnabled = result.next() && result.getInt(1) != 0;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys=OFF");
        }
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE niveau_optional_ranges_migration ("
                    + "id INTEGER PRIMARY KEY, evaluation_id INTEGER NOT NULL REFERENCES evaluation(id), "
                    + "nom TEXT NOT NULL, minimum REAL, maximum REAL)");
            statement.executeUpdate("INSERT INTO niveau_optional_ranges_migration"
                    + "(id,evaluation_id,nom,minimum,maximum) "
                    + "SELECT id,evaluation_id,nom,minimum,maximum FROM niveau");
            statement.executeUpdate("DROP TABLE niveau");
            statement.executeUpdate("ALTER TABLE niveau_optional_ranges_migration RENAME TO niveau");
            connection.commit();
        } catch (SQLException exception) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        } finally {
            connection.setAutoCommit(autoCommit);
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA foreign_keys=" + (foreignKeysEnabled ? "ON" : "OFF"));
            }
        }
    }

    /**
     * Migre l'ancienne clé unique par critère en clé autorisant plusieurs blocs choisis.
     * @throws SQLException si la migration des choix échoue
     */
    private void migrateChoicesToMultipleSelection() throws SQLException {
        Map<String, Integer> primaryKeys = new LinkedHashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet columns = statement.executeQuery("PRAGMA table_info(choix)")) {
            while (columns.next()) {
                int position = columns.getInt("pk");
                if (position > 0) primaryKeys.put(columns.getString("name"), position);
            }
        }

        if (primaryKeys.size() == 3 && Integer.valueOf(1).equals(primaryKeys.get("copie_id"))
                && Integer.valueOf(2).equals(primaryKeys.get("critere_id"))
                && Integer.valueOf(3).equals(primaryKeys.get("bloc_id"))) return;

        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE choix_multiple_migration (copie_id INTEGER NOT NULL REFERENCES copie(id), "
                    + "critere_id INTEGER NOT NULL REFERENCES critere(id), bloc_id INTEGER NOT NULL REFERENCES bloc(id), "
                    + "PRIMARY KEY(copie_id,critere_id,bloc_id))");
            statement.executeUpdate("INSERT OR IGNORE INTO choix_multiple_migration(copie_id,critere_id,bloc_id) "
                    + "SELECT copie_id,critere_id,bloc_id FROM choix");
            statement.executeUpdate("DROP TABLE choix");
            statement.executeUpdate("ALTER TABLE choix_multiple_migration RENAME TO choix");
            connection.commit();
        } catch (SQLException exception) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        } finally {
            connection.setAutoCommit(autoCommit);
        }
    }

    /**
     * Ajoute les indicateurs et séries implicites aux grilles et choix existants.
     * @throws SQLException si la migration des grilles ou des choix échoue
     */
    private void migrateIndicatorSeries() throws SQLException {
        List<Map<String, Object>> criteria = query("SELECT id,indicateur FROM critere ORDER BY id");
        for (Map<String, Object> criterion : criteria) {
            long criterionId = ((Number) criterion.get("id")).longValue();
            List<Map<String, Object>> indicators = query(
                    "SELECT id FROM indicateur WHERE critere_id=? ORDER BY ordre,id", criterionId);
            if (indicators.isEmpty()) {
                long indicatorId = insert("INSERT INTO indicateur(critere_id,texte,ordre) VALUES(?,?,?)",
                        criterionId, Objects.toString(criterion.get("indicateur"), ""), 1);
                insert("INSERT INTO serie_bloc(indicateur_id,nom,ordre) VALUES(?,?,?)",
                        indicatorId, "Série 1", 1);
                continue;
            }
            for (Map<String, Object> indicator : indicators) {
                long indicatorId = ((Number) indicator.get("id")).longValue();
                if (query("SELECT id FROM serie_bloc WHERE indicateur_id=? LIMIT 1", indicatorId).isEmpty()) {
                    insert("INSERT INTO serie_bloc(indicateur_id,nom,ordre) VALUES(?,?,?)",
                            indicatorId, "Série 1", 1);
                }
            }
        }
        execute("UPDATE bloc SET serie_id=(SELECT sb.id FROM serie_bloc sb "
                + "JOIN indicateur i ON i.id=sb.indicateur_id WHERE i.critere_id=bloc.critere_id "
                + "ORDER BY i.ordre,i.id,sb.ordre,sb.id LIMIT 1) WHERE serie_id IS NULL");
        execute("UPDATE choix SET serie_id=(SELECT b.serie_id FROM bloc b WHERE b.id=choix.bloc_id) "
                + "WHERE serie_id IS NULL");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS bloc_serie_niveau_idx ON bloc(serie_id,niveau_id,id)");
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS choix_copie_serie_idx ON choix(copie_id,serie_id)");
            statement.executeUpdate("DROP TRIGGER IF EXISTS critere_default_indicator");
            statement.executeUpdate("CREATE TRIGGER critere_default_indicator "
                    + "AFTER INSERT ON critere WHEN NEW.rubrique_id IS NULL BEGIN "
                    + "INSERT INTO indicateur(critere_id,texte,ordre) VALUES(NEW.id,NEW.indicateur,1); END");
            statement.executeUpdate("CREATE TRIGGER IF NOT EXISTS indicateur_default_series "
                    + "AFTER INSERT ON indicateur BEGIN "
                    + "INSERT INTO serie_bloc(indicateur_id,nom,ordre) VALUES(NEW.id,'Série 1',1); END");
            statement.executeUpdate("CREATE TRIGGER IF NOT EXISTS bloc_default_series "
                    + "AFTER INSERT ON bloc WHEN NEW.serie_id IS NULL BEGIN "
                    + "UPDATE bloc SET serie_id=(SELECT sb.id FROM serie_bloc sb "
                    + "JOIN indicateur i ON i.id=sb.indicateur_id WHERE i.critere_id=NEW.critere_id "
                    + "ORDER BY i.ordre,i.id,sb.ordre,sb.id LIMIT 1) WHERE id=NEW.id; END");
            statement.executeUpdate("CREATE TRIGGER IF NOT EXISTS choix_default_series "
                    + "AFTER INSERT ON choix WHEN NEW.serie_id IS NULL BEGIN "
                    + "UPDATE choix SET serie_id=(SELECT b.serie_id FROM bloc b WHERE b.id=NEW.bloc_id) "
                    + "WHERE copie_id=NEW.copie_id AND critere_id=NEW.critere_id AND bloc_id=NEW.bloc_id; END");
        }
    }

    /**
     * Migre les sélections de commentaires pour les distinguer entre critères liés.
     * @throws SQLException si la migration des sélections échoue
     */
    private void migrateCommentChoicesToCriteria() throws SQLException {
        Map<String, Integer> columns = new LinkedHashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("PRAGMA table_info(commentaire_choisi)")) {
            while (result.next()) {
                columns.put(result.getString("name"), result.getInt("pk"));
            }
        }
        if (columns.size() == 4 && Integer.valueOf(1).equals(columns.get("copie_id"))
                && Integer.valueOf(2).equals(columns.get("critere_id"))
                && Integer.valueOf(3).equals(columns.get("commentaire_id"))) return;

        String criterionId = columns.containsKey("critere_id") ? "cc.critere_id" : "c.critere_id";
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE commentaire_choisi_link_migration ("
                    + "copie_id INTEGER NOT NULL REFERENCES copie(id), "
                    + "critere_id INTEGER NOT NULL REFERENCES critere(id), "
                    + "commentaire_id INTEGER NOT NULL REFERENCES commentaire(id), "
                    + "perte_override REAL, PRIMARY KEY(copie_id,critere_id,commentaire_id))");
            statement.executeUpdate("INSERT OR IGNORE INTO commentaire_choisi_link_migration"
                    + "(copie_id,critere_id,commentaire_id,perte_override) "
                    + "SELECT cc.copie_id," + criterionId + ",cc.commentaire_id,cc.perte_override "
                    + "FROM commentaire_choisi cc JOIN commentaire c ON c.id=cc.commentaire_id");
            statement.executeUpdate("DROP TABLE commentaire_choisi");
            statement.executeUpdate("ALTER TABLE commentaire_choisi_link_migration RENAME TO commentaire_choisi");
            connection.commit();
        } catch (SQLException exception) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        } finally {
            connection.setAutoCommit(autoCommit);
        }
    }

    /**
     * Convertit les anciennes notes d'indicateur en clés distinctes par critère.
     * @throws SQLException si la migration des notes échoue
     */
    private void migrateIndicatorNotesToCriteria() throws SQLException {
        execute("UPDATE note SET cible='I:'||(SELECT i.critere_id||':'||i.id FROM indicateur i "
                        + "WHERE i.id=CAST(substr(note.cible,3) AS INTEGER)) "
                        + "WHERE cible LIKE 'I:%' AND instr(substr(cible,3),':')=0 "
                        + "AND EXISTS (SELECT 1 FROM indicateur i "
                        + "WHERE i.id=CAST(substr(note.cible,3) AS INTEGER))");
    }

    /**
     * Ajoute une colonne si la base existante ne la possède pas encore.
     * @param table nom de la table à modifier
     * @param column nom de la colonne à ajouter
     * @param definition définition SQL de la colonne
     * @throws SQLException si l'inspection ou la modification de la table échoue
     */
    private void ensureColumn(String table, String column, String definition) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet columns = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (columns.next()) {
                if (column.equals(columns.getString("name"))) return;
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
    }

    /**
     * Migre les commentaires hérités des blocs vers leur critère sans perdre leurs choix par copie.
     * @throws SQLException si la migration des commentaires ou de leurs choix échoue
     */
    private void migrateCommentsToCriteria() throws SQLException {
        Map<String, Integer> columns = new LinkedHashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("PRAGMA table_info(commentaire)")) {
            while (result.next()) columns.put(result.getString("name"), result.getInt("cid"));
        }
        if (columns.containsKey("critere_id")) return;
        if (!columns.containsKey("bloc_id")) {
            throw new SQLException("Le schéma de la table commentaire n'est pas reconnu.");
        }

        boolean autoCommit = connection.getAutoCommit();
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys=OFF");
        }
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE commentaire_criterion_migration (id INTEGER PRIMARY KEY, "
                    + "critere_id INTEGER NOT NULL REFERENCES critere(id), texte TEXT NOT NULL, perte REAL NOT NULL)");
            statement.executeUpdate("INSERT INTO commentaire_criterion_migration(id,critere_id,texte,perte) "
                    + "SELECT c.id,b.critere_id,c.texte,c.perte FROM commentaire c "
                    + "JOIN bloc b ON b.id=c.bloc_id");
            statement.executeUpdate("DROP TABLE commentaire");
            statement.executeUpdate("ALTER TABLE commentaire_criterion_migration RENAME TO commentaire");
            connection.commit();
        } catch (SQLException exception) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        } finally {
            connection.setAutoCommit(autoCommit);
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA foreign_keys=ON");
            }
        }
    }

    /**
     * Exécute une requête de modification paramétrée.
     * @param sql instruction SQL contenant éventuellement des marqueurs {@code ?}
     * @param args valeurs associées aux marqueurs, dans l'ordre
     * @return nombre de lignes modifiées
     * @throws SQLException si l'instruction échoue
     */
    public int execute(String sql, Object... args) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement(sql)) {
            bind(p, args);
            return p.executeUpdate();
        }
    }

    /**
     * Insère une ligne et retourne son identifiant généré.
     * @param sql instruction SQL d'insertion paramétrée
     * @param args valeurs associées aux marqueurs, dans l'ordre
     * @return identifiant généré
     * @throws SQLException si l'insertion échoue ou ne retourne pas d'identifiant
     */
    public long insert(String sql, Object... args) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(p, args);
            p.executeUpdate();
            try (ResultSet keys = p.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Identifiant non retourné par la base de données.");
                return keys.getLong(1);
            }
        }
    }

    /**
     * Exécute une requête et indexe chaque résultat par nom de colonne ou alias.
     * @param sql requête SQL paramétrée
     * @param args valeurs associées aux marqueurs, dans l'ordre
     * @return lignes obtenues dans l'ordre renvoyé par SQLite
     * @throws SQLException si la requête échoue
     */
    public List<Map<String, Object>> query(String sql, Object... args) throws SQLException {
        try (PreparedStatement p = connection.prepareStatement(sql)) {
            bind(p, args);
            try (ResultSet r = p.executeQuery()) {
                List<Map<String, Object>> rows = new ArrayList<>();
                ResultSetMetaData meta = r.getMetaData();
                while (r.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= meta.getColumnCount(); i++) row.put(meta.getColumnLabel(i), r.getObject(i));
                    rows.add(row);
                }
                return rows;
            }
        }
    }

    /**
     * Associe les paramètres aux marqueurs JDBC, dont les indices commencent à un.
     * @param p requête préparée à renseigner
     * @param args valeurs à affecter dans l'ordre des marqueurs
     * @throws SQLException si l'affectation d'un paramètre échoue
     */
    private static void bind(PreparedStatement p, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
    }

    /**
     * Désactive l'auto-validation pour commencer une transaction.
     * @throws SQLException si la connexion échoue
     */
    public void beginTransaction() throws SQLException { connection.setAutoCommit(false); }
    /**
     * Valide les modifications de la transaction courante.
     * @throws SQLException si la validation échoue
     */
    public void commit() throws SQLException { connection.commit(); }
    /**
     * Annule les modifications de la transaction courante.
     * @throws SQLException si l'annulation échoue
     */
    public void rollback() throws SQLException { connection.rollback(); }
    /**
     * Rétablit l'auto-validation après une validation ou une annulation.
     * @throws SQLException si la connexion échoue
     */
    public void endTransaction() throws SQLException { connection.setAutoCommit(true); }

    /**
     * Crée ou modifie un niveau borné et sans chevauchement; conservée pour les appels numériques existants.
     * @param evaluation identifiant de l'évaluation
     * @param id identifiant du niveau à modifier, ou {@code null} pour une création
     * @param name nom du niveau
     * @param min borne inférieure incluse
     * @param max borne supérieure incluse
     * @throws IllegalArgumentException si les bornes sont invalides ou chevauchent un autre niveau
     * @throws SQLException si la lecture ou l'écriture échoue
     */
    public void saveLevel(long evaluation, Long id, String name, double min, double max) throws SQLException {
        saveLevel(evaluation, id, name, Double.valueOf(min), Double.valueOf(max));
    }

    /**
     * Crée ou modifie un niveau avec une plage inclusive facultative.
     * @param evaluation identifiant de l'évaluation
     * @param id identifiant du niveau à modifier, ou {@code null} pour une création
     * @param name nom du niveau
     * @param min borne inférieure incluse, ou {@code null} pour un niveau qualitatif
     * @param max borne supérieure incluse, ou {@code null} pour un niveau qualitatif
     * @throws IllegalArgumentException si les bornes sont invalides ou chevauchent un autre niveau
     * @throws SQLException si la lecture ou l'écriture échoue
     */
    public void saveLevel(long evaluation, Long id, String name, Double min, Double max) throws SQLException {
        if ((min == null) != (max == null)) {
            throw new IllegalArgumentException("Saisissez les deux bornes du niveau, ou laissez-les toutes deux vides.");
        }
        if (min != null && (!Double.isFinite(min) || !Double.isFinite(max) || min > max)) {
            throw new IllegalArgumentException("La plage doit contenir deux nombres finis, avec un minimum inférieur ou égal au maximum.");
        }
        if (min != null && !query(
                "SELECT id FROM niveau WHERE evaluation_id=? AND id<>? AND minimum<=? AND maximum>=?",
                evaluation, id == null ? -1 : id, max, min).isEmpty()) {
            throw new IllegalArgumentException("Les plages des niveaux ne doivent pas se chevaucher, même à leurs bornes.");
        }
        if (id == null) insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)", evaluation, name, min, max);
        else execute("UPDATE niveau SET nom=?,minimum=?,maximum=? WHERE id=? AND evaluation_id=?", name, min, max, id, evaluation);
    }

    /**
     * Ferme la connexion à la base.
     * @throws SQLException si la fermeture échoue
     */
    @Override public void close() throws SQLException { connection.close(); }
}
