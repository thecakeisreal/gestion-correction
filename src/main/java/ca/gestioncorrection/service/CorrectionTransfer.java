package ca.gestioncorrection.service;

import ca.gestioncorrection.persistence.Database;
import java.sql.SQLException;

/**
 * Transfère atomiquement les données de correction entre deux copies d'une même évaluation.
 *
 * @author AI
 */
public final class CorrectionTransfer {
    /** Base contenant les copies et leurs corrections. */
    private final Database db;

    /**
     * Initialise le transfert sur la base partagée.
     * @param db base contenant les corrections
     */
    public CorrectionTransfer(Database db) {
        this.db = db;
    }

    /**
     * Détecte toute donnée de correction, même si la copie n'est pas entièrement corrigée.
     * @param copy identifiant de la copie
     * @return {@code true} si une note ou une sélection existe
     * @throws SQLException si la lecture échoue
     */
    public boolean hasCorrection(long copy) throws SQLException {
        return !db.query("SELECT 1 FROM note WHERE copie_id=? UNION ALL "
                + "SELECT 1 FROM choix WHERE copie_id=? UNION ALL "
                + "SELECT 1 FROM commentaire_choisi WHERE copie_id=? UNION ALL "
                + "SELECT 1 FROM deduction_choisie WHERE copie_id=? LIMIT 1",
                copy, copy, copy, copy).isEmpty();
    }

    /**
     * Remplace la correction de destination et efface éventuellement celle de départ.
     * Le signalement de plagiat et les modèles partagés restent propres à leurs copies ou à la grille.
     * @param source identifiant de la copie de départ
     * @param destination identifiant de la copie destinataire
     * @param resetSource indique si la correction de départ doit être effacée
     * @param replaceDestination indique si le remplacement d'une correction existante est confirmé
     * @throws SQLException si la transaction échoue
     * @throws IllegalArgumentException si les copies sont identiques ou d'évaluations différentes
     * @throws IllegalStateException si la destination possède une correction sans confirmation
     */
    public void transfer(long source, long destination, boolean resetSource, boolean replaceDestination)
            throws SQLException {
        if (source == destination) throw new IllegalArgumentException("Choisissez une autre copie.");
        db.beginTransaction();
        try {
            if (db.query("SELECT 1 FROM copie a JOIN copie b ON a.evaluation_id=b.evaluation_id "
                    + "WHERE a.id=? AND b.id=?", source, destination).isEmpty()) {
                throw new IllegalArgumentException("Les copies doivent appartenir à la même évaluation.");
            }
            if (!replaceDestination && hasCorrection(destination)) {
                throw new IllegalStateException("La copie destinataire contient déjà une correction.");
            }
            clear(destination);
            db.execute("INSERT INTO note(copie_id,cible,points) SELECT ?,cible,points FROM note WHERE copie_id=?",
                    destination, source);
            db.execute("INSERT INTO choix(copie_id,critere_id,bloc_id,serie_id) "
                    + "SELECT ?,critere_id,bloc_id,serie_id FROM choix WHERE copie_id=?", destination, source);
            db.execute("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id,perte_override) "
                    + "SELECT ?,critere_id,commentaire_id,perte_override FROM commentaire_choisi WHERE copie_id=?",
                    destination, source);
            db.execute("INSERT INTO deduction_choisie(copie_id,deduction_id,perte_override) "
                    + "SELECT ?,deduction_id,perte_override FROM deduction_choisie WHERE copie_id=?",
                    destination, source);
            if (resetSource) clear(source);
            db.commit();
        } catch (SQLException | RuntimeException exception) {
            try {
                db.rollback();
            } catch (SQLException rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Efface uniquement les données de correction propres à une copie.
     * @param copy identifiant de la copie à réinitialiser
     * @throws SQLException si la suppression échoue
     */
    private void clear(long copy) throws SQLException {
        db.execute("DELETE FROM note WHERE copie_id=?", copy);
        db.execute("DELETE FROM choix WHERE copie_id=?", copy);
        db.execute("DELETE FROM commentaire_choisi WHERE copie_id=?", copy);
        db.execute("DELETE FROM deduction_choisie WHERE copie_id=?", copy);
    }
}
