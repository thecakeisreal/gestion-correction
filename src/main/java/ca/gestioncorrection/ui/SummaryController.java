package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Présente les notes de toutes les copies en séparant les déductions.
 *
 * @author AI
 */
public class SummaryController extends ViewSupport {
    /** Ligne affichée pour une copie dans le tableau de synthèse. */
    private record SummaryRow(long copyId, String student, String studentNumber, String score,
                              String deduction, String deductionDetails, String finalScore, String status) {}

    @FXML private TableView<SummaryRow> summaryTable;
    @FXML private TableColumn<SummaryRow, String> studentColumn;
    @FXML private TableColumn<SummaryRow, String> studentNumberColumn;
    @FXML private TableColumn<SummaryRow, String> scoreColumn;
    @FXML private TableColumn<SummaryRow, String> deductionColumn;
    @FXML private TableColumn<SummaryRow, String> deductionDetailsColumn;
    @FXML private TableColumn<SummaryRow, String> finalScoreColumn;
    @FXML private TableColumn<SummaryRow, String> statusColumn;
    @FXML private TableColumn<SummaryRow, Void> copyActionColumn;
    @FXML private Label summaryInfo;
    @FXML private Label completionWarning;

    /** Crée le contrôleur instancié par le chargeur FXML. */
    public SummaryController() {}

