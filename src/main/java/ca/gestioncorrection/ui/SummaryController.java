package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Présente les notes de toutes les copies en séparant les déductions.
 *
 * @author AI
 */
public class SummaryController extends ViewSupport {
    /**
     * Ligne affichée pour une copie dans le tableau de synthèse.
     * @param copy copie associée à la ligne
     * @param association nom de la personne ou de l'équipe
     * @param studentNumber numéro de l'élève
     * @param score note avant déductions
     * @param deduction total des déductions
     * @param deductionDetails détail des déductions appliquées
     * @param finalScore note après déductions
     * @param status état de correction
     */
    record SummaryRow(Row copy, String association, String studentNumber, String score,
                      String deduction, String deductionDetails, String finalScore, String status) {}

    /** Tableau de synthèse des copies. */
    @FXML private TableView<SummaryRow> summaryTable;
    /** Colonne de l'association personne ou équipe. */
    @FXML private TableColumn<SummaryRow, String> associationColumn;
    /** Colonne du numéro d'élève. */
    @FXML private TableColumn<SummaryRow, String> studentNumberColumn;
    /** Colonne de la note avant déductions. */
    @FXML private TableColumn<SummaryRow, String> scoreColumn;
    /** Colonne du total des déductions. */
    @FXML private TableColumn<SummaryRow, String> deductionColumn;
    /** Colonne des détails des déductions. */
    @FXML private TableColumn<SummaryRow, String> deductionDetailsColumn;
    /** Colonne de la note après déductions. */
    @FXML private TableColumn<SummaryRow, String> finalScoreColumn;
    /** Colonne de l'état de correction. */
    @FXML private TableColumn<SummaryRow, String> statusColumn;
    /** Colonne du dossier de la copie. */
    @FXML private TableColumn<SummaryRow, String> folderColumn;
    /** Colonne de l'action d'ouverture directe de la copie. */
    @FXML private TableColumn<SummaryRow, String> openCopyColumn;
    /** Libellé d'information de la synthèse. */
    @FXML private Label summaryInfo;
    /** Avertissement concernant les corrections incomplètes. */
    @FXML private Label completionWarning;
    /** Empêche la synchronisation de sélection de déclencher une nouvelle sélection. */
    private boolean updatingSelection;

    /** Crée le contrôleur instancié par le chargeur FXML. */
    public SummaryController() {}

