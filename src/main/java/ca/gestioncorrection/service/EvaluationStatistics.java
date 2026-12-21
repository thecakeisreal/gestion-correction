package ca.gestioncorrection.service;

import ca.gestioncorrection.persistence.Database;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Calcule les statistiques de l'évaluation sans modifier les corrections.
 *
 * @author AI
 */
public final class EvaluationStatistics {
    /**
     * Moyenne des notes saisies pour un critère ou un indicateur.
     * @param criterion nom du critère, avec sa région le cas échéant
     * @param indicator nom de l'indicateur, ou chaîne vide en mode critère
     * @param average moyenne des notes saisies, ou {@code null} en leur absence
     * @param maximum pondération maximale, ou {@code null} si elle n'est pas définie
     * @param count nombre de notes incluses
     * @author AI
     */
    public record Average(String criterion, String indicator, Double average, Double maximum, long count) {}

    /**
     * Commentaire regroupé par critère et texte, avec son nombre de copies distinctes.
     * @param criterion nom du critère, avec sa région le cas échéant
     * @param text texte du commentaire
     * @param count nombre de copies distinctes utilisant ce texte
     * @param groupSize nombre total de copies de l'évaluation
     * @author AI
     */
    public record Comment(String criterion, String text, long count, long groupSize) {}

    /**
     * Résultat pour une évaluation, y compris les éléments sans note saisie.
     * @param groupSize nombre total de copies
     * @param averages moyennes par critère ou indicateur
     * @param comments commentaires dépassant le seuil de fréquence
     * @author AI
     */
    public record Result(long groupSize, List<Average> averages, List<Comment> comments) {}

    /** Base utilisée pour lire les copies, les notes et les commentaires. */
    private final Database db;

    /**
     * Configure l'accès à la base de l'évaluation.
     * @param db base locale partagée
     */
    public EvaluationStatistics(Database db) {
        this.db = db;
    }

    /**
     * Calcule les moyennes des notes présentes hors plagiat et les commentaires
     * dépassant strictement 20 % de toutes les copies du groupe.
     * @param evaluationId identifiant de l'évaluation
     * @return statistiques de l'évaluation
     * @throws SQLException si la lecture de la base échoue
     */
    public Result load(long evaluationId) throws SQLException {
        long groupSize = ((Number) db.query("SELECT COUNT(*) AS total FROM copie WHERE evaluation_id=?",
                evaluationId).get(0).get("total")).longValue();
        List<Map<String, Object>> rows = db.query(
                "SELECT c.id, c.nom, c.region, c.ponderation, c.mode_points, "
                        + "i.id AS indicator_id, i.texte AS indicator, i.ponderation AS indicator_max, "
                        + "AVG(n.points) AS average, COUNT(n.points) AS graded "
                        + "FROM critere c "
                        + "LEFT JOIN indicateur i ON c.mode_points='INDICATEUR' "
                        + "AND i.critere_id=COALESCE(c.rubrique_id,c.id) "
                        + "LEFT JOIN copie cp ON cp.evaluation_id=c.evaluation_id AND cp.plagiat=0 "
                        + "LEFT JOIN note n ON n.copie_id=cp.id AND n.cible=CASE "
                        + "WHEN c.mode_points='INDICATEUR' THEN 'I:'||c.id||':'||i.id ELSE 'C:'||c.id END "
                        + "WHERE c.evaluation_id=? "
                        + "GROUP BY c.id, i.id ORDER BY c.id, i.ordre, i.id", evaluationId);
        List<Average> averages = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            boolean indicatorMode = "INDICATEUR".equals(row.get("mode_points"));
            if (indicatorMode && row.get("indicator_id") == null) continue;
            averages.add(new Average(criterionName(row),
                    indicatorMode ? row.get("indicator").toString() : "",
                    nullableDouble(row.get("average")),
                    nullableDouble(row.get(indicatorMode ? "indicator_max" : "ponderation")),
                    ((Number) row.get("graded")).longValue()));
        }

        List<Comment> comments = new ArrayList<>();
        if (groupSize > 0) {
            for (Map<String, Object> row : db.query(
                    "SELECT c.nom, c.region, cm.texte, COUNT(DISTINCT cp.id) AS occurrences "
                            + "FROM commentaire_choisi cc "
                            + "JOIN copie cp ON cp.id=cc.copie_id "
                            + "JOIN critere c ON c.id=cc.critere_id AND c.evaluation_id=cp.evaluation_id "
                            + "JOIN commentaire cm ON cm.id=cc.commentaire_id "
                            + "WHERE cp.evaluation_id=? "
                            + "GROUP BY c.id, cm.texte HAVING COUNT(DISTINCT cp.id)*5 > ? "
                            + "ORDER BY occurrences DESC, c.id, cm.texte", evaluationId, groupSize)) {
                comments.add(new Comment(criterionName(row), row.get("texte").toString(),
                        ((Number) row.get("occurrences")).longValue(), groupSize));
            }
        }
        return new Result(groupSize, List.copyOf(averages), List.copyOf(comments));
    }

    /**
     * Distingue les critères portant le même nom dans des régions différentes.
     * @param row ligne contenant la région et le nom du critère
     * @return nom du critère précédé de sa région si celle-ci n'est pas vide
     */
    private static String criterionName(Map<String, Object> row) {
        String region = row.get("region").toString();
        return region.isBlank() ? row.get("nom").toString() : region + " — " + row.get("nom");
    }

    /**
     * Conserve les valeurs absentes au lieu de les convertir en zéro.
     * @param value nombre issu de la base, éventuellement {@code null}
     * @return valeur convertie en {@link Double}, ou {@code null} si elle est absente
     */
    private static Double nullableDouble(Object value) {
        return value == null ? null : ((Number) value).doubleValue();
    }
}