    /** Configure les colonnes et charge les données de l'évaluation courante. */
    @Override
    void configure(MainController main, Database db, Stage stage) {
        super.configure(main, db, stage);
        studentColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().student()));
        studentNumberColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().studentNumber()));
        scoreColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().score()));
        deductionColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().deduction()));
        deductionDetailsColumn.setCellValueFactory(
                cell -> new ReadOnlyStringWrapper(cell.getValue().deductionDetails()));
        finalScoreColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().finalScore()));
        statusColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().status()));
        copyActionColumn.setSortable(false);
        copyActionColumn.setCellFactory(column -> new TableCell<>() {
            private final Button openButton = new Button("Ouvrir");

            {
                openButton.setOnAction(event -> {
                    SummaryRow row = getTableRow().getItem();
                    if (row != null) main.openCopy(row.copyId());
                });
            }

            @Override
            protected void updateItem(Void value, boolean empty) {
                super.updateItem(value, empty);
                setGraphic(empty ? null : openButton);
            }
        });
        deductionDetailsColumn.setCellFactory(column -> new TableCell<>() {
            private final Label detail = new Label();

            {
                detail.setWrapText(true);
                detail.setMaxWidth(Double.MAX_VALUE);
                detail.prefWidthProperty().bind(widthProperty().subtract(14));
            }

            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                if (empty || value == null) {
                    setGraphic(null);
                } else {
                    detail.setText(value);
                    setGraphic(detail);
                }
            }
        });
    }

    /** Recharge les notes, déductions et identifiants des élèves pour l'évaluation courante. */
    void refresh() throws Exception {
        Row evaluation = main.currentEvaluation();
        if (evaluation == null) {
            summaryTable.getItems().clear();
            summaryInfo.setText("Sélectionnez une évaluation pour afficher les notes.");
            completionWarning.setVisible(false);
            completionWarning.setManaged(false);
            return;
        }

        BigDecimal maximum = new BigDecimal(db.query(
                "SELECT COALESCE(SUM(ponderation),0) total FROM critere WHERE evaluation_id=?",
                evaluation.id()).get(0).get("total").toString());
        List<Map<String, Object>> copies = db.query(
                "SELECT cp.id,cp.dossier,cp.nom,cp.prenom,cp.da,cp.anonyme,cp.plagiat,"
                        + "COALESCE((SELECT SUM(CASE WHEN c.mode_points='INDICATEUR' THEN "
                        + "COALESCE((SELECT SUM(n.points) FROM note n JOIN indicateur i "
                        + "ON n.cible='I:'||c.id||':'||i.id WHERE n.copie_id=cp.id "
                        + "AND i.critere_id=COALESCE(c.rubrique_id,c.id)),0) "
                        + "ELSE COALESCE((SELECT n.points FROM note n WHERE n.copie_id=cp.id "
                        + "AND n.cible='C:'||c.id),0) END) FROM critere c "
                        + "WHERE c.evaluation_id=cp.evaluation_id),0) score,"
                        + "COALESCE((SELECT SUM(COALESCE(dc.perte_override,d.perte)) "
                        + "FROM deduction_choisie dc JOIN deduction d ON d.id=dc.deduction_id "
                        + "WHERE dc.copie_id=cp.id),0) deductions,"
                        + "(SELECT COUNT(*) FROM critere c WHERE c.evaluation_id=cp.evaluation_id) criterion_count,"
                        + "CASE WHEN EXISTS (SELECT 1 FROM critere c WHERE c.evaluation_id=cp.evaluation_id "
                        + "AND (EXISTS (SELECT 1 FROM serie_bloc sb JOIN indicateur i "
                        + "ON i.id=sb.indicateur_id WHERE i.critere_id=COALESCE(c.rubrique_id,c.id) "
                        + "AND NOT EXISTS (SELECT 1 FROM choix ch WHERE ch.copie_id=cp.id "
                        + "AND ch.critere_id=c.id AND ch.serie_id=sb.id)) "
                        + "OR (c.mode_points='CRITERE' AND NOT EXISTS (SELECT 1 FROM note n "
                        + "WHERE n.copie_id=cp.id AND n.cible='C:'||c.id)) "
                        + "OR (c.mode_points='INDICATEUR' AND EXISTS (SELECT 1 FROM indicateur i "
                        + "WHERE i.critere_id=COALESCE(c.rubrique_id,c.id) AND NOT EXISTS (SELECT 1 FROM note n "
                        + "WHERE n.copie_id=cp.id AND n.cible='I:'||c.id||':'||i.id))))) "
                        + "THEN 1 ELSE 0 END criteria_incomplete "
                        + "FROM copie cp WHERE cp.evaluation_id=? ORDER BY "
                        + "CASE WHEN cp.anonyme=1 THEN cp.dossier ELSE cp.nom END,"
                        + "CASE WHEN cp.anonyme=1 THEN cp.dossier ELSE cp.prenom END,cp.dossier",
                evaluation.id());
        Map<Long, List<String>> deductionDetails = new HashMap<>();
        for (Map<String, Object> detail : db.query(
                "SELECT dc.copie_id,d.texte motif,COALESCE(dc.perte_override,d.perte) perte "
                        + "FROM deduction_choisie dc JOIN deduction d ON d.id=dc.deduction_id "
                        + "JOIN copie cp ON cp.id=dc.copie_id WHERE cp.evaluation_id=? "
                        + "ORDER BY cp.nom,cp.prenom,cp.dossier,d.id",
                evaluation.id())) {
            deductionDetails.computeIfAbsent(number(detail, "copie_id"), ignored -> new ArrayList<>())
                    .add(text(detail, "motif") + " — " + formatNumber(detail.get("perte")) + " pt");
        }
        List<SummaryRow> rows = new ArrayList<>();
        for (Map<String, Object> copy : copies) {
            BigDecimal score = new BigDecimal(copy.get("score").toString());
            BigDecimal deduction = new BigDecimal(copy.get("deductions").toString());
            boolean plagiarized = number(copy, "plagiat") != 0;
            boolean anonymous = number(copy, "anonyme") != 0;
            BigDecimal finalScore = plagiarized ? BigDecimal.ZERO : score.subtract(deduction);
            String student = anonymous ? text(copy, "dossier")
                    : text(copy, "nom").isBlank() && text(copy, "prenom").isBlank()
                            ? text(copy, "dossier")
                            : text(copy, "nom") + (text(copy, "prenom").isBlank()
                                    ? "" : ", " + text(copy, "prenom"));
            String status = plagiarized ? "Plagiat"
                    : number(copy, "criterion_count") > 0 && number(copy, "criteria_incomplete") == 0
                            ? "Corrigée" : "À corriger";
            List<String> details = deductionDetails.getOrDefault(number(copy, "id"), List.of());
            rows.add(new SummaryRow(number(copy, "id"), student, anonymous ? "" : text(copy, "da"),
                    formatWithPercentage(score, maximum),
                    formatNumber(deduction), details.isEmpty() ? "Aucune" : String.join("\n", details),
                    formatWithPercentage(finalScore, maximum), status));
        }
        summaryTable.getItems().setAll(rows);
        long incompleteCopies = copies.stream()
                .filter(copy -> number(copy, "criteria_incomplete") != 0)
                .count();
        completionWarning.setVisible(incompleteCopies != 0);
        completionWarning.setManaged(incompleteCopies != 0);
        if (incompleteCopies != 0) {
            String noun = incompleteCopies == 1 ? "copie a" : "copies ont";
            completionWarning.setText("Attention : " + incompleteCopies + " " + noun
                    + " des critères incomplets (aucun bloc sélectionné ou points non modifiés).");
        }
        summaryInfo.setText(rows.size() + " copie(s) — notes en points sur "
                + formatNumber(maximum) + ". Les déductions sont affichées séparément.");
    }

    /** Affiche les points et leur pourcentage du maximum lorsque celui-ci est positif. */
    private static String formatWithPercentage(BigDecimal score, BigDecimal maximum) {
        String formattedScore = formatNumber(score);
        if (maximum.signum() <= 0) {
            return formattedScore;
        }
        BigDecimal percentage = score.multiply(BigDecimal.valueOf(100))
                .divide(maximum, 1, RoundingMode.HALF_UP).stripTrailingZeros();
        return formattedScore + " (" + formatNumber(percentage) + " %)";
    }
}
