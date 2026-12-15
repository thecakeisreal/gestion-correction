package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Gère la sélection des blocs, commentaires et déductions, les notes manuelles et les exports.
 *
 * @author AI
 */
public class GradingController extends ViewSupport {
    @FXML private ComboBox<Row> gradingCopy;
    @FXML private ListView<Row> gradingCriteria;
    @FXML private ListView<Row> gradingIndicators;
    @FXML private ListView<Row> gradingSeries;
    @FXML private ListView<Row> gradingBlocks;
    @FXML private Button previousSeriesButton;
    @FXML private Button nextSeriesButton;
    @FXML private ListView<Row> comments;
    @FXML private ListView<Row> deductions;
    @FXML private VBox deductionsPane;
    @FXML private VBox criterionPointsPane;
    @FXML private VBox indicatorPointsContainer;
    @FXML private TextField criterionPoints;
    @FXML private Button quickCorrectionButton;
    @FXML private FlowPane quickPoints;
    @FXML private Label criterionPointsHint;
    @FXML private Label indicatorPointsHint;
    @FXML private Label copyTotal;
    @FXML private CheckBox plagiarismCheckBox;
    @FXML private Button addCommentButton;
    @FXML private Button editCommentButton;
    @FXML private Button deleteCommentButton;
    @FXML private Button toggleCommentButton;
    @FXML private Button overrideCommentButton;
    @FXML private Button copyCommentButton;
    @FXML private Button addDeductionButton;
    @FXML private Button editDeductionButton;
    @FXML private Button deleteDeductionButton;
    @FXML private Button toggleDeductionButton;
    @FXML private Button overrideDeductionButton;
    @FXML private Button manageDeductionsButton;
    @FXML private Button previousCopyButton;
    @FXML private Button nextCopyButton;
    private Dialog<Void> deductionsDialog;
    private final List<Button> quickPointButtons = new ArrayList<>();
    private final Map<Long, TextField> indicatorPointFields = new LinkedHashMap<>();
    private boolean refreshing;

    /** Crée le contrôleur instancié par le chargeur FXML. */
    public GradingController() {}

