package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import ca.gestioncorrection.service.EvaluationStatistics;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Présente les statistiques de l'évaluation sélectionnée.
 *
 * @author AI
 */
public class StatisticsController extends ViewSupport {
    /** Affichage du nombre de copies. */
    @FXML private Label groupSize;
    /** Tableau des moyennes. */
    @FXML private TableView<EvaluationStatistics.Average> averagesTable;
    /** Colonne du critère dans les moyennes. */
    @FXML private TableColumn<EvaluationStatistics.Average, String> averageCriterion;
    /** Colonne de l'indicateur dans les moyennes. */
    @FXML private TableColumn<EvaluationStatistics.Average, String> averageIndicator;
    /** Colonne de la moyenne et de son maximum. */
    @FXML private TableColumn<EvaluationStatistics.Average, String> averageValue;
    /** Colonne du nombre de notes prises en compte. */
    @FXML private TableColumn<EvaluationStatistics.Average, String> averageCount;
    /** Tableau des commentaires fréquents. */
    @FXML private TableView<EvaluationStatistics.Comment> commentsTable;
    /** Colonne du critère dans les commentaires fréquents. */
    @FXML private TableColumn<EvaluationStatistics.Comment, String> commentCriterion;
    /** Colonne du texte du commentaire. */
    @FXML private TableColumn<EvaluationStatistics.Comment, String> commentText;
    /** Colonne de fréquence du commentaire. */
    @FXML private TableColumn<EvaluationStatistics.Comment, String> commentPercentage;

    /** Crée le contrôleur chargé depuis FXML. */
    public StatisticsController() {}

    /** Configure les colonnes et les explications accessibles au clavier. */
    @Override
    void configure(MainController main, Database db, Stage stage) {
        super.configure(main, db, stage);
        averagesTable.disableProperty().bind(main.evaluationProperty().isNull());
        commentsTable.disableProperty().bind(main.evaluationProperty().isNull());
        averageCriterion.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().criterion()));
        averageIndicator.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().indicator()));
        averageValue.setCellValueFactory(cell -> {
            EvaluationStatistics.Average average = cell.getValue();
            String value = average.average() == null ? "—" : formatNumber(average.average());
            if (average.maximum() != null) value += " / " + formatNumber(average.maximum());
            return new ReadOnlyStringWrapper(value);
        });
        averageCount.setCellValueFactory(cell -> new ReadOnlyStringWrapper(Long.toString(cell.getValue().count())));
        commentCriterion.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().criterion()));
        commentText.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().text()));
        commentPercentage.setCellValueFactory(cell -> new ReadOnlyStringWrapper(percentage(cell.getValue())));
        wrapColumn(averageCriterion);
        wrapColumn(averageIndicator);
        wrapColumn(commentCriterion);
        wrapColumn(commentText);
        UiStyles.tooltip(averagesTable, "Moyenne des notes saisies, sans les copies signalées pour plagiat. "
                + "Le nombre indique les notes prises en compte.");
        UiStyles.tooltip(commentsTable, "Commentaires choisis pour plus de 20 % de toutes les copies, "
                + "y compris celles signalées pour plagiat. Un texte identique est regroupé par critère.");
    }

    /**
     * Recharge les données à l'ouverture de l'onglet ou au changement d'évaluation.
     * @throws Exception si le chargement des statistiques échoue
     */
    void refresh() throws Exception {
        Row evaluation = main.currentEvaluation();
        if (evaluation == null) {
            groupSize.setText("0 copie(s)");
            averagesTable.getItems().clear();
            commentsTable.getItems().clear();
            return;
        }
        EvaluationStatistics.Result result = new EvaluationStatistics(db).load(evaluation.id());
        groupSize.setText(result.groupSize() + " copie(s)");
        averagesTable.getItems().setAll(result.averages());
        commentsTable.getItems().setAll(result.comments());
    }

    /**
     * Préserve les chiffres significatifs pour les pourcentages juste au-dessus de 20 %.
     * @param comment commentaire fréquent et nombres de copies associés
     * @return pourcentage et rapport entre occurrences et nombre de copies
     */
    private static String percentage(EvaluationStatistics.Comment comment) {
        BigDecimal numerator = BigDecimal.valueOf(comment.count()).multiply(BigDecimal.valueOf(100));
        BigDecimal denominator = BigDecimal.valueOf(comment.groupSize());
        int scale = 2;
        BigDecimal value = numerator.divide(denominator, scale, RoundingMode.HALF_UP);
        while (value.compareTo(BigDecimal.valueOf(20)) <= 0) {
            value = numerator.divide(denominator, ++scale, RoundingMode.HALF_UP);
        }
        return value.stripTrailingZeros().toPlainString()
                + " % (" + comment.count() + "/" + comment.groupSize() + ")";
    }

    /**
     * Enveloppe les libellés longs plutôt que de les masquer dans les tableaux.
     * @param <T> type des lignes du tableau
     * @param column colonne dont les cellules doivent être enveloppées
     */
    private static <T> void wrapColumn(TableColumn<T, String> column) {
        column.setCellFactory(ignored -> new TableCell<>() {
            private final Label label = new Label();
            {
                label.setWrapText(true);
                label.setMaxWidth(Double.MAX_VALUE);
                label.prefWidthProperty().bind(widthProperty().subtract(18));
            }
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                label.setText(value);
                setGraphic(empty || value == null ? null : label);
            }
        });
    }
}
