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
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.ArrayList;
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
    @FXML private ListView<Row> gradingBlocks;
    @FXML private ListView<Row> comments;
    @FXML private ListView<Row> deductions;
    @FXML private VBox deductionsPane;
    @FXML private TextField criterionPoints;
    @FXML private FlowPane quickPoints;
    @FXML private Label criterionPointsHint;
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
    private boolean refreshing;

    /** Crée le contrôleur instancié par le chargeur FXML. */
    public GradingController() {}

    /** Configure les sélections et les liaisons qui désactivent les actions indisponibles. */
    @Override
    void configure(MainController main, Database db, Stage stage) {
        super.configure(main, db, stage);
        wrapRows(gradingCriteria, row -> false, row -> number(row.data(), "points_entered") == 0);
        wrapRows(gradingBlocks, row -> number(row.data(), "selected") != 0);
        wrapRows(comments, row -> row.data().get("selected") != null);
        wrapRows(deductions, row -> row.data().get("selected") != null);
        BooleanBinding noEvaluation = main.evaluationProperty().isNull();
        BooleanBinding noCopy = gradingCopy.valueProperty().isNull();
        BooleanBinding noCriterion = gradingCriteria.getSelectionModel().selectedItemProperty().isNull();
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
        gradingBlocks.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        comments.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        deductions.disableProperty().bind(noEvaluation.or(noCopy));
        criterionPoints.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
        quickPoints.disableProperty().bind(noEvaluation.or(noCopy).or(noCriterion));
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
        refreshing = true;
        try {
            Row copy = main.selectedCopy();
            if (main.currentEvaluation() == null || copy == null) {
                plagiarismCheckBox.setSelected(false);
                gradingCriteria.getItems().clear();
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
            loadDeductions(copy, evaluation);
            loadCopyTotal(copy, evaluation);
        } finally {
            refreshing = false;
        }
        loadBlocks();
    }

    /** Recharge les critères et indique lesquels possèdent une note explicite pour cette copie. */
    private void loadCriteria(Row copy, long evaluation) throws Exception {
        setRows(gradingCriteria, rows(
                "SELECT c.*, CASE WHEN EXISTS (SELECT 1 FROM choix ch WHERE ch.critere_id=c.id "
                        + "AND ch.copie_id=?) THEN 1 ELSE 0 END selected, "
                        + "CASE WHEN EXISTS (SELECT 1 FROM note n WHERE n.copie_id=? "
                        + "AND n.cible='C:'||c.id) THEN 1 ELSE 0 END points_entered "
                        + "FROM critere c WHERE c.evaluation_id=? ORDER BY c.region,c.id",
                row -> (number(row, "selected") == 0 ? "○ " : "✓ ")
                        + (text(row, "region").isBlank() ? "" : text(row, "region") + " — ")
                        + text(row, "nom") + "\nPoints : " + formatPoints(
                        ((Number) row.get("ponderation")).doubleValue())
                        + "\nIndicateurs : " + text(row, "indicateur"),
                copy.id(), copy.id(), evaluation));
        updateQuickPointButtons(gradingCriteria.getSelectionModel().getSelectedItem());
    }

    /** Recharge les blocs du critère sélectionné et marque celui choisi pour la copie. */
    private void loadBlocks() throws Exception {
        Row criterion = gradingCriteria.getSelectionModel().getSelectedItem();
        Row copy = main.selectedCopy();
        if (criterion == null || copy == null) {
            gradingBlocks.getItems().clear();
            comments.getItems().clear();
            criterionPoints.clear();
            return;
        }
        double weight = ((Number) criterion.data().get("ponderation")).doubleValue();
        List<Row> blocks = rows(
                "SELECT b.*,n.nom niveau,n.minimum,n.maximum,CASE WHEN EXISTS (SELECT 1 FROM choix ch "
                        + "WHERE ch.bloc_id=b.id AND ch.copie_id=?) THEN 1 ELSE 0 END selected "
                        + "FROM bloc b JOIN niveau n ON n.id=b.niveau_id WHERE b.critere_id=? "
                        + "ORDER BY n.minimum,b.id",
                row -> text(row, "niveau") + " " + formatPoints(((Number) row.get("minimum")).doubleValue())
                        + " – " + formatPoints(((Number) row.get("maximum")).doubleValue())
                        + " — critère " + formatPoints(((Number) row.get("minimum")).doubleValue() * weight / 100)
                        + " – " + formatPoints(((Number) row.get("maximum")).doubleValue() * weight / 100)
                        + " : " + text(row, "texte"), copy.id(), criterion.id());
        List<Map<String, Object>> score = db.query("SELECT points FROM note WHERE copie_id=? AND cible=?",
                copy.id(), "C:" + criterion.id());
        refreshing = true;
        try {
            criterionPoints.setText(score.isEmpty() ? ""
                    : formatPoints(((Number) score.get(0).get("points")).doubleValue()));
            setRows(gradingBlocks, blocks);
        } finally {
            refreshing = false;
        }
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
                "SELECT c.*,cc.copie_id selected,cc.perte_override FROM commentaire c LEFT JOIN commentaire_choisi cc ON cc.commentaire_id=c.id AND cc.copie_id=? WHERE c.critere_id=? ORDER BY c.id",
                row -> (row.get("selected") == null ? "○ " : "✓ ")
                        + formatLoss(row.get("perte_override") == null
                                ? row.get("perte") : row.get("perte_override"))
                        + " " + text(row, "texte"),
                copy.id(), criterion.id()));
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
                "SELECT COALESCE(SUM(points),0) total FROM note WHERE copie_id=? AND cible LIKE 'C:%'",
                copy.id()).get(0).get("total").toString());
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
        if (number(block.data(), "critere_id") != criterion.id()) {
            throw new IllegalArgumentException("Le bloc ne correspond pas au critère sélectionné.");
        }
        boolean remove = number(block.data(), "selected") != 0;

        db.beginTransaction();
        try {
            if (remove) {
                db.execute("DELETE FROM choix WHERE copie_id=? AND critere_id=? AND bloc_id=?",
                        copy.id(), criterion.id(), block.id());
            } else {
                db.execute("INSERT OR IGNORE INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                        copy.id(), criterion.id(), block.id());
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
        db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)", criterion.id(),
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
        if (number(comment.data(), "critere_id") != criterion.id()) {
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
        if (number(comment.data(), "critere_id") != criterion.id()) {
            throw new IllegalArgumentException("Le commentaire ne correspond pas au critère sélectionné.");
        }
        if (comment.data().get("selected") != null) {
            db.execute("DELETE FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?", copy.id(), comment.id());
        } else {
            db.insert("INSERT INTO commentaire_choisi(copie_id,commentaire_id) VALUES(?,?)", copy.id(), comment.id());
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
        db.execute("UPDATE commentaire_choisi SET perte_override=? WHERE copie_id=? AND commentaire_id=?",
                value.isEmpty() ? null : decimal(value, true), copy.id(), comment.id());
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
        BigDecimal weight = new BigDecimal(criterion.data().get("ponderation").toString());
        BigDecimal points = weight.multiply(BigDecimal.valueOf(percentage))
                .divide(BigDecimal.valueOf(100), 1, RoundingMode.HALF_UP);
        criterionPoints.setText(formatNumber(points));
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