    /** Configure les sélections et les liaisons qui désactivent les actions indisponibles. */
    @Override
    void configure(MainController main, Database db, Stage stage) {
        super.configure(main, db, stage);
        wrapRows(gradingCriteria, row -> false, row -> number(row.data(), "points_entered") == 0);
        wrapRows(gradingIndicators);
        wrapRows(gradingSeries);
        wrapRows(gradingBlocks, row -> number(row.data(), "selected") != 0);
        wrapRows(comments, row -> row.data().get("selected") != null);
        wrapRows(deductions, row -> row.data().get("selected") != null);
        BooleanBinding noEvaluation = main.evaluationProperty().isNull();
        BooleanBinding noCopy = gradingCopy.valueProperty().isNull();
        BooleanBinding noCriterion = gradingCriteria.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noIndicator = gradingIndicators.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noSeries = gradingSeries.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noPreviousSeries = Bindings.createBooleanBinding(
                () -> !hasAdjacentSeries(-1), gradingIndicators.getItems(),
                gradingIndicators.getSelectionModel().selectedIndexProperty(), gradingSeries.getItems(),
                gradingSeries.getSelectionModel().selectedIndexProperty());
        BooleanBinding noNextSeries = Bindings.createBooleanBinding(
                () -> !hasAdjacentSeries(1), gradingIndicators.getItems(),
                gradingIndicators.getSelectionModel().selectedIndexProperty(), gradingSeries.getItems(),
                gradingSeries.getSelectionModel().selectedIndexProperty());
        BooleanBinding indicatorMode = Bindings.createBooleanBinding(
                () -> isIndicatorMode(gradingCriteria.getSelectionModel().getSelectedItem()),
                gradingCriteria.getSelectionModel().selectedItemProperty());
        BooleanBinding noComment = comments.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noDeduction = deductions.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding invalidCriterionPoints = Bindings.createBooleanBinding(
                () -> !criterionPoints.getText().isBlank() && !validDecimal(criterionPoints.getText(), true),
                criterionPoints.textProperty());
        BooleanBinding commentNotChosen = Bindings.createBooleanBinding(() -> {
            Row comment = comments.getSelectionModel().getSelectedItem();
            return comment == null || comment.data().get("selected") == null;
        }, comments.getSelectionModel().selectedItemProperty());
        BooleanBinding deductionNotChosen = Bindings.createBooleanBinding(() -> {
            Row deduction = deductions.getSelectionModel().getSelectedItem();
            return deduction == null || deduction.data().get("selected") == null;
        }, deductions.getSelectionModel().selectedItemProperty());
        BooleanBinding noPreviousCopy = Bindings.createBooleanBinding(
                () -> gradingCopy.getSelectionModel().getSelectedIndex() <= 0,
                gradingCopy.getSelectionModel().selectedIndexProperty());
        BooleanBinding noNextCopy = Bindings.createBooleanBinding(() -> {
            int index = gradingCopy.getSelectionModel().getSelectedIndex();
            return index < 0 || index >= gradingCopy.getItems().size() - 1;
        }, gradingCopy.getSelectionModel().selectedIndexProperty(), gradingCopy.getItems());
        gradingCopy.disableProperty().bind(noEvaluation.or(Bindings.isEmpty(gradingCopy.getItems())));
        plagiarismCheckBox.disableProperty().bind(noEvaluation.or(noCopy));
        gradingCriteria.disableProperty().bind(noEvaluation.or(noCopy));
        gradingIndicators.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        gradingSeries.disableProperty().bind(noEvaluation.or(noCopy).or(noIndicator));
        gradingBlocks.disableProperty().bind(noEvaluation.or(noCopy).or(noSeries));
        previousSeriesButton.disableProperty().bind(noEvaluation.or(noCopy).or(noSeries).or(noPreviousSeries));
        nextSeriesButton.disableProperty().bind(noEvaluation.or(noCopy).or(noSeries).or(noNextSeries));
        comments.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        deductions.disableProperty().bind(noEvaluation.or(noCopy));
        criterionPoints.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        quickPoints.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        indicatorPointsContainer.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        quickCorrectionButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        criterionPointsPane.visibleProperty().bind(indicatorMode.not());
        criterionPointsPane.managedProperty().bind(criterionPointsPane.visibleProperty());
        indicatorPointsContainer.visibleProperty().bind(indicatorMode);
        indicatorPointsContainer.managedProperty().bind(indicatorPointsContainer.visibleProperty());
        criterionPointsHint.visibleProperty().bind(invalidCriterionPoints);
        criterionPointsHint.managedProperty().bind(criterionPointsHint.visibleProperty());
        addCommentButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        editCommentButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion).or(noComment));
        deleteCommentButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion).or(noComment));
        toggleCommentButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion).or(noComment));
        overrideCommentButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion).or(noComment).or(commentNotChosen));
        copyCommentButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion).or(noComment));
        addDeductionButton.disableProperty().bind(noEvaluation.or(noCopy));
        editDeductionButton.disableProperty().bind(noEvaluation.or(noCopy).or(noDeduction));
        deleteDeductionButton.disableProperty().bind(noEvaluation.or(noCopy).or(noDeduction));
        toggleDeductionButton.disableProperty().bind(noEvaluation.or(noCopy).or(noDeduction));
        overrideDeductionButton.disableProperty().bind(
                noEvaluation.or(noCopy).or(noDeduction).or(deductionNotChosen));
        manageDeductionsButton.disableProperty().bind(noEvaluation.or(noCopy));
        previousCopyButton.disableProperty().bind(noEvaluation.or(noCopy).or(noPreviousCopy));
        nextCopyButton.disableProperty().bind(noEvaluation.or(noCopy).or(noNextCopy));
        gradingCopy.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading() && !refreshing && !Objects.equals(main.selectedCopy(), newValue)) {
                main.selectCopy(newValue);
            }
        });
        gradingCriteria.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            updateQuickPointButtons(newValue);
            if (!main.isLoading() && !refreshing) safe(this::loadIndicators);
        });
        gradingIndicators.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading() && !refreshing) safe(this::changeIndicator);
        });
        gradingSeries.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading() && !refreshing) safe(this::loadBlocks);
        });
        gradingBlocks.setOnMouseClicked(this::handleBlockClick);
        comments.setOnMouseClicked(this::handleCommentClick);
        deductions.setOnMouseClicked(this::handleDeductionClick);
        for (int percentage = 100; percentage >= 0; percentage -= 10) {
            int selectedPercentage = percentage;
            Button button = new Button("—");
            button.setTooltip(new Tooltip(percentage + "% de la pondération"));
            button.setOnAction(event -> safe(() -> applyQuickPoints(selectedPercentage)));
            quickPointButtons.add(button);
            quickPoints.getChildren().add(button);
        }
        updateQuickPointButtons(gradingCriteria.getSelectionModel().getSelectedItem());
        criterionPoints.textProperty().addListener((observable, oldValue, newValue) -> {
            if (refreshing || main.isLoading() || gradingCriteria.getSelectionModel().getSelectedItem() == null
                    || main.selectedCopy() == null) return;
            if (newValue.isBlank() || validDecimal(newValue, true)) safe(() -> saveCriterionPoints(newValue));
        });
    }

    /** Bascule le choix persistant quand l'utilisateur clique une cellule de bloc. */
    private void handleBlockClick(MouseEvent event) {
        Row block = clickedRow(event);
        if (block != null) safe(() -> toggleBlockSelection(block));
    }

    /** Avance à la série suivante ou, après la dernière, au premier indicateur suivant. */
    @FXML private void nextSeries() { safe(() -> moveSeries(1)); }
    /** Recule à la série précédente ou, avant la première, au dernier indicateur précédent. */
    @FXML private void previousSeries() { safe(() -> moveSeries(-1)); }

    private boolean hasAdjacentSeries(int direction) {
        int indicatorIndex = gradingIndicators.getSelectionModel().getSelectedIndex();
        int seriesIndex = gradingSeries.getSelectionModel().getSelectedIndex();
        if (indicatorIndex < 0 || seriesIndex < 0) return false;
        if (direction > 0) {
            return seriesIndex + 1 < gradingSeries.getItems().size()
                    || indicatorIndex + 1 < gradingIndicators.getItems().size();
        }
        return seriesIndex > 0 || indicatorIndex > 0;
    }

    /** Déplace la sélection dans l'ordre des séries et des indicateurs, sans toucher au critère. */
    private void moveSeries(int direction) {
        if (!hasAdjacentSeries(direction)) return;
        int indicatorIndex = gradingIndicators.getSelectionModel().getSelectedIndex();
        int seriesIndex = gradingSeries.getSelectionModel().getSelectedIndex();
        if (direction > 0) {
            if (seriesIndex + 1 < gradingSeries.getItems().size()) {
                gradingSeries.getSelectionModel().select(seriesIndex + 1);
            } else {
                gradingIndicators.getSelectionModel().select(indicatorIndex + 1);
                if (!gradingSeries.getItems().isEmpty()) gradingSeries.getSelectionModel().select(0);
            }
        } else if (seriesIndex > 0) {
            gradingSeries.getSelectionModel().select(seriesIndex - 1);
        } else {
            gradingIndicators.getSelectionModel().select(indicatorIndex - 1);
            if (!gradingSeries.getItems().isEmpty()) {
                gradingSeries.getSelectionModel().select(gradingSeries.getItems().size() - 1);
            }
        }
    }

    /** Réinitialise la série lorsque l'utilisateur change d'indicateur. */
    private void changeIndicator() throws Exception {
        refreshing = true;
        try {
            gradingSeries.getSelectionModel().clearSelection();
        } finally {
            refreshing = false;
        }
        loadSeries();
    }

    /** Bascule directement le commentaire lorsque l'utilisateur clique sa ligne. */
    private void handleCommentClick(MouseEvent event) {
        Row comment = clickedRow(event);
        if (comment != null) safe(() -> changeCommentSelection(comment));
    }

    /** Bascule directement la déduction lorsque l'utilisateur clique sa ligne. */
    private void handleDeductionClick(MouseEvent event) {
        Row deduction = clickedRow(event);
        if (deduction != null) safe(() -> changeDeductionSelection(deduction));
    }

    /** Retourne la ligne activée par un clic primaire simple, ou {@code null} sinon. */
    private Row clickedRow(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 1
                || event.getPickResult() == null || main.isLoading() || refreshing) return null;
        Node target = event.getPickResult().getIntersectedNode();
        while (target != null && !(target instanceof ListCell<?>)) target = target.getParent();
        return target instanceof ListCell<?> cell && cell.getItem() instanceof Row row ? row : null;
    }

    /** Synchronise la liste des copies de correction avec celle de l'onglet Copies. */
    void refreshCopies() {
        gradingCopy.getItems().setAll(main.copies());
        gradingCopy.setValue(main.selectedCopy());
    }

    /** Met à jour la copie sans relancer la synchronisation des sélections. */
    void selectCopy(Row copy) {
        refreshing = true;
        try {
            gradingCopy.setValue(copy);
        } finally {
            refreshing = false;
        }
    }

    /** Recharge les critères et les notes de la copie sans calculer de points. */
    void refresh() throws Exception {
        refresh(false);
    }

    /** Recharge la copie sélectionnée et sélectionne son premier critère. */
    void refreshAfterCopyChange() throws Exception {
        refresh(true);
    }

    /** Recharge la correction et peut réinitialiser le critère sélectionné. */
    private void refresh(boolean selectFirstCriterion) throws Exception {
        refreshing = true;
        try {
            Row copy = main.selectedCopy();
            if (main.currentEvaluation() == null || copy == null) {
                plagiarismCheckBox.setSelected(false);
                gradingCriteria.getItems().clear();
                gradingIndicators.getItems().clear();
                gradingSeries.getItems().clear();
                gradingBlocks.getItems().clear();
                comments.getItems().clear();
                deductions.getItems().clear();
                criterionPoints.clear();
                copyTotal.setText("Note totale : —");
                return;
            }
            plagiarismCheckBox.setSelected(number(copy.data(), "plagiat") != 0);
            long evaluation = main.evaluationId();
            loadCriteria(copy, evaluation);
            if (selectFirstCriterion && !gradingCriteria.getItems().isEmpty()) {
                gradingCriteria.getSelectionModel().selectFirst();
            }
            loadDeductions(copy, evaluation);
            loadCopyTotal(copy, evaluation);
        } finally {
            refreshing = false;
        }
        loadIndicators();
    }

    /** Recharge les critères et indique lesquels possèdent une note explicite pour cette copie. */
    private void loadCriteria(Row copy, long evaluation) throws Exception {
        setRows(gradingCriteria, rows(
                "SELECT c.*, CASE WHEN NOT EXISTS (SELECT 1 FROM indicateur i "
                        + "JOIN serie_bloc sb ON sb.indicateur_id=i.id "
                        + "WHERE i.critere_id=COALESCE(c.rubrique_id,c.id) "
                        + "AND NOT EXISTS (SELECT 1 FROM choix ch WHERE ch.copie_id=? "
                        + "AND ch.critere_id=c.id AND ch.serie_id=sb.id)) THEN 1 ELSE 0 END selected, "
                        + "CASE WHEN (c.mode_points='CRITERE' AND EXISTS (SELECT 1 FROM note n "
                        + "WHERE n.copie_id=? AND n.cible='C:'||c.id)) OR "
                        + "(c.mode_points='INDICATEUR' AND NOT EXISTS (SELECT 1 FROM indicateur i "
                        + "WHERE i.critere_id=COALESCE(c.rubrique_id,c.id) AND NOT EXISTS (SELECT 1 FROM note n "
                        + "WHERE n.copie_id=? AND n.cible='I:'||c.id||':'||i.id))) "
                        + "THEN 1 ELSE 0 END points_entered "
                        + "FROM critere c WHERE c.evaluation_id=? ORDER BY c.region,c.id",
                row -> (number(row, "selected") == 0 ? "○ " : "✓ ")
                        + (text(row, "region").isBlank() ? "" : text(row, "region") + " — ")
                        + text(row, "nom") + "\nPoints : " + formatPoints(
                        ((Number) row.get("ponderation")).doubleValue())
                        + "\nIndicateurs : " + text(row, "indicateur"),
                copy.id(), copy.id(), copy.id(), evaluation));
        updateQuickPointButtons(gradingCriteria.getSelectionModel().getSelectedItem());
    }

    /** Recharge les indicateurs du critère sélectionné puis le premier niveau de sélection disponible. */
    private void loadIndicators() throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        if (criterion == null || copy == null) {
            refreshing = true;
            try {
                gradingIndicators.getItems().clear();
                gradingSeries.getItems().clear();
                gradingBlocks.getItems().clear();
            } finally {
                refreshing = false;
            }
            loadBlocks();
            return;
        }

        refreshing = true;
        try {
            Row previousIndicator = gradingIndicators.getSelectionModel().getSelectedItem();
            setRows(gradingIndicators, rows(
                    "SELECT * FROM indicateur WHERE critere_id=? ORDER BY ordre,id",
                    row -> text(row, "texte"), rubricId(criterion)));
            if (gradingIndicators.getSelectionModel().getSelectedItem() == null
                    && !gradingIndicators.getItems().isEmpty()) {
                gradingIndicators.getSelectionModel().select(0);
            }
            Row selectedIndicator = gradingIndicators.getSelectionModel().getSelectedItem();
            if (previousIndicator == null || selectedIndicator == null
                    || previousIndicator.id() != selectedIndicator.id()) {
                gradingSeries.getSelectionModel().clearSelection();
            }
        } finally {
            refreshing = false;
        }
        loadSeries();
    }

    /** Retourne le critère propriétaire des indicateurs, séries et commentaires partagés. */
    private static long rubricId(Row criterion) {
        Object linkedId = criterion.data().get("rubrique_id");
        return linkedId instanceof Number number ? number.longValue() : criterion.id();
    }

    /** Construit la clé d'une note d'indicateur propre à une occurrence de critère. */
    private static String indicatorNoteTarget(long criterionId, long indicatorId) {
        return "I:" + criterionId + ":" + indicatorId;
    }

    /** Recharge les séries de l'indicateur sélectionné et sélectionne la première si nécessaire. */
    private void loadSeries() throws Exception {
        Row indicator = gradingIndicators.getSelectionModel().getSelectedItem();
        if (indicator == null) {
            refreshing = true;
            try {
                gradingSeries.getItems().clear();
            } finally {
                refreshing = false;
            }
            loadBlocks();
            return;
        }

        refreshing = true;
        try {
            setRows(gradingSeries, rows(
                    "SELECT * FROM serie_bloc WHERE indicateur_id=? ORDER BY ordre,id",
                    row -> text(row, "nom"), indicator.id()));
            if (gradingSeries.getSelectionModel().getSelectedItem() == null
                    && !gradingSeries.getItems().isEmpty()) {
                gradingSeries.getSelectionModel().select(0);
            }
        } finally {
            refreshing = false;
        }
        loadBlocks();
    }

    /** Recharge les blocs de la série sélectionnée et marque celui choisi pour la copie. */
    private void loadBlocks() throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row series = gradingSeries.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        if (criterion == null || copy == null) {
            refreshing = true;
            try {
                gradingBlocks.getItems().clear();
                comments.getItems().clear();
                criterionPoints.clear();
                indicatorPointsContainer.getChildren().clear();
                indicatorPointFields.clear();
            } finally {
                refreshing = false;
            }
            return;
        }
        double weight = ((Number) criterion.data().get("ponderation")).doubleValue();
        List<Row> blocks = series == null ? List.of() : rows(
                "SELECT b.*,n.nom niveau,n.minimum,n.maximum,"
                        + "CASE WHEN EXISTS (SELECT 1 FROM choix ch "
                        + "WHERE ch.bloc_id=b.id AND ch.copie_id=? AND ch.critere_id=?) "
                        + "THEN 1 ELSE 0 END selected "
                        + "FROM bloc b JOIN niveau n ON n.id=b.niveau_id "
                        + "WHERE b.critere_id=? AND b.serie_id=? ORDER BY n.minimum,b.id",
                row -> {
                    Object minimum = row.get("minimum");
                    Object maximum = row.get("maximum");
                    String points = minimum == null || maximum == null ? ""
                            : " " + formatPoints(((Number) minimum).doubleValue())
                                    + " – " + formatPoints(((Number) maximum).doubleValue())
                                    + " — critère "
                                    + formatPoints(((Number) minimum).doubleValue() * weight / 100)
                                    + " – " + formatPoints(((Number) maximum).doubleValue() * weight / 100);
                    return text(row, "niveau") + points + " : " + text(row, "texte");
                }, copy.id(), criterion.id(), rubricId(criterion), series.id());
        refreshing = true;
        try {
            List<Map<String, Object>> score = db.query("SELECT points FROM note WHERE copie_id=? AND cible=?",
                    copy.id(), "C:" + criterion.id());
            criterionPoints.setText(score.isEmpty() ? ""
                    : formatPoints(((Number) score.get(0).get("points")).doubleValue()));
            setRows(gradingBlocks, blocks);
        } finally {
            refreshing = false;
        }
        loadIndicatorPoints(criterion, copy);
        loadComments();
    }

    /** Recharge les commentaires du critère et leur sélection pour la copie. */
    private void loadComments() throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        if (criterion == null || copy == null) {
            comments.getItems().clear();
            return;
        }
        setRows(comments, rows(
                "SELECT c.*,cc.copie_id selected,cc.perte_override FROM commentaire c "
                        + "LEFT JOIN commentaire_choisi cc ON cc.commentaire_id=c.id "
                        + "AND cc.copie_id=? AND cc.critere_id=? "
                        + "WHERE c.critere_id=? ORDER BY c.id",
                row -> (row.get("selected") == null ? "○ " : "✓ ")
                        + formatLoss(row.get("perte_override") == null
                                ? row.get("perte") : row.get("perte_override"))
                        + " " + text(row, "texte"),
                copy.id(), criterion.id(), rubricId(criterion)));
    }

    /** Affiche une saisie distincte pour chaque indicateur lorsque ce mode est actif. */
    private void loadIndicatorPoints(Row criterion, Row copy) throws Exception {
        indicatorPointFields.clear();
        indicatorPointsContainer.getChildren().clear();
        indicatorPointsHint.setVisible(false);
        indicatorPointsHint.setManaged(false);
        if (!isIndicatorMode(criterion)) return;

        List<Map<String, Object>> indicators = db.query(
                "SELECT i.*,n.points FROM indicateur i LEFT JOIN note n ON n.copie_id=? "
                        + "AND n.cible='I:'||?||':'||i.id WHERE i.critere_id=? ORDER BY i.ordre,i.id",
                copy.id(), criterion.id(), rubricId(criterion));
        refreshing = true;
        try {
            for (Map<String, Object> indicator : indicators) {
                long indicatorId = number(indicator, "id");
                Object indicatorWeight = indicator.get("ponderation");
                String labelText = text(indicator, "texte");
                if (indicatorWeight != null) {
                    labelText += " — maximum : " + formatNumber(indicatorWeight) + " points";
                }
                Label label = new Label(labelText);
                label.setWrapText(true);
                TextField points = new TextField(indicator.get("points") == null ? ""
                        : formatPoints(((Number) indicator.get("points")).doubleValue()));
                points.setPromptText("Points");
                points.setPrefWidth(90);
                indicatorPointFields.put(indicatorId, points);
                HBox row = new HBox(8, label, points);
                indicatorPointsContainer.getChildren().add(row);
                points.textProperty().addListener((observable, oldValue, newValue) -> {
                    if (refreshing || main.isLoading()) return;
                    if (newValue.isBlank() || validDecimal(newValue, true)) {
                        safe(() -> saveIndicatorPoints(indicatorId, newValue));
                    } else {
                        showIndicatorPointsHint("Entrez un nombre positif ou nul.");
                    }
                });
            }
        } finally {
            refreshing = false;
        }
    }

    /** Enregistre les points d'un indicateur sans dépasser la pondération du critère. */
    private void saveIndicatorPoints(long indicatorId, String value) throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        id(criterion, "Sélectionnez un critère.");
        id(copy, "Sélectionnez une copie.");
        BigDecimal total = BigDecimal.ZERO;
        for (Map.Entry<Long, TextField> entry : indicatorPointFields.entrySet()) {
            String points = entry.getValue().getText().trim();
            if (points.isBlank()) continue;
            if (!validDecimal(points, true)) {
                showIndicatorPointsHint("Entrez un nombre positif ou nul.");
                return;
            }
            total = total.add(BigDecimal.valueOf(decimal(points, true)));
        }
        BigDecimal weight = new BigDecimal(criterion.data().get("ponderation").toString());
        if (total.compareTo(weight) > 0) {
            showIndicatorPointsHint("La somme des points des indicateurs ne peut pas dépasser "
                    + formatNumber(weight) + " points.");
            return;
        }
        List<Map<String, Object>> indicatorRows = db.query(
                "SELECT ponderation FROM indicateur WHERE id=? AND critere_id=?",
                indicatorId, rubricId(criterion));
        if (indicatorRows.isEmpty()) throw new IllegalArgumentException("L'indicateur sélectionné est introuvable.");
        Object indicatorWeight = indicatorRows.get(0).get("ponderation");
        if (indicatorWeight != null && !value.isBlank()
                && BigDecimal.valueOf(decimal(value, true)).compareTo(new BigDecimal(indicatorWeight.toString())) > 0) {
            showIndicatorPointsHint("Les points de cet indicateur ne peuvent pas dépasser "
                    + formatNumber(indicatorWeight) + " points.");
            return;
        }
        indicatorPointsHint.setVisible(false);
        indicatorPointsHint.setManaged(false);
        if (value.isBlank()) {
            db.execute("DELETE FROM note WHERE copie_id=? AND cible=?",
                    copy.id(), indicatorNoteTarget(criterion.id(), indicatorId));
        } else {
            db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?) "
                            + "ON CONFLICT(copie_id,cible) DO UPDATE SET points=excluded.points",
                    copy.id(), indicatorNoteTarget(criterion.id(), indicatorId), decimal(value, true));
        }
        refreshing = true;
        try {
            loadCriteria(copy, main.evaluationId());
        } finally {
            refreshing = false;
        }
        loadCopyTotal(copy, main.evaluationId());
        main.refreshCopyStatus();
    }

    /** Affiche un message de validation sous les champs de points des indicateurs. */
    private void showIndicatorPointsHint(String message) {
        indicatorPointsHint.setText(message);
        indicatorPointsHint.setVisible(true);
        indicatorPointsHint.setManaged(true);
    }

    /** Indique si les points du critère courant sont saisis par indicateur. */
    private static boolean isIndicatorMode(Row criterion) {
        return criterion != null && "INDICATEUR".equals(text(criterion.data(), "mode_points"));
    }

    /** Recharge les commentaires de déduction communs et leur sélection pour la copie. */
    private void loadDeductions(Row copy, long evaluation) throws Exception {
        setRows(deductions, rows(
                "SELECT d.*,dc.copie_id selected,dc.perte_override FROM deduction d "
                        + "LEFT JOIN deduction_choisie dc ON dc.deduction_id=d.id AND dc.copie_id=? "
                        + "WHERE d.evaluation_id=? ORDER BY d.id",
                row -> (row.get("selected") == null ? "○ " : "✓ ")
                        + formatLoss(row.get("perte_override") == null
                                ? row.get("perte") : row.get("perte_override"))
                        + " " + text(row, "texte"),
                copy.id(), evaluation));
    }

    /** Calcule la note nette et son pourcentage lorsque la grille n'est pas sur 100 points. */
    private void loadCopyTotal(Row copy, long evaluation) throws Exception {
        if (number(copy.data(), "plagiat") != 0) {
            copyTotal.setText("Note totale : 0 points (plagiat)");
            return;
        }
        BigDecimal score = new BigDecimal(db.query(
                "SELECT COALESCE(SUM(CASE WHEN c.mode_points='INDICATEUR' THEN "
                        + "COALESCE((SELECT SUM(n.points) FROM note n JOIN indicateur i "
                        + "ON n.cible='I:'||c.id||':'||i.id "
                        + "WHERE n.copie_id=? AND i.critere_id=COALESCE(c.rubrique_id,c.id)),0) "
                        + "ELSE COALESCE((SELECT n.points FROM note n WHERE n.copie_id=? "
                        + "AND n.cible='C:'||c.id),0) END),0) total "
                        + "FROM critere c WHERE c.evaluation_id=?",
                copy.id(), copy.id(), evaluation).get(0).get("total").toString());
        BigDecimal deduction = new BigDecimal(db.query(
                "SELECT COALESCE(SUM(COALESCE(dc.perte_override,d.perte)),0) total "
                        + "FROM deduction_choisie dc JOIN deduction d ON d.id=dc.deduction_id "
                        + "WHERE dc.copie_id=?", copy.id()).get(0).get("total").toString());
        BigDecimal maximum = new BigDecimal(db.query(
                "SELECT COALESCE(SUM(ponderation),0) total FROM critere WHERE evaluation_id=?",
                evaluation).get(0).get("total").toString());
        BigDecimal total = score.subtract(deduction);
        String label = "Note totale : " + formatNumber(total) + " points";
        if (maximum.signum() > 0 && maximum.compareTo(BigDecimal.valueOf(100)) != 0) {
            BigDecimal percentage = total.multiply(BigDecimal.valueOf(100))
                    .divide(maximum, 1, RoundingMode.HALF_UP).stripTrailingZeros();
            label += " (" + formatNumber(percentage) + " %)";
        }
        copyTotal.setText(label);
    }

    private static String formatLoss(Object loss) {
        return "(" + new BigDecimal(loss.toString()).abs().negate().stripTrailingZeros().toPlainString() + ")";
    }

    /** Enregistre le signalement sans modifier les notes ou les choix de correction. */
    @FXML private void changePlagiarism() {
        safe(() -> {
            Row copy = main.selectedCopy();
            id(copy, "Sélectionnez une copie.");
            try {
                if (db.execute("UPDATE copie SET plagiat=? WHERE id=? AND evaluation_id=?",
                        plagiarismCheckBox.isSelected() ? 1 : 0, copy.id(), main.evaluationId()) != 1) {
                    throw new IllegalStateException("La copie sélectionnée est introuvable.");
                }
            } catch (SQLException | IllegalStateException exception) {
                plagiarismCheckBox.setSelected(number(copy.data(), "plagiat") != 0);
                throw exception;
            }
            main.refreshCopyStatus();
            loadCopyTotal(main.selectedCopy(), main.evaluationId());
        });
    }

    /** Crée un commentaire réutilisable pour le critère affiché. */
    @FXML private void addComment() { safe(this::createComment); }
    /** Modifie le modèle de commentaire sélectionné. */
    @FXML private void editComment() { safe(this::modifyComment); }
    /** Supprime le modèle sélectionné et ses utilisations dans toutes les copies. */
    @FXML private void deleteComment() { safe(this::removeComment); }
    /** Active ou retire le commentaire pour la copie courante. */
    @FXML private void toggleComment() {
        safe(() -> changeCommentSelection(comments.getSelectionModel().getSelectedItem()));
    }
    /** Ouvre la saisie d'une perte propre à cette copie. */
    @FXML private void overrideComment() { safe(this::customizeCommentLoss); }
    /** Copie le texte du commentaire sélectionné avec la perte qui s'applique à cette copie. */
    @FXML private void copyComment() { safe(this::copySelectedComment); }
    /** Crée un commentaire réutilisable dans la catégorie distincte des déductions. */
    @FXML private void addDeduction() { safe(this::createDeduction); }
    /** Modifie un modèle de déduction partagé par l'évaluation. */
    @FXML private void editDeduction() { safe(this::modifyDeduction); }
    /** Supprime un modèle de déduction et ses utilisations dans toutes les copies. */
    @FXML private void deleteDeduction() { safe(this::removeDeduction); }
    /** Active ou retire une déduction pour la copie courante. */
    @FXML private void toggleDeduction() {
        safe(() -> changeDeductionSelection(deductions.getSelectionModel().getSelectedItem()));
    }
    /** Ouvre la saisie d'une perte de déduction propre à cette copie. */
    @FXML private void overrideDeduction() { safe(this::customizeDeductionLoss); }
    /** Ouvre la fenêtre de gestion des déductions de la copie sélectionnée. */
    @FXML private void manageDeductions() { safe(this::showDeductions); }
    /** Applique la note maximale et sélectionne les blocs maximaux du critère courant. */
    @FXML private void quickCorrectCriterion() { safe(this::applyMaximumCorrection); }
    /** Sélectionne la copie précédente dans la liste. */
    @FXML private void previousCopy() { selectAdjacentCopy(-1); }
    /** Sélectionne la copie suivante dans la liste. */
    @FXML private void nextCopy() { selectAdjacentCopy(1); }

    private void selectAdjacentCopy(int offset) {
        int index = gradingCopy.getSelectionModel().getSelectedIndex() + offset;
        if (index >= 0 && index < gradingCopy.getItems().size()) {
            gradingCopy.getSelectionModel().select(index);
        }
    }

    /** Affiche les déductions dans une fenêtre modale rattachée à l'application. */
    private void showDeductions() throws Exception {
        Row copy = main.selectedCopy();
        id(copy, "Sélectionnez une copie.");
        loadDeductions(copy, main.evaluationId());
        if (deductionsDialog == null) {
            Dialog<Void> dialog = new Dialog<>();
            UiStyles.apply(dialog.getDialogPane());
            dialog.initOwner(stage);
            dialog.setTitle("Déductions");
            dialog.setHeaderText("Déductions de la copie sélectionnée");
            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            if (!(deductionsPane.getParent() instanceof VBox parent)) {
                throw new IllegalStateException("La fenêtre de déductions ne peut pas être initialisée.");
            }
            parent.getChildren().remove(deductionsPane);
            deductionsPane.setVisible(true);
            deductionsPane.setManaged(true);
            dialog.getDialogPane().setContent(deductionsPane);
            deductionsDialog = dialog;
        }
        deductionsDialog.showAndWait();
    }

    /** Bascule le choix du bloc pour la copie sans modifier les commentaires du critère. */
    private void toggleBlockSelection(Row block) throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        id(criterion, "Sélectionnez un critère.");
        id(block, "Sélectionnez un bloc.");
        id(copy, "Sélectionnez une copie.");
        if (number(block.data(), "critere_id") != rubricId(criterion)) {
            throw new IllegalArgumentException("Le bloc ne correspond pas au critère sélectionné.");
        }
        long seriesId = number(block.data(), "serie_id");
        boolean remove = number(block.data(), "selected") != 0;

        db.beginTransaction();
        try {
            if (remove) {
                db.execute("DELETE FROM choix WHERE copie_id=? AND critere_id=? AND bloc_id=?",
                        copy.id(), criterion.id(), block.id());
            } else {
                db.execute("DELETE FROM choix WHERE copie_id=? AND serie_id=?", copy.id(), seriesId);
                db.execute("INSERT OR IGNORE INTO choix(copie_id,critere_id,bloc_id,serie_id) VALUES(?,?,?,?)",
                        copy.id(), criterion.id(), block.id(), seriesId);
            }
            db.commit();
        } catch (Exception exception) {
            try {
                db.rollback();
            } catch (Exception rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        } finally {
            db.endTransaction();
        }
        refresh();
        main.refreshSummary();
    }

    /** Ajoute un commentaire et sa perte commune au critère sélectionné. */
    private void createComment() throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        id(criterion, "Sélectionnez un critère.");
        Optional<List<String>> fields = form("Nouveau commentaire réutilisable",
                new String[]{"Texte du commentaire", "Perte commune"},
                values -> notBlank(values.get(0)) && validDecimal(values.get(1), true),
                "Le texte est obligatoire et la perte doit être un nombre positif ou nul.", "", "0");
        if (fields.isEmpty()) return;
        db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)", rubricId(criterion),
                required(fields.get().get(0), "Le texte"), decimal(fields.get().get(1), true));
        loadComments();
    }

    /** Modifie un commentaire commun après confirmation de son effet sur les autres copies. */
    private void modifyComment() throws Exception {
        Row comment = comments.getSelectionModel().getSelectedItem();
        id(comment, "Sélectionnez un commentaire.");
        Optional<List<String>> fields = form("Modifier le commentaire commun",
                new String[]{"Texte du commentaire", "Perte commune"},
                values -> notBlank(values.get(0)) && validDecimal(values.get(1), true),
                "Le texte est obligatoire et la perte doit être un nombre positif ou nul.",
                text(comment.data(), "texte"), text(comment.data(), "perte"));
        if (fields.isEmpty()) return;
        if (!confirm("Modifier le modèle",
                "Cette modification s'applique à toutes les copies utilisant ce commentaire, sauf les pertes personnalisées. Continuer ?")) return;
        db.execute("UPDATE commentaire SET texte=?,perte=? WHERE id=?",
                required(fields.get().get(0), "Le texte"), decimal(fields.get().get(1), true), comment.id());
        loadComments();
    }

    /** Supprime le commentaire sélectionné et les personnalisations liées dans une transaction. */
    private void removeComment() throws Exception {
        Row comment = comments.getSelectionModel().getSelectedItem();
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        id(comment, "Sélectionnez un commentaire.");
        id(criterion, "Sélectionnez un critère.");
        if (number(comment.data(), "critere_id") != rubricId(criterion)) {
            throw new IllegalArgumentException("Le commentaire ne correspond pas au critère sélectionné.");
        }
        long uses = ((Number) db.query("SELECT COUNT(*) AS total FROM commentaire_choisi WHERE commentaire_id=?",
                comment.id()).get(0).get("total")).longValue();
        String copies = uses == 1 ? "copie" : "copies";
        if (!confirm("Supprimer le modèle",
                "Le commentaire « " + text(comment.data(), "texte") + " » et ses utilisations dans "
                        + uses + " " + copies + " seront supprimés définitivement. Continuer ?")) return;

        db.beginTransaction();
        try {
            db.execute("DELETE FROM commentaire_choisi WHERE commentaire_id=?", comment.id());
            db.execute("DELETE FROM commentaire WHERE id=? AND critere_id=?", comment.id(), criterion.id());
            db.commit();
        } catch (Exception exception) {
            try {
                db.rollback();
            } catch (Exception rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        } finally {
            db.endTransaction();
        }
        loadComments();
    }

    /** Active ou retire le commentaire pour la copie, indépendamment des blocs choisis. */
    private void changeCommentSelection(Row comment) throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        id(comment, "Sélectionnez un commentaire.");
        id(criterion, "Sélectionnez un critère.");
        id(copy, "Sélectionnez une copie.");
        if (number(comment.data(), "critere_id") != rubricId(criterion)) {
            throw new IllegalArgumentException("Le commentaire ne correspond pas au critère sélectionné.");
        }
        if (comment.data().get("selected") != null) {
            db.execute("DELETE FROM commentaire_choisi WHERE copie_id=? AND critere_id=? AND commentaire_id=?",
                    copy.id(), criterion.id(), comment.id());
        } else {
            db.insert("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                    copy.id(), criterion.id(), comment.id());
        }
        loadComments();
    }

    /** Définit une perte locale ou rétablit la valeur commune si la saisie est vide. */
    private void customizeCommentLoss() throws Exception {
        Row comment = comments.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        id(comment, "Sélectionnez un commentaire.");
        id(copy, "Sélectionnez une copie.");
        if (comment.data().get("selected") == null) throw new IllegalArgumentException("Activez d'abord ce commentaire.");
        Optional<List<String>> fields = form("Perte personnalisée pour cette copie",
                new String[]{"Perte (vide pour rétablir la valeur commune)"},
                values -> values.get(0).isBlank() || validDecimal(values.get(0), true),
                "La perte doit être vide ou être un nombre positif ou nul.", text(comment.data(), "perte_override"));
        if (fields.isEmpty()) return;
        String value = fields.get().get(0).trim();
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        id(criterion, "Sélectionnez un critère.");
        db.execute("UPDATE commentaire_choisi SET perte_override=? "
                        + "WHERE copie_id=? AND critere_id=? AND commentaire_id=?",
                value.isEmpty() ? null : decimal(value, true), copy.id(), criterion.id(), comment.id());
        loadComments();
    }

    /** Copie le libellé de perte et le texte du commentaire sélectionné. */
    private void copySelectedComment() {
        Row comment = comments.getSelectionModel().getSelectedItem();
        id(comment, "Sélectionnez un commentaire.");
        Object loss = comment.data().get("perte_override") == null
                ? comment.data().get("perte") : comment.data().get("perte_override");
        ClipboardContent content = new ClipboardContent();
        content.putString(formatLoss(loss) + " " + text(comment.data(), "texte"));
        if (!Clipboard.getSystemClipboard().setContent(content)) {
            throw new IllegalStateException("Impossible de copier le commentaire dans le presse-papiers.");
        }
    }

    /** Crée un commentaire de déduction réutilisable dans l'évaluation courante. */
    private void createDeduction() throws Exception {
        long evaluation = main.evaluationId();
        Optional<List<String>> fields = form("Nouvelle déduction réutilisable",
                new String[]{"Texte de la déduction", "Perte commune"},
                values -> notBlank(values.get(0)) && validDecimal(values.get(1), true),
                "Le texte est obligatoire et la perte doit être un nombre positif ou nul.", "", "0");
        if (fields.isEmpty()) return;
        db.insert("INSERT INTO deduction(evaluation_id,texte,perte) VALUES(?,?,?)",
                evaluation, required(fields.get().get(0), "Le texte"), decimal(fields.get().get(1), true));
        loadDeductions(main.selectedCopy(), evaluation);
    }

    /** Modifie une déduction commune après confirmation de son effet sur les autres copies. */
    private void modifyDeduction() throws Exception {
        Row deduction = deductions.getSelectionModel().getSelectedItem();
        id(deduction, "Sélectionnez une déduction.");
        Optional<List<String>> fields = form("Modifier la déduction commune",
                new String[]{"Texte de la déduction", "Perte commune"},
                values -> notBlank(values.get(0)) && validDecimal(values.get(1), true),
                "Le texte est obligatoire et la perte doit être un nombre positif ou nul.",
                text(deduction.data(), "texte"), text(deduction.data(), "perte"));
        if (fields.isEmpty()) return;
        if (!confirm("Modifier le modèle",
                "Cette modification s'applique à toutes les copies utilisant cette déduction, sauf les pertes personnalisées. Continuer ?")) return;
        db.execute("UPDATE deduction SET texte=?,perte=? WHERE id=? AND evaluation_id=?",
                required(fields.get().get(0), "Le texte"), decimal(fields.get().get(1), true),
                deduction.id(), main.evaluationId());
        loadDeductions(main.selectedCopy(), main.evaluationId());
        loadCopyTotal(main.selectedCopy(), main.evaluationId());
        main.refreshSummary();
    }

    /** Supprime la déduction sélectionnée et ses personnalisations liées dans une transaction. */
    private void removeDeduction() throws Exception {
        Row deduction = deductions.getSelectionModel().getSelectedItem();
        id(deduction, "Sélectionnez une déduction.");
        long evaluation = main.evaluationId();
        long uses = ((Number) db.query(
                "SELECT COUNT(*) AS total FROM deduction_choisie WHERE deduction_id=?", deduction.id())
                .get(0).get("total")).longValue();
        String copies = uses == 1 ? "copie" : "copies";
        if (!confirm("Supprimer le modèle",
                "La déduction « " + text(deduction.data(), "texte") + " » et ses utilisations dans "
                        + uses + " " + copies + " seront supprimées définitivement. Continuer ?")) return;

        db.beginTransaction();
        try {
            db.execute("DELETE FROM deduction_choisie WHERE deduction_id=?", deduction.id());
            db.execute("DELETE FROM deduction WHERE id=? AND evaluation_id=?", deduction.id(), evaluation);
            db.commit();
        } catch (Exception exception) {
            try {
                db.rollback();
            } catch (Exception rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        } finally {
            db.endTransaction();
        }
        loadDeductions(main.selectedCopy(), evaluation);
        loadCopyTotal(main.selectedCopy(), evaluation);
        main.refreshSummary();
    }

    /** Active ou retire une déduction pour la copie courante. */
    private void changeDeductionSelection(Row deduction) throws Exception {
        Row copy = main.selectedCopy();
        id(deduction, "Sélectionnez une déduction.");
        id(copy, "Sélectionnez une copie.");
        if (number(deduction.data(), "evaluation_id") != main.evaluationId()) {
            throw new IllegalArgumentException("La déduction ne correspond pas à l'évaluation sélectionnée.");
        }
        if (deduction.data().get("selected") != null) {
            db.execute("DELETE FROM deduction_choisie WHERE copie_id=? AND deduction_id=?",
                    copy.id(), deduction.id());
        } else {
            db.insert("INSERT INTO deduction_choisie(copie_id,deduction_id) VALUES(?,?)",
                    copy.id(), deduction.id());
        }
        loadDeductions(copy, main.evaluationId());
        loadCopyTotal(copy, main.evaluationId());
        main.refreshSummary();
    }

    /** Définit une perte locale ou rétablit la valeur commune de la déduction sélectionnée. */
    private void customizeDeductionLoss() throws Exception {
        Row deduction = deductions.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        id(deduction, "Sélectionnez une déduction.");
        id(copy, "Sélectionnez une copie.");
        if (deduction.data().get("selected") == null) {
            throw new IllegalArgumentException("Activez d'abord cette déduction.");
        }
        Optional<List<String>> fields = form("Perte personnalisée pour cette copie",
                new String[]{"Perte (vide pour rétablir la valeur commune)"},
                values -> values.get(0).isBlank() || validDecimal(values.get(0), true),
                "La perte doit être vide ou être un nombre positif ou nul.",
                text(deduction.data(), "perte_override"));
        if (fields.isEmpty()) return;
        String value = fields.get().get(0).trim();
        db.execute("UPDATE deduction_choisie SET perte_override=? WHERE copie_id=? AND deduction_id=?",
                value.isEmpty() ? null : decimal(value, true), copy.id(), deduction.id());
        loadDeductions(copy, main.evaluationId());
        loadCopyTotal(copy, main.evaluationId());
        main.refreshSummary();
    }

    /** Enregistre ou efface les points du critère dès que le champ est modifié. */
    private void saveCriterionPoints(String value) throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        id(criterion, "Sélectionnez un critère.");
        id(copy, "Sélectionnez une copie.");
        if (isIndicatorMode(criterion)) {
            throw new IllegalArgumentException("Les points de ce critère sont saisis par indicateur.");
        }
        if (value.isBlank()) {
            db.execute("DELETE FROM note WHERE copie_id=? AND cible=?", copy.id(), "C:" + criterion.id());
        } else {
            if (!validDecimal(value, true)) {
                throw new IllegalArgumentException("Les points doivent être un nombre positif ou nul.");
            }
            db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?) ON CONFLICT(copie_id,cible) DO UPDATE SET points=excluded.points",
                    copy.id(), "C:" + criterion.id(), decimal(value, true));
        }
        refreshing = true;
        try {
            loadCriteria(copy, main.evaluationId());
        } finally {
            refreshing = false;
        }
        loadCopyTotal(copy, main.evaluationId());
        main.refreshCopyStatus();
    }

    /** Convertit le pourcentage rapide choisi en points selon la pondération du critère. */
    private void applyQuickPoints(int percentage) {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        id(criterion, "Sélectionnez un critère.");
        if (isIndicatorMode(criterion)) {
            throw new IllegalArgumentException("Les points rapides sont disponibles en mode par critère.");
        }
        BigDecimal weight = new BigDecimal(criterion.data().get("ponderation").toString());
        BigDecimal points = weight.multiply(BigDecimal.valueOf(percentage))
                .divide(BigDecimal.valueOf(100), 1, RoundingMode.HALF_UP);
        criterionPoints.setText(formatNumber(points));
    }

    /** Attribue la note maximale et le bloc de niveau maximal de chaque série au critère courant. */
    private void applyMaximumCorrection() throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        id(criterion, "Sélectionnez un critère.");
        id(copy, "Sélectionnez une copie.");
        long rubricId = rubricId(criterion);
        List<Map<String, Object>> indicators = db.query(
                "SELECT id,ponderation FROM indicateur WHERE critere_id=? ORDER BY ordre,id", rubricId);
        if (isIndicatorMode(criterion)
                && indicators.stream().anyMatch(indicator -> indicator.get("ponderation") == null)) {
            throw new IllegalStateException(
                    "Définissez un maximum pour chaque indicateur avant d'utiliser la correction rapide.");
        }
        List<Map<String, Object>> series = db.query(
                "SELECT sb.id series_id,(SELECT b.id FROM bloc b JOIN niveau n ON n.id=b.niveau_id "
                        + "WHERE b.serie_id=sb.id ORDER BY "
                        + "CASE WHEN n.maximum IS NULL AND n.minimum IS NULL THEN 0 ELSE 1 END DESC,"
                        + "COALESCE(n.maximum,n.minimum) DESC,n.minimum DESC,n.id DESC,b.id DESC LIMIT 1) block_id "
                        + "FROM indicateur i JOIN serie_bloc sb ON sb.indicateur_id=i.id "
                        + "WHERE i.critere_id=? ORDER BY i.ordre,i.id,sb.ordre,sb.id",
                rubricId);

        db.beginTransaction();
        try {
            if (isIndicatorMode(criterion)) {
                for (Map<String, Object> indicator : indicators) {
                    long indicatorId = number(indicator, "id");
                    db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?) "
                                    + "ON CONFLICT(copie_id,cible) DO UPDATE SET points=excluded.points",
                            copy.id(), indicatorNoteTarget(criterion.id(), indicatorId),
                            indicator.get("ponderation"));
                }
            } else {
                db.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?) "
                                + "ON CONFLICT(copie_id,cible) DO UPDATE SET points=excluded.points",
                        copy.id(), "C:" + criterion.id(), criterion.data().get("ponderation"));
            }
            db.execute("DELETE FROM choix WHERE copie_id=? AND critere_id=?", copy.id(), criterion.id());
            for (Map<String, Object> seriesRow : series) {
                if (seriesRow.get("block_id") == null) continue;
                db.execute("INSERT INTO choix(copie_id,critere_id,bloc_id,serie_id) VALUES(?,?,?,?)",
                        copy.id(), criterion.id(), seriesRow.get("block_id"), seriesRow.get("series_id"));
            }
            db.commit();
        } catch (Exception exception) {
            try {
                db.rollback();
            } catch (Exception rollbackFailure) {
                exception.addSuppressed(rollbackFailure);
            }
            throw exception;
        } finally {
            db.endTransaction();
        }
        refresh();
        main.refreshCopyStatus();
        main.refreshSummary();
    }

    private void updateQuickPointButtons(Row criterion) {
        if (criterion == null) {
            quickPointButtons.forEach(button -> button.setText("—"));
            return;
        }
        BigDecimal weight = new BigDecimal(criterion.data().get("ponderation").toString());
        for (int index = 0; index < quickPointButtons.size(); index++) {
            int percentage = 100 - index * 10;
            BigDecimal points = weight.multiply(BigDecimal.valueOf(percentage))
                    .divide(BigDecimal.valueOf(100), 1, RoundingMode.HALF_UP);
            quickPointButtons.get(index).setText(formatNumber(points));
        }
    }

    /** Formate un point avec au plus une décimale et un séparateur indépendant de la locale. */
    private static String formatPoints(double value) {
        return formatNumber(value);
    }

}
