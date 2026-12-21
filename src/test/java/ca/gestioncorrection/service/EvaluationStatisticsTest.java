package ca.gestioncorrection.service;

import ca.gestioncorrection.persistence.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Vérifie les statistiques à partir d'une base temporaire chiffrée. */
class EvaluationStatisticsTest {
    @TempDir Path temp;

    @Test void averagesExcludeMissingAndPlagiarizedNotesAndRespectLinkedCriteria() throws Exception {
        try (Database db = new Database(temp.resolve("test.db"), "0123456789abcdef".repeat(4))) {
            long session = db.insert("INSERT INTO session(nom) VALUES(?)", "Session");
            long course = db.insert("INSERT INTO cours(session_id,nom) VALUES(?,?)", session, "Cours");
            long evaluation = db.insert("INSERT INTO evaluation(cours_id,nom) VALUES(?,?)", course, "Examen");
            long otherEvaluation = db.insert("INSERT INTO evaluation(cours_id,nom) VALUES(?,?)", course, "Autre");
            long emptyEvaluation = db.insert("INSERT INTO evaluation(cours_id,nom) VALUES(?,?)", course, "Vide");
            long direct = db.insert("INSERT INTO critere(evaluation_id,nom,indicateur,ponderation) VALUES(?,?,?,?)",
                    evaluation, "Expression", "", 10);
            long owner = db.insert("INSERT INTO critere(evaluation_id,nom,indicateur,ponderation,mode_points) "
                    + "VALUES(?,?,?,?,?)", evaluation, "Analyse", "", 10, "INDICATEUR");
            long linked = db.insert("INSERT INTO critere(evaluation_id,nom,indicateur,ponderation,mode_points,rubrique_id) "
                    + "VALUES(?,?,?,?,?,?)", evaluation, "Analyse liée", "", 10, "INDICATEUR", owner);
            long indicator = ((Number) db.query("SELECT id FROM indicateur WHERE critere_id=?", owner)
                    .get(0).get("id")).longValue();
            db.execute("UPDATE indicateur SET texte=?,ponderation=? WHERE id=?", "Précision", 6, indicator);
            db.insert("INSERT INTO indicateur(critere_id,texte,ponderation,ordre) VALUES(?,?,?,?)",
                    owner, "Clarté", 4, 1);
            long first = copy(db, evaluation, "a", false);
            long second = copy(db, evaluation, "b", false);
            long plagiarized = copy(db, evaluation, "c", true);
            long other = copy(db, otherEvaluation, "d", false);
            note(db, first, "C:" + direct, 0);
            note(db, second, "C:" + direct, 8);
            note(db, plagiarized, "C:" + direct, 10);
            note(db, other, "C:" + direct, 10);
            note(db, first, "I:" + owner + ":" + indicator, 2);
            note(db, second, "I:" + owner + ":" + indicator, 4);
            note(db, first, "I:" + linked + ":" + indicator, 5);

            EvaluationStatistics.Result result = new EvaluationStatistics(db).load(evaluation);
            assertEquals(3, result.groupSize());
            assertEquals(5, result.averages().size(), result.averages().toString());
            EvaluationStatistics.Average directAverage = average(result, "Expression", "");
            assertEquals(4.0, directAverage.average());
            assertEquals(2, directAverage.count());
            assertEquals(10.0, directAverage.maximum());
            assertEquals(3.0, average(result, "Analyse", "Précision").average());
            assertEquals(5.0, average(result, "Analyse liée", "Précision").average());
            assertNull(average(result, "Analyse", "Clarté").average());
            assertEquals(0, average(result, "Analyse", "Clarté").count());
            assertTrue(result.comments().isEmpty());
            EvaluationStatistics.Result empty = new EvaluationStatistics(db).load(otherEvaluation);
            assertEquals(1, empty.groupSize());
            assertTrue(empty.averages().isEmpty());
            assertTrue(empty.comments().isEmpty());
            EvaluationStatistics.Result noCopies = new EvaluationStatistics(db).load(emptyEvaluation);
            assertEquals(0, noCopies.groupSize());
            assertTrue(noCopies.averages().isEmpty());
            assertTrue(noCopies.comments().isEmpty());
        }
    }

    @Test void commentsExceedStrictThresholdPerCriterionAndCountCopiesOnlyOnce() throws Exception {
        try (Database db = new Database(temp.resolve("comments.db"), "0123456789abcdef".repeat(4))) {
            long session = db.insert("INSERT INTO session(nom) VALUES(?)", "Session");
            long course = db.insert("INSERT INTO cours(session_id,nom) VALUES(?,?)", session, "Cours");
            long evaluation = db.insert("INSERT INTO evaluation(cours_id,nom) VALUES(?,?)", course, "Examen");
            long firstCriterion = db.insert("INSERT INTO critere(evaluation_id,nom,indicateur,ponderation) VALUES(?,?,?,?)",
                    evaluation, "Premier", "", 10);
            long secondCriterion = db.insert("INSERT INTO critere(evaluation_id,nom,indicateur,ponderation) VALUES(?,?,?,?)",
                    evaluation, "Second", "", 10);
            long frequent = db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    firstCriterion, "À revoir", 1);
            long duplicate = db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    firstCriterion, "À revoir", 2);
            long threshold = db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    firstCriterion, "Exactement vingt", 1);
            long otherCriterion = db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                    secondCriterion, "À revoir", 1);
            long[] copies = new long[5];
            for (int i = 0; i < copies.length; i++) copies[i] = copy(db, evaluation, "c" + i, i == 1);
            choose(db, copies[0], firstCriterion, frequent);
            choose(db, copies[0], firstCriterion, duplicate);
            choose(db, copies[1], firstCriterion, frequent);
            choose(db, copies[0], firstCriterion, threshold);
            choose(db, copies[0], secondCriterion, otherCriterion);
            db.execute("UPDATE commentaire SET masque=1 WHERE id=?", frequent);
            EvaluationStatistics.Result result = new EvaluationStatistics(db).load(evaluation);
            assertEquals(5, result.groupSize());
            assertEquals(1, result.comments().size());
            EvaluationStatistics.Comment comment = result.comments().get(0);
            assertEquals("Premier", comment.criterion());
            assertEquals("À revoir", comment.text());
            assertEquals(2, comment.count());
            assertEquals(5, comment.groupSize());
        }
    }

    /** Crée une copie avec son état de plagiat dans l'évaluation demandée. */
    private static long copy(Database db, long evaluation, String name, boolean plagiarized) throws Exception {
        return db.insert("INSERT INTO copie(evaluation_id,dossier,original,plagiat) VALUES(?,?,?,?)",
                evaluation, name, name, plagiarized ? 1 : 0);
    }

    /** Enregistre une note associée à une cible de critère ou d'indicateur. */
    private static void note(Database db, long copy, String target, double points) throws Exception {
        db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)", copy, target, points);
    }

    /** Sélectionne un commentaire pour une occurrence de critère et une copie. */
    private static void choose(Database db, long copy, long criterion, long comment) throws Exception {
        db.execute("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                copy, criterion, comment);
    }

    /** Recherche une ligne de moyenne par ses libellés. */
    private static EvaluationStatistics.Average average(EvaluationStatistics.Result result,
                                                         String criterion, String indicator) {
        return result.averages().stream().filter(row -> row.criterion().equals(criterion)
                && row.indicator().equals(indicator)).findFirst().orElseThrow();
    }
}