    /** Configure les colonnes et charge les données de l'évaluation courante. */
    @Override
    void configure(MainController main, Database db, Stage stage) {
        super.configure(main, db, stage);
        associationColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().association()));
        studentNumberColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().studentNumber()));
        scoreColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().score()));
        deductionColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().deduction()));
        deductionDetailsColumn.setCellValueFactory(
                cell -> new ReadOnlyStringWrapper(cell.getValue().deductionDetails()));
        finalScoreColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().finalScore()));
        statusColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().status()));
        folderColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(text(cell.getValue().copy().data(), "dossier")));
        openCopyColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper("Ouvrir"));
        openCopyColumn.setCellFactory(column -> new TableCell<>() {
            private final Button openButton = new Button("Ouvrir");

            {
                openButton.setMaxWidth(Double.MAX_VALUE);
                openButton.setOnAction(event -> {
                    if (getTableRow() != null && getTableRow().getItem() != null) {
                        main.openCopy(getTableRow().getItem().copy());
                    }
                });
            }

            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                SummaryRow row = empty || getTableRow() == null ? null : getTableRow().getItem();
                openButton.setDisable(row == null);
                openButton.setAccessibleText(row == null ? "Ouvrir la copie"
                        : "Ouvrir la copie " + text(row.copy().data(), "dossier"));
                setGraphic(empty ? null : openButton);
            }
        });
        summaryTable.disableProperty().bind(main.evaluationProperty().isNull());
        UiStyles.tooltip(summaryTable, "Prête pour la saisie dans le système de diffusion. "
                + "Les déductions sont affichées séparément. Pour exporter, configurez le dossier. "
                + "Les copies sans association complète utiliseront le nom de leur dossier.");
        summaryTable.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, selected) -> {
            if (!updatingSelection && !main.isLoading()) main.selectCopy(selected == null ? null : selected.copy());
        });
        PseudoClass corrected = PseudoClass.getPseudoClass("corrected");
        summaryTable.setRowFactory(table -> new TableRow<>() {
            @Override
            protected void updateItem(SummaryRow value, boolean empty) {
                super.updateItem(value, empty);
                pseudoClassStateChanged(corrected, !empty && value != null && "Corrigée".equals(value.status()));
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

    /**
     * Synchronise la sélection du tableau avec celle des autres vues.
     * @param copy copie à sélectionner, ou {@code null} pour vider la sélection
     */
    void selectCopy(Row copy) {
        updatingSelection = true;
        try {
            if (copy == null) {
                summaryTable.getSelectionModel().clearSelection();
            } else {
                summaryTable.getItems().stream().filter(row -> row.copy().id() == copy.id())
                        .findFirst().ifPresentOrElse(summaryTable.getSelectionModel()::select,
                                summaryTable.getSelectionModel()::clearSelection);
            }
        } finally {
            updatingSelection = false;
        }
    }

    /**
     * Recharge les notes, déductions et identifiants des élèves pour l'évaluation courante.
     * @throws Exception si la lecture des données échoue
     */
    void refresh() throws Exception {
        Row evaluation = main.currentEvaluation();
        if (evaluation == null) {
            updatingSelection = true;
            try {
                summaryTable.getItems().clear();
            } finally {
                updatingSelection = false;
            }
            summaryInfo.setText("0 copie(s)");
            completionWarning.setVisible(false);
            completionWarning.setManaged(false);
            return;
        }

        BigDecimal maximum = new BigDecimal(db.query(
                "SELECT COALESCE(SUM(ponderation),0) total FROM critere WHERE evaluation_id=?",
                evaluation.id()).get(0).get("total").toString());
        List<Map<String, Object>> copies = db.query(
                "SELECT cp.id,cp.dossier,cp.nom,cp.prenom,cp.da,cp.association_type,cp.anonyme,cp.plagiat,"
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
        Map<Long, Row> copyRows = new HashMap<>();
        for (Row row : main.copies()) copyRows.put(row.id(), row);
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
            boolean team = "EQUIPE".equals(text(copy, "association_type"));
            BigDecimal finalScore = plagiarized ? BigDecimal.ZERO : score.subtract(deduction);
            String association = anonymous ? text(copy, "dossier")
                    : team ? "Équipe : " + text(copy, "nom")
                    : text(copy, "nom").isBlank() && text(copy, "prenom").isBlank()
                            ? text(copy, "dossier")
                            : text(copy, "nom") + (text(copy, "prenom").isBlank()
                                    ? "" : ", " + text(copy, "prenom"));
            String status = plagiarized ? "Plagiat"
                    : number(copy, "criterion_count") > 0 && number(copy, "criteria_incomplete") == 0
                            ? "Corrigée" : "À corriger";
            List<String> details = deductionDetails.getOrDefault(number(copy, "id"), List.of());
            Row copyRow = Objects.requireNonNull(copyRows.get(number(copy, "id")),
                    "Copie absente de la sélection courante.");
            // An empty detail list means no deduction was selected for this copy.
            rows.add(new SummaryRow(copyRow, association,
                    anonymous || team ? "" : text(copy, "da"),
                    formatWithPercentage(score, maximum),
                    details.isEmpty() ? "" : formatNumber(deduction),
                    details.isEmpty() ? "Aucune" : String.join("\n", details),
                    formatWithPercentage(finalScore, maximum), status));
        }
        updatingSelection = true;
        try {
            summaryTable.getItems().setAll(rows);
        } finally {
            updatingSelection = false;
        }
        selectCopy(main.selectedCopy());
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
        summaryInfo.setText(rows.size() + " copie(s)");
    }

    /**
     * Affiche les points et leur pourcentage du maximum lorsque celui-ci est positif.
     * @param score points obtenus
     * @param maximum points possibles
     * @return points formatés, avec le pourcentage si le maximum est positif
     */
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
