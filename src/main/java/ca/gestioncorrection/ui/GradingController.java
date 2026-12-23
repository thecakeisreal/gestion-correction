package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import ca.gestioncorrection.service.CorrectionTransfer;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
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
    /** Sélecteur de la copie en cours de correction. */
    @FXML private ComboBox<Row> gradingCopy;
    /** Liste des critères à corriger. */
    @FXML private ListView<Row> gradingCriteria;
    /** Liste des indicateurs du critère sélectionné. */
    @FXML private ListView<Row> gradingIndicators;
    /** Liste des séries de l'indicateur sélectionné. */
    @FXML private ListView<Row> gradingSeries;
    /** Liste des blocs de la série sélectionnée. */
    @FXML private ListView<Row> gradingBlocks;
    /** Commande de sélection de la série précédente. */
    @FXML private Button previousSeriesButton;
    /** Commande de sélection de la série suivante. */
    @FXML private Button nextSeriesButton;
    /** Liste des commentaires visibles liés à l'indicateur sélectionné. */
    @FXML private ListView<Row> comments;
    /** Liste des commentaires visibles liés au critère. */
    @FXML private ListView<Row> criterionComments;
    /** Liste des commentaires masqués liés au critère ou à l'indicateur. */
    @FXML private ListView<Row> hiddenComments;
    /** Option de création d'un commentaire commun à tous les indicateurs du critère. */
    @FXML private CheckBox criterionCommentScope;
    /** Liste des déductions de l'évaluation. */
    @FXML private ListView<Row> deductions;
    /** Conteneur des commandes de déduction. */
    @FXML private VBox deductionsPane;
    /** Conteneur de la saisie des points du critère. */
    @FXML private VBox criterionPointsPane;
    /** Conteneur des champs de points par indicateur. */
    @FXML private VBox indicatorPointsContainer;
    /** Champ de saisie des points du critère. */
    @FXML private TextField criterionPoints;
    /** Commande de correction maximale rapide. */
    @FXML private Button quickCorrectionButton;
    /** Message de validation des points du critère. */
    @FXML private Label criterionPointsHint;
    /** Message de validation des points des indicateurs. */
    @FXML private Label indicatorPointsHint;
    /** Affichage du total de la copie. */
    @FXML private Label copyTotal;
    /** Case de signalement de plagiat. */
    @FXML private CheckBox plagiarismCheckBox;
    /** Commande d'ajout d'un commentaire. */
    @FXML private Button addCommentButton;
    /** Commande de personnalisation de la perte d'un commentaire. */
    @FXML private Button overrideCommentButton;
    /** Commande d'application de la note suggérée. */
    @FXML private Button applySuggestionButton;
    /** Affichage des points suggérés pour le critère. */
    @FXML private Label suggestedPoints;
    /** Commande d'ajout d'une déduction. */
    @FXML private Button addDeductionButton;
    /** Commande de modification d'une déduction. */
    @FXML private Button editDeductionButton;
    /** Commande de suppression d'une déduction. */
    @FXML private Button deleteDeductionButton;
    /** Commande d'application ou de retrait d'une déduction. */
    @FXML private Button toggleDeductionButton;
    /** Commande de personnalisation de la perte d'une déduction. */
    @FXML private Button overrideDeductionButton;
    /** Commande d'ouverture des déductions. */
    @FXML private Button manageDeductionsButton;
    /** Commande de sélection de la copie précédente. */
    @FXML private Button previousCopyButton;
    /** Commande de sélection de la copie suivante. */
    @FXML private Button nextCopyButton;
    /** Commande de transfert de la correction vers une autre copie. */
    @FXML private Button transferCorrectionButton;
    /** Dialogue de gestion des déductions, lorsqu'il est ouvert. */
    private Dialog<Void> deductionsDialog;
    /** Champs de saisie des points indexés par identifiant d'indicateur. */
    private final Map<Long, TextField> indicatorPointFields = new LinkedHashMap<>();
    /** Suspend les réactions aux changements de sélection pendant un chargement. */
    private boolean refreshing;

    /** Crée le contrôleur instancié par le chargeur FXML. */
    public GradingController() {}

    /** Configure les sélections et les liaisons qui désactivent les actions indisponibles. */
    @Override
    void configure(MainController main, Database db, Stage stage) {
        super.configure(main, db, stage);
        UiStyles.tooltip(gradingCriteria, "Jaune : points non saisis.");
        UiStyles.tooltip(gradingBlocks, "Cliquez ou appuyez sur Entrée ou Espace pour retenir ou retirer; "
                + "les blocs retenus sont colorés et marqués ✓.");
        UiStyles.tooltip(comments, "Cochez un commentaire pour l'appliquer à la copie. "
                + "Les boutons de la ligne permettent de le masquer, le copier, le déplacer, le modifier ou le supprimer.");
        UiStyles.tooltip(criterionComments, "Commentaires liés au critère, communs à tous ses indicateurs.");
        UiStyles.tooltip(hiddenComments, "Commentaires masqués, toujours liés aux copies.");
        UiStyles.tooltip(applySuggestionButton, "Copier la pondération suggérée dans le champ de points.");
        UiStyles.tooltip(manageDeductionsButton, "Les déductions forment une catégorie distincte.");
        wrapRows(gradingCriteria, row -> false, row -> number(row.data(), "points_entered") == 0);
        wrapRows(gradingIndicators);
        wrapRows(gradingSeries);
        wrapRows(gradingBlocks, row -> number(row.data(), "selected") != 0);
        commentRows(comments);
        commentRows(criterionComments);
        commentRows(hiddenComments);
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
        BooleanBinding noComment = Bindings.createBooleanBinding(() -> selectedComment() == null,
                comments.getSelectionModel().selectedItemProperty(),
                criterionComments.getSelectionModel().selectedItemProperty(),
                hiddenComments.getSelectionModel().selectedItemProperty());
        BooleanBinding noDeduction = deductions.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding invalidCriterionPoints = Bindings.createBooleanBinding(
                () -> !criterionPoints.getText().isBlank() && !validDecimal(criterionPoints.getText(), true),
                criterionPoints.textProperty());
        BooleanBinding commentNotChosen = Bindings.createBooleanBinding(() -> {
            Row comment = selectedComment();
            return comment == null || comment.data().get("selected") == null;
        }, comments.getSelectionModel().selectedItemProperty(),
                criterionComments.getSelectionModel().selectedItemProperty(),
                hiddenComments.getSelectionModel().selectedItemProperty());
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
        criterionComments.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        hiddenComments.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        criterionCommentScope.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        deductions.disableProperty().bind(noEvaluation.or(noCopy));
        criterionPoints.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        indicatorPointsContainer.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        quickCorrectionButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        criterionPointsPane.visibleProperty().bind(indicatorMode.not());
        criterionPointsPane.managedProperty().bind(criterionPointsPane.visibleProperty());
        indicatorPointsContainer.visibleProperty().bind(indicatorMode);
        indicatorPointsContainer.managedProperty().bind(indicatorPointsContainer.visibleProperty());
        criterionPointsHint.visibleProperty().bind(invalidCriterionPoints);
        criterionPointsHint.managedProperty().bind(criterionPointsHint.visibleProperty());
        addCommentButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        overrideCommentButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion).or(noComment).or(commentNotChosen));
        applySuggestionButton.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        addDeductionButton.disableProperty().bind(noEvaluation.or(noCopy));
        editDeductionButton.disableProperty().bind(noEvaluation.or(noCopy).or(noDeduction));
        deleteDeductionButton.disableProperty().bind(noEvaluation.or(noCopy).or(noDeduction));
        toggleDeductionButton.disableProperty().bind(noEvaluation.or(noCopy).or(noDeduction));
        overrideDeductionButton.disableProperty().bind(
                noEvaluation.or(noCopy).or(noDeduction).or(deductionNotChosen));
        manageDeductionsButton.disableProperty().bind(noEvaluation.or(noCopy));
        previousCopyButton.disableProperty().bind(noEvaluation.or(noCopy).or(noPreviousCopy));
        nextCopyButton.disableProperty().bind(noEvaluation.or(noCopy).or(noNextCopy));
        transferCorrectionButton.disableProperty().bind(noEvaluation.or(noCopy)
                .or(Bindings.size(gradingCopy.getItems()).lessThan(2))
                .or(indicatorMode.not().and(invalidCriterionPoints))
                .or(indicatorMode.and(indicatorPointsHint.visibleProperty())));
        gradingCopy.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading() && !refreshing && !Objects.equals(main.selectedCopy(), newValue)) {
                main.selectCopy(newValue);
            }
        });
        gradingCriteria.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            updateSuggestedPoints(newValue);
            if (!main.isLoading() && !refreshing) safe(this::loadIndicators);
        });
        gradingIndicators.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading() && !refreshing) safe(this::changeIndicator);
        });
        gradingSeries.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading() && !refreshing) safe(this::loadBlocks);
        });
        gradingBlocks.setOnMouseClicked(this::handleBlockClick);
        gradingBlocks.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if ((event.getCode() == javafx.scene.input.KeyCode.ENTER
                    || event.getCode() == javafx.scene.input.KeyCode.SPACE)
                    && !event.isAltDown() && !event.isControlDown() && !event.isMetaDown()
                    && !main.isLoading() && !refreshing) {
                Row selected = gradingBlocks.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    event.consume();
                    safe(() -> toggleBlockSelection(selected));
                }
            }
        });
        comments.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue != null) {
                criterionComments.getSelectionModel().clearSelection();
                hiddenComments.getSelectionModel().clearSelection();
            }
        });
        criterionComments.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue != null) {
                comments.getSelectionModel().clearSelection();
                hiddenComments.getSelectionModel().clearSelection();
            }
        });
        hiddenComments.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue != null) {
                comments.getSelectionModel().clearSelection();
                criterionComments.getSelectionModel().clearSelection();
            }
        });
        deductions.setOnMouseClicked(this::handleDeductionClick);
        updateSuggestedPoints(gradingCriteria.getSelectionModel().getSelectedItem());
        criterionPoints.textProperty().addListener((observable, oldValue, newValue) -> {
            if (refreshing || main.isLoading() || gradingCriteria.getSelectionModel().getSelectedItem() == null
                    || main.selectedCopy() == null) return;
            if (newValue.isBlank() || validDecimal(newValue, true)) safe(() -> saveCriterionPoints(newValue));
        });
    }

    /**
     * Affiche l'option de portée seulement quand les points sont saisis par indicateur.
     * @param criterion critère corrigé
     */
    private void updateCommentScopeOption(Row criterion) {
        boolean indicatorMode = isIndicatorMode(criterion);
        criterionCommentScope.setVisible(indicatorMode);
        criterionCommentScope.setManaged(indicatorMode);
        if (!indicatorMode) criterionCommentScope.setSelected(false);
    }

    /**
     * Bascule le choix persistant quand l'utilisateur clique une cellule de bloc.
     * @param event événement de souris à traiter
     */
    private void handleBlockClick(MouseEvent event) {
        Row block = clickedRow(event);
        if (block != null) safe(() -> toggleBlockSelection(block));
    }

    /** Avance à la série suivante ou, après la dernière, au premier indicateur suivant. */
    @FXML private void nextSeries() { safe(() -> moveSeries(1)); }
    /** Recule à la série précédente ou, avant la première, au dernier indicateur précédent. */
    @FXML private void previousSeries() { safe(() -> moveSeries(-1)); }

    /**
     * Vérifie si une série est accessible dans la direction demandée.
     * @param direction direction positive pour avancer, négative pour reculer
     * @return {@code true} si une série adjacente existe
     */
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

    /**
     * Déplace la sélection dans l'ordre des séries et des indicateurs, sans toucher au critère.
     * @param direction direction positive pour avancer, négative pour reculer
     */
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

    /**
     * Réinitialise la série lorsque l'utilisateur change d'indicateur.
     * @throws Exception si le chargement des données échoue
     */
    private void changeIndicator() throws Exception {
        refreshing = true;
        try {
            gradingSeries.getSelectionModel().clearSelection();
        } finally {
            refreshing = false;
        }
        loadSeries();
    }

    /**
     * Bascule directement la déduction lorsque l'utilisateur clique sa ligne.
     * @param event événement de souris à traiter
     */
    private void handleDeductionClick(MouseEvent event) {
        Row deduction = clickedRow(event);
        if (deduction != null) safe(() -> changeDeductionSelection(deduction));
    }

    /**
     * Retourne la ligne activée par un clic primaire simple, ou {@code null} sinon.
     * @param event événement de souris à traiter
     * @return ligne cliquée, ou {@code null} si le clic n'active aucune ligne
     */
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

    /**
     * Met à jour la copie sans relancer la synchronisation des sélections.
     * @param copy copie à sélectionner, ou {@code null} pour vider la sélection
     */
    void selectCopy(Row copy) {
        refreshing = true;
        try {
            gradingCopy.setValue(copy);
        } finally {
            refreshing = false;
        }
    }

    /**
     * Recharge les critères et les notes de la copie sans calculer de points.
     * @throws Exception si le chargement des données échoue
     */
    void refresh() throws Exception {
        refresh(false);
    }

    /**
     * Recharge la copie sélectionnée et sélectionne son premier critère.
     * @throws Exception si le chargement des données échoue
     */
    void refreshAfterCopyChange() throws Exception {
        refresh(true);
    }

    /**
     * Recharge la correction et peut réinitialiser le critère sélectionné.
     * @param selectFirstCriterion indique si le premier critère doit être sélectionné
     * @throws Exception si le chargement des données échoue
     */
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
                criterionComments.getItems().clear();
                hiddenComments.getItems().clear();
                updateCommentScopeOption(null);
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

    /**
     * Recharge les critères et indique lesquels possèdent une note explicite pour cette copie.
     * @param copy copie corrigée
     * @param evaluation identifiant de l'évaluation
     * @throws Exception si le chargement des données échoue
     */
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
                        + "THEN 1 ELSE 0 END points_entered,"
                        + "MAX(0,c.ponderation-COALESCE((SELECT SUM(COALESCE(cc.perte_override,cm.perte)) "
                        + "FROM commentaire_choisi cc JOIN commentaire cm ON cm.id=cc.commentaire_id "
                        + "WHERE cc.copie_id=? AND cc.critere_id=c.id),0)) suggested_ponderation "
                        + "FROM critere c WHERE c.evaluation_id=? ORDER BY c.region,c.id",
                row -> (number(row, "selected") == 0 ? "○ " : "✓ ")
                        + (text(row, "region").isBlank() ? "" : text(row, "region") + " — ")
                        + text(row, "nom") + "\nPondération : " + formatPoints(
                        ((Number) row.get("ponderation")).doubleValue())
                        + (number(row, "points_entered") == 0 ? "\nPoints non saisis" : ""),
                copy.id(), copy.id(), copy.id(), copy.id(), evaluation));
        updateSuggestedPoints(gradingCriteria.getSelectionModel().getSelectedItem());
    }

    /**
     * Recharge les indicateurs du critère sélectionné puis le premier niveau de sélection disponible.
     * @throws Exception si le chargement des données échoue
     */
    private void loadIndicators() throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        if (criterion == null || copy == null) {
            refreshing = true;
            try {
                gradingIndicators.getItems().clear();
                gradingSeries.getItems().clear();
                gradingBlocks.getItems().clear();
                comments.getItems().clear();
                criterionComments.getItems().clear();
                hiddenComments.getItems().clear();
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

    /**
     * Retourne le critère propriétaire des indicateurs, séries et commentaires partagés.
     * @param criterion critère affiché
     * @return identifiant du critère portant les définitions partagées
     */
    private static long rubricId(Row criterion) {
        Object linkedId = criterion.data().get("rubrique_id");
        return linkedId instanceof Number number ? number.longValue() : criterion.id();
    }

    /**
     * Construit la clé d'une note d'indicateur propre à une occurrence de critère.
     * @param criterionId identifiant du critère
     * @param indicatorId identifiant de l'indicateur
     * @return clé de note propre au critère et à l'indicateur
     */
    private static String indicatorNoteTarget(long criterionId, long indicatorId) {
        return "I:" + criterionId + ":" + indicatorId;
    }

    /**
     * Recharge les séries de l'indicateur sélectionné et sélectionne la première si nécessaire.
     * @throws Exception si le chargement des données échoue
     */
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

    /**
     * Recharge les blocs de la série sélectionnée et marque celui choisi pour la copie.
     * @throws Exception si le chargement des données échoue
     */
    private void loadBlocks() throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row series = gradingSeries.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        if (criterion == null || copy == null) {
            refreshing = true;
            try {
                gradingBlocks.getItems().clear();
                comments.getItems().clear();
                criterionComments.getItems().clear();
                hiddenComments.getItems().clear();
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
                    return (number(row, "selected") == 0 ? "○ " : "✓ ")
                            + text(row, "niveau") + points + " : " + text(row, "texte");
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

    /**
     * Recharge les commentaires du critère et de l'indicateur sélectionné ainsi que leur sélection pour la copie.
     * @throws Exception si le chargement des données échoue
     */
    private void loadComments() throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        if (criterion == null || copy == null) {
            comments.getItems().clear();
            criterionComments.getItems().clear();
            hiddenComments.getItems().clear();
            updateCommentScopeOption(criterion);
            return;
        }
        List<Row> allComments = rows(
                "SELECT c.*,cc.copie_id selected,cc.perte_override FROM commentaire c "
                        + "LEFT JOIN commentaire_choisi cc ON cc.commentaire_id=c.id "
                        + "AND cc.copie_id=? AND cc.critere_id=? "
                        + "WHERE c.critere_id=? AND (c.indicateur_id IS NULL OR c.indicateur_id=?) ORDER BY c.id",
                row -> formatLoss(row.get("perte_override") == null
                                ? row.get("perte") : row.get("perte_override"))
                        + " " + text(row, "texte"),
                copy.id(), criterion.id(), rubricId(criterion),
                gradingIndicators.getSelectionModel().getSelectedItem() == null
                        ? null : gradingIndicators.getSelectionModel().getSelectedItem().id());
        updateCommentScopeOption(criterion);
        setRows(comments, allComments.stream()
                .filter(row -> row.data().get("indicateur_id") != null && number(row.data(), "masque") == 0)
                .toList());
        setRows(criterionComments, allComments.stream()
                .filter(row -> row.data().get("indicateur_id") == null && number(row.data(), "masque") == 0)
                .toList());
        setRows(hiddenComments, allComments.stream().filter(row -> number(row.data(), "masque") != 0).toList());
        refreshCriterionSuggestions(copy);
    }

    /**
     * Recharge les pondérations suggérées sans déclencher à nouveau le chargement du critère.
     * @param copy copie dont les suggestions sont recalculées
     * @throws Exception si le chargement des données échoue
     */
    private void refreshCriterionSuggestions(Row copy) throws Exception {
        boolean wasRefreshing = refreshing;
        refreshing = true;
        try {
            loadCriteria(copy, main.evaluationId());
        } finally {
            refreshing = wasRefreshing;
        }
    }

    /**
     * Retourne le commentaire sélectionné dans l'une des deux zones de commentaires.
     * @return commentaire sélectionné, ou {@code null} si aucun ne l'est
     */
    private Row selectedComment() {
        Row selected = comments.getSelectionModel().getSelectedItem();
        if (selected == null) selected = criterionComments.getSelectionModel().getSelectedItem();
        return selected == null ? hiddenComments.getSelectionModel().getSelectedItem() : selected;
    }

    /**
     * Affiche chaque commentaire avec sa case d'application à la copie et ses actions de ligne.
     * Les actions sont sur la ligne pour agir sur le bon commentaire; un clic sur la ligne ne fait que la sélectionner.
     * @param list liste de commentaires dont les cellules doivent être configurées
     */
    private void commentRows(ListView<Row> list) {
        PseudoClass chosenState = PseudoClass.getPseudoClass("chosen");
        list.setCellFactory(view -> new ListCell<>() {
            private final CheckBox chosen = new CheckBox();
            private final Label content = new Label();
            private final Button visibility = commentAction("comment-visibility-button");
            private final Button copy = commentAction("comment-copy-button");
            private final Button move = commentAction("comment-move-button");
            private final Button edit = commentAction("comment-edit-button");
            private final Button delete = commentAction("comment-delete-button");
            private final HBox actions = new HBox(4, visibility, copy, move, edit, delete);
            private final HBox line = new HBox(8, chosen, content, actions);
            private final Tooltip visibilityTip = new Tooltip();

            {
                visibilityTip.setWrapText(true);
                visibilityTip.setMaxWidth(360);
                visibility.setTooltip(visibilityTip);
                content.setWrapText(true);
                content.setMinWidth(0);
                content.textFillProperty().bind(textFillProperty());
                HBox.setHgrow(content, Priority.ALWAYS);
                line.setAlignment(Pos.TOP_LEFT);
                actions.setAlignment(Pos.TOP_RIGHT);
                actions.setMinWidth(Region.USE_PREF_SIZE);
                line.prefWidthProperty().bind(widthProperty().subtract(24));
                // Une largeur explicite est nécessaire pour que la hauteur de la cellule suive le retour à la ligne.
                content.prefWidthProperty().bind(Bindings.max(60,
                        widthProperty().subtract(chosen.widthProperty()).subtract(actions.widthProperty())
                                .subtract(48)));
                setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                copy.setText("⧉");
                move.setText("↗");
                edit.setText("⚙");
                delete.setText("✕");
                copy.setAccessibleText("Copier le commentaire");
                move.setAccessibleText("Déplacer le commentaire");
                edit.setAccessibleText("Modifier le commentaire");
                delete.setAccessibleText("Supprimer le commentaire");
                UiStyles.tooltip(copy, "Copier le texte et la perte du commentaire pour cette copie.");
                UiStyles.tooltip(move, "Déplacer le commentaire vers un autre critère ou indicateur.");
                UiStyles.tooltip(edit, "Modifier le commentaire pour toutes les copies.");
                UiStyles.tooltip(delete, "Supprimer le commentaire de toutes les copies.");
                chosen.setOnAction(event -> {
                    Row row = getItem();
                    if (row != null) {
                        list.getSelectionModel().select(row);
                        safe(() -> changeCommentSelection(row));
                    }
                    syncChosen();
                });
                visibility.setOnAction(event -> runForRow(GradingController.this::changeCommentVisibility));
                copy.setOnAction(event -> runForRow(GradingController.this::copyComment));
                move.setOnAction(event -> runForRow(GradingController.this::moveComment));
                edit.setOnAction(event -> runForRow(GradingController.this::modifyComment));
                delete.setOnAction(event -> runForRow(GradingController.this::removeComment));
            }

            private void runForRow(CommentAction action) {
                Row row = getItem();
                if (row == null) return;
                list.getSelectionModel().select(row);
                safe(() -> action.run(row));
            }

            /** Restaure l'état de la case si l'enregistrement a échoué. */
            private void syncChosen() {
                Row row = getItem();
                chosen.setSelected(row != null && row.data().get("selected") != null);
            }

            @Override
            protected void updateItem(Row row, boolean empty) {
                super.updateItem(row, empty);
                if (empty || row == null) {
                    setGraphic(null);
                } else {
                    boolean hidden = number(row.data(), "masque") != 0;
                    content.setText(row.toString());
                    syncChosen();
                    chosen.setAccessibleText("Appliquer à la copie : " + row);
                    visibility.setText(hidden ? "▲" : "▼");
                    visibility.setAccessibleText(hidden ? "Réafficher le commentaire" : "Masquer le commentaire");
                    visibilityTip.setText(hidden
                            ? "Réafficher parmi les commentaires associés."
                            : "Masquer : le commentaire reste lié aux copies, exporté et compté dans les statistiques.");
                    setGraphic(line);
                }
                pseudoClassStateChanged(chosenState, !empty && row != null && row.data().get("selected") != null);
            }
        });
    }

    /**
     * Crée un petit bouton d'action de ligne.
     * @param styleClass classe CSS du bouton
     * @return bouton configuré pour une action de ligne
     */
    private static Button commentAction(String styleClass) {
        Button button = new Button();
        button.getStyleClass().addAll("icon-button", styleClass);
        button.setFocusTraversable(true);
        return button;
    }

    /** Action appliquée à la ligne de commentaire dont le bouton a été activé. */
    @FunctionalInterface
    private interface CommentAction {
    /**
     * Exécute l'action pour le commentaire fourni.
     * @param comment commentaire concerné
         * @throws Exception si l'action sur le commentaire échoue
     */
        void run(Row comment) throws Exception;
    }

    /**
     * Affiche une saisie distincte pour chaque indicateur lorsque ce mode est actif.
     * @param criterion critère corrigé
     * @param copy copie corrigée
     * @throws Exception si le chargement des données échoue
     */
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
                String labelText = indicatorWeight == null
                        ? text(indicator, "texte")
                        : "(" + formatNumber(indicatorWeight) + ") " + text(indicator, "texte");
                Label label = new Label(labelText);
                label.setWrapText(true);
                TextField points = new TextField(indicator.get("points") == null ? ""
                        : formatPoints(((Number) indicator.get("points")).doubleValue()));
                points.setPromptText("Points");
                points.setPrefColumnCount(4);
                points.setMinWidth(64);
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

    /**
     * Enregistre les points d'un indicateur sans dépasser la pondération du critère.
     * @param indicatorId identifiant de l'indicateur
     * @param value texte des points à enregistrer, ou texte vide pour les effacer
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Affiche un message de validation sous les champs de points des indicateurs.
     * @param message message de validation à afficher
     */
    private void showIndicatorPointsHint(String message) {
        indicatorPointsHint.setText(message);
        indicatorPointsHint.setVisible(true);
        indicatorPointsHint.setManaged(true);
    }

    /**
     * Indique si les points du critère courant sont saisis par indicateur.
     * @param criterion critère à vérifier
     * @return {@code true} si les points sont saisis par indicateur
     */
    private static boolean isIndicatorMode(Row criterion) {
        return criterion != null && "INDICATEUR".equals(text(criterion.data(), "mode_points"));
    }

    /**
     * Recharge les commentaires de déduction communs et leur sélection pour la copie.
     * @param copy copie corrigée
     * @param evaluation identifiant de l'évaluation
     * @throws Exception si le chargement des données échoue
     */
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

    /**
     * Calcule la note nette et son pourcentage lorsque la grille n'est pas sur 100 points.
     * @param copy copie corrigée
     * @param evaluation identifiant de l'évaluation
     * @throws Exception si le chargement des données échoue
     */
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

    /**
     * Formate une perte comme une valeur négative entre parenthèses.
     * @param loss perte numérique à afficher
     * @return perte formatée
     */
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
    /** Ouvre la saisie d'une perte propre à cette copie. */
    @FXML private void overrideComment() { safe(this::customizeCommentLoss); }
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
    /** Ouvre le transfert de la correction de la copie sélectionnée. */
    @FXML private void transferCorrection() { safe(this::showCorrectionTransfer); }

    /**
     * Choisit la destination et demande confirmation avant de remplacer sa correction éventuelle.
     * @throws Exception si la lecture, le transfert ou le rechargement échoue
     */
    private void showCorrectionTransfer() throws Exception {
        Row source = main.selectedCopy();
        id(source, "Sélectionnez une copie.");
        Dialog<ButtonType> dialog = new Dialog<>();
        UiStyles.apply(dialog.getDialogPane());
        dialog.initOwner(stage);
        dialog.setTitle("Transférer la correction");
        dialog.setHeaderText("Transférer la correction vers une autre copie");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        ComboBox<Row> destination = new ComboBox<>();
        destination.setId("transferDestination");
        destination.setPromptText("Sélectionnez une copie");
        destination.setMaxWidth(Double.MAX_VALUE);
        destination.getItems().setAll(main.copies().stream().filter(copy -> copy.id() != source.id()).toList());
        CheckBox reset = new CheckBox("Réinitialiser la copie courante après le transfert");
        reset.setId("resetSourceCorrection");
        reset.setSelected(true);
        Label explanation = new Label("Les points, blocs, commentaires et déductions sélectionnés seront transférés. "
                + "Le signalement de plagiat reste propre à chaque copie.");
        explanation.setWrapText(true);
        dialog.getDialogPane().setContent(new VBox(8, explanation, destination, reset));
        dialog.getDialogPane().lookupButton(ButtonType.OK).disableProperty()
                .bind(destination.valueProperty().isNull());
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        Row target = destination.getValue();
        CorrectionTransfer transfer = new CorrectionTransfer(db);
        boolean replace = transfer.hasCorrection(target.id());
        if (replace && !confirm("Remplacer la correction",
                "La copie destinataire contient déjà une correction. Voulez-vous la remplacer ?")) return;
        transfer.transfer(source.id(), target.id(), reset.isSelected(), replace);
        main.refreshCopyStatus();
        refresh();
    }

    /**
     * Sélectionne la copie située à un décalage de la sélection courante.
     * @param offset décalage dans la liste des copies
     */
    private void selectAdjacentCopy(int offset) {
        int index = gradingCopy.getSelectionModel().getSelectedIndex() + offset;
        if (index >= 0 && index < gradingCopy.getItems().size()) {
            gradingCopy.getSelectionModel().select(index);
        }
    }

    /**
     * Affiche les déductions dans une fenêtre modale rattachée à l'application.
     * @throws Exception si le chargement des données échoue
     */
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

    /**
     * Bascule le choix du bloc pour la copie sans modifier les commentaires du critère.
     * @param block bloc dont le choix doit être basculé
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Ajoute un commentaire et sa perte commune au critère sélectionné.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void createComment() throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        id(criterion, "Sélectionnez un critère.");
        Row indicator = gradingIndicators.getSelectionModel().getSelectedItem();
        boolean criterionScope = criterionCommentScope.isSelected();
        if (!criterionScope) id(indicator, "Sélectionnez un indicateur pour lier le commentaire.");
        Optional<List<String>> fields = form("Nouveau commentaire réutilisable",
                new String[]{"Texte du commentaire", "Perte commune"},
                values -> notBlank(values.get(0)) && validDecimal(values.get(1), true),
                "Le texte est obligatoire et la perte doit être un nombre positif ou nul.", "", "0");
        if (fields.isEmpty()) return;
        db.insert("INSERT INTO commentaire(critere_id,indicateur_id,texte,perte) VALUES(?,?,?,?)",
                rubricId(criterion), criterionScope ? null : indicator.id(),
                required(fields.get().get(0), "Le texte"), decimal(fields.get().get(1), true));
        loadComments();
    }

    /**
     * Modifie un commentaire commun après confirmation de son effet sur les autres copies.
     * @param comment commentaire concerné
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void modifyComment(Row comment) throws Exception {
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

    /**
     * Supprime le commentaire indiqué et les personnalisations liées dans une transaction.
     * @param comment commentaire concerné
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void removeComment(Row comment) throws Exception {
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
            db.execute("DELETE FROM commentaire WHERE id=? AND critere_id=?",
                    comment.id(), rubricId(criterion));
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

    /**
     * Active ou retire le commentaire pour la copie, indépendamment des blocs choisis.
     * @param comment commentaire concerné
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Masque ou réaffiche un commentaire sans toucher à ses sélections par copie.
     * @param comment commentaire concerné
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void changeCommentVisibility(Row comment) throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        id(comment, "Sélectionnez un commentaire.");
        id(criterion, "Sélectionnez un critère.");
        if (number(comment.data(), "critere_id") != rubricId(criterion)) {
            throw new IllegalArgumentException("Le commentaire ne correspond pas au critère sélectionné.");
        }
        boolean wasHidden = number(comment.data(), "masque") != 0;
        db.execute("UPDATE commentaire SET masque=? WHERE id=?", wasHidden ? 0 : 1, comment.id());
        loadComments();
        ListView<Row> destination = wasHidden
                ? comment.data().get("indicateur_id") == null ? criterionComments : comments
                : hiddenComments;
        destination.getItems().stream().filter(row -> row.id() == comment.id()).findFirst()
                .ifPresent(destination.getSelectionModel()::select);
    }

    /**
     * Définit une perte locale ou rétablit la valeur commune si la saisie est vide.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void customizeCommentLoss() throws Exception {
        Row comment = selectedComment();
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

    /**
     * Copie le texte du commentaire et la perte qui s'applique à la copie courante.
     * @param comment commentaire à copier
     */
    private void copyComment(Row comment) {
        id(comment, "Sélectionnez un commentaire.");
        Object loss = comment.data().get("perte_override") == null
                ? comment.data().get("perte") : comment.data().get("perte_override");
        ClipboardContent content = new ClipboardContent();
        content.putString(formatLoss(loss) + " " + text(comment.data(), "texte"));
        if (!Clipboard.getSystemClipboard().setContent(content)) {
            throw new IllegalStateException("Impossible de copier le commentaire dans le presse-papiers.");
        }
    }

    /**
     * Déplace un commentaire inutilisé vers la portée de critère ou d'indicateur choisie.
     * @param comment commentaire à déplacer
     * @throws Exception si le commentaire est utilisé ou si la lecture ou la mise à jour échoue
     */
    private void moveComment(Row comment) throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        id(comment, "Sélectionnez un commentaire.");
        id(criterion, "Sélectionnez un critère.");
        long source = rubricId(criterion);
        if (number(comment.data(), "critere_id") != source) {
            throw new IllegalArgumentException("Le commentaire ne correspond pas au critère sélectionné.");
        }
        if (!db.query("SELECT 1 FROM commentaire_choisi WHERE commentaire_id=? LIMIT 1", comment.id()).isEmpty()) {
            throw new IllegalStateException("Ce commentaire est déjà appliqué à une ou plusieurs copies. "
                    + "Retirez ses sélections avant de le déplacer.");
        }

        long evaluation = main.evaluationId();
        List<Map<String, Object>> rows = db.query(
                "SELECT c.id,c.region,c.nom,COALESCE(c.rubrique_id,c.id) AS destination_rubric,"
                        + "i.id AS indicator_id,i.texte AS indicator_text "
                        + "FROM critere c JOIN critere r ON r.id=COALESCE(c.rubrique_id,c.id) "
                        + "AND r.evaluation_id=c.evaluation_id "
                        + "LEFT JOIN indicateur i ON i.critere_id=r.id "
                        + "WHERE c.evaluation_id=? ORDER BY c.region,c.id,i.ordre,i.id",
                evaluation);
        List<Row> destinations = new ArrayList<>();
        List<String> destinationScopes = new ArrayList<>();
        Long currentIndicatorId = comment.data().get("indicateur_id") instanceof Number number
                ? number.longValue() : null;
        for (Map<String, Object> row : rows) {
            long criterionId = number(row, "id");
            long targetRubric = number(row, "destination_rubric");
            Long targetIndicatorId = row.get("indicator_id") instanceof Number number
                    ? number.longValue() : null;
            String name = (text(row, "region").isBlank() ? "" : text(row, "region") + " — ")
                    + text(row, "nom");

            String criterionScope = targetRubric + ":criterion";
            if (!(source == targetRubric && currentIndicatorId == null)
                    && destinationScopes.add(criterionScope)) {
                destinations.add(new Row(criterionId, "Critère : " + name, row));
            }
            if (targetIndicatorId != null && !(source == targetRubric && currentIndicatorId == null)
                    && !(source == targetRubric && Objects.equals(currentIndicatorId, targetIndicatorId))
                    && destinationScopes.add(targetRubric + ":indicator:" + targetIndicatorId)) {
                destinations.add(new Row(criterionId, "Indicateur : " + name + " — "
                        + text(row, "indicator_text"), row));
            }
        }
        if (destinations.isEmpty()) {
            info("Aucun autre critère disponible pour déplacer ce commentaire.");
            return;
        }
        ChoiceDialog<Row> dialog = new ChoiceDialog<>(destinations.get(0), destinations);
        UiStyles.apply(dialog.getDialogPane());
        UiStyles.limitWidth(dialog.getDialogPane());
        dialog.initOwner(stage);
        dialog.setTitle("Déplacer le commentaire");
        dialog.setHeaderText("Le commentaire sera lié à la portée choisie. "
                + "Un critère le rend commun à ses indicateurs.");
        dialog.setContentText("Destination :");
        Optional<Row> destination = dialog.showAndWait();
        if (destination.isEmpty()) return;

        Row target = destination.get();
        long targetRubric = number(target.data(), "destination_rubric");
        Object targetIndicator = target.data().get("indicator_id");
        int updated = db.execute("UPDATE commentaire SET critere_id=?,indicateur_id=? WHERE id=? AND critere_id=? "
                        + "AND NOT EXISTS (SELECT 1 FROM commentaire_choisi WHERE commentaire_id=?) "
                        + "AND EXISTS (SELECT 1 FROM critere c JOIN critere r "
                        + "ON r.id=COALESCE(c.rubrique_id,c.id) AND r.evaluation_id=c.evaluation_id "
                        + "WHERE c.id=? AND c.evaluation_id=? AND r.id=?) "
                        + "AND EXISTS (SELECT 1 FROM critere c WHERE c.id=? AND c.evaluation_id=? "
                        + "AND COALESCE(c.rubrique_id,c.id)=?) "
                        + "AND (? IS NULL OR EXISTS (SELECT 1 FROM indicateur i "
                        + "WHERE i.id=? AND i.critere_id=?))",
                targetRubric, targetIndicator, comment.id(), source, comment.id(), target.id(), evaluation,
                targetRubric, criterion.id(), evaluation, source, targetIndicator, targetIndicator, targetRubric);
        if (updated != 1) {
            throw new IllegalStateException("Le commentaire ou sa destination a changé, ou le commentaire "
                    + "est maintenant appliqué à une copie. Actualisez la grille avant de réessayer.");
        }
        loadComments();
    }

    /**
     * Crée un commentaire de déduction réutilisable dans l'évaluation courante.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Modifie une déduction commune après confirmation de son effet sur les autres copies.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Supprime la déduction sélectionnée et ses personnalisations liées dans une transaction.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Active ou retire une déduction pour la copie courante.
     * @param deduction déduction dont le choix doit être basculé
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Définit une perte locale ou rétablit la valeur commune de la déduction sélectionnée.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Enregistre ou efface les points du critère dès que le champ est modifié.
     * @param value texte des points à enregistrer, ou texte vide pour les effacer
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Attribue la note maximale et le bloc de niveau maximal de chaque série au critère courant.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Affiche la pondération du critère moins les pertes des commentaires appliqués à la copie.
     * @param criterion critère courant, ou {@code null} si aucun n'est sélectionné
     */
    private void updateSuggestedPoints(Row criterion) {
        Object suggestion = criterion == null ? null : criterion.data().get("suggested_ponderation");
        suggestedPoints.setText("Suggérée : " + (suggestion == null ? "—" : formatNumber(suggestion)));
    }

    /** Copie la pondération suggérée dans le champ de points, ce qui l'enregistre comme toute saisie. */
    @FXML private void applySuggestedPoints() {
        safe(() -> {
            Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
            id(criterion, "Sélectionnez un critère.");
            criterionPoints.setText(formatNumber(criterion.data().get("suggested_ponderation")));
        });
    }

    /**
     * Formate un point avec au plus une décimale et un séparateur indépendant de la locale.
     * @param value points à formater
     * @return représentation décimale des points
     */
    private static String formatPoints(double value) {
        return formatNumber(value);
    }

}
