package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.Clipboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.HBox;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Vérifie le chargement FXML, les états des commandes et la synchronisation entre onglets.
 *
 * @author AI
 */
@Tag("ui")
class FxmlWorkflowTest {
    @TempDir Path temp;

    /** Exécute un parcours de correction et de validation sur le thread JavaFX. */
    @Test
    void fxmlViewsCoordinateCopyAndGradingSelections() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(started::countDown);
        assertTrue(started.await(15, TimeUnit.SECONDS));
        FutureTask<Void> workflow = new FutureTask<>(() -> {
            autoDismissSimplePopups();
            try (Database database = new Database(temp.resolve("test.db"), "0123456789abcdef".repeat(4))) {
                long session = database.insert("INSERT INTO session(nom) VALUES(?)", "Session");
                long course = database.insert("INSERT INTO cours(session_id,nom) VALUES(?,?)", session, "Cours");
                long evaluation = database.insert("INSERT INTO evaluation(cours_id,nom,copies) VALUES(?,?,?)",
                        course, "Examen", temp.toString());
                long firstCopy = database.insert("INSERT INTO copie(evaluation_id,dossier,original,nom,prenom) VALUES(?,?,?,?,?)",
                        evaluation, "a", "a", "Alpha", "A");
                long secondCopy = database.insert("INSERT INTO copie(evaluation_id,dossier,original,nom,prenom) VALUES(?,?,?,?,?)",
                        evaluation, "b", "b", "Beta", "B");
                database.execute("UPDATE copie SET da=? WHERE id=?", "7654321", secondCopy);
                database.execute("UPDATE copie SET anonyme=1 WHERE id=?", secondCopy);
                database.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                        evaluation, "Faible", -10, -1);
                long level = database.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                        evaluation, "Bien", 0, 59);
                long criterion = database.insert("INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                        evaluation, "Région", "Critère", "Indicateur", 10);
                String longBlockText = "Description du bloc " + "avec un détail très long ".repeat(30);
                long block = database.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                        criterion, level, longBlockText);
                String longCommentText = "Commentaire\nsur deux lignes " + "avec un détail très long ".repeat(30);
                long comment = database.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                        criterion, longCommentText, 2);

                FXMLLoader loader = new FXMLLoader(getClass().getResource("main-view.fxml"));
                Parent root = loader.load();
                Stage stage = new Stage();
                stage.setScene(new Scene(root, 1400, 800));
                MainController main = (MainController) loader.getController();
                main.configure(database, stage);
                stage.show();
                try {
                    TabPane tabs = (TabPane) root.lookup(".tab-pane");
                    Parent grid = (Parent) tabs.getTabs().get(0).getContent();
                    Parent copies = (Parent) tabs.getTabs().get(1).getContent();
                    Parent grading = (Parent) tabs.getTabs().get(2).getContent();
                    Parent summary = (Parent) tabs.getTabs().get(3).getContent();
                    ListView<?> copyList = (ListView<?>) copies.lookup("#copies");
                    assertTrue(copyList.getItems().stream().map(Object::toString)
                            .noneMatch(label -> label.contains("association à compléter")));
                    assertTrue(root.lookup("#courses").isDisabled());
                    assertTrue(menuItem(root, "addCourseButton").isDisable());
                    assertTrue(root.lookup("#evaluations").isDisabled());
                    assertTrue(menuItem(root, "addEvaluationButton").isDisable());
                    assertTrue(menuItem(root, "editPathsButton").isDisable());
                    assertTrue(grid.lookup("#addCriterionButton").isDisabled());
                    assertTrue(grid.lookup("#criteria").isDisabled());
                    assertTrue(grid.lookup("#gridLockButton").isDisabled());
                    assertTrue(grid.lookup("#importGridButton").isDisabled());
                    assertTrue(grid.lookup("#exportEmptyGridButton").isDisabled());
                    assertTrue(grid.lookup("#resetGridButton").isDisabled());
                    assertTrue(copies.lookup("#scanButton").isDisabled());
                    assertTrue(grading.lookup("#gradingCopy").isDisabled());
                    assertTrue(grading.lookup("#plagiarismCheckBox").isDisabled());
                    assertFalse(menuItem(root, "addSessionButton").isDisable());
                    assertTrue(menuItem(root, "editSessionButton").isDisable());
                    assertTrue(menuItem(root, "editCourseButton").isDisable());
                    assertTrue(menuItem(root, "editEvaluationButton").isDisable());
                    assertTrue(menuItem(root, "assignedCopiesButton").isDisable());

                    ((ComboBox<?>) root.lookup("#sessions")).getSelectionModel().select(0);
                    assertFalse(menuItem(root, "addCourseButton").isDisable());
                    assertFalse(menuItem(root, "editSessionButton").isDisable());
                    assertTrue(menuItem(root, "addEvaluationButton").isDisable());
                    interactWithDialog(stage, menuItem(root, "editSessionButton"), dialog ->
                            formInputs(dialog).get(0).setText("Session modifiée"));
                    assertEquals("Session modifiée", database.query(
                            "SELECT nom FROM session WHERE id=?", session).get(0).get("nom"));
                    ((ComboBox<?>) root.lookup("#courses")).getSelectionModel().select(0);
                    assertFalse(menuItem(root, "addEvaluationButton").isDisable());
                    assertFalse(menuItem(root, "editCourseButton").isDisable());
                    interactWithDialog(stage, menuItem(root, "editCourseButton"), dialog ->
                            formInputs(dialog).get(0).setText("Cours modifié"));
                    assertEquals("Cours modifié", database.query(
                            "SELECT nom FROM cours WHERE id=?", course).get(0).get("nom"));
                    ((ComboBox<?>) root.lookup("#evaluations")).getSelectionModel().select(0);
                    assertFalse(menuItem(root, "editEvaluationButton").isDisable());
                    assertFalse(menuItem(root, "assignedCopiesButton").isDisable());
                    interactWithDialog(stage, menuItem(root, "editEvaluationButton"), dialog ->
                            formInputs(dialog).get(0).setText("Examen modifié"));
                    assertEquals("Examen modifié", database.query(
                            "SELECT nom FROM evaluation WHERE id=?", evaluation).get(0).get("nom"));
                    assertFalse(copyLabel(copyList, secondCopy).contains("Beta"));
                    assertFalse(copyLabel(copyList, secondCopy).contains("7654321"));
                    @SuppressWarnings("unchecked")
                    ListView<Row> copiesList = (ListView<Row>) copies.lookup("#copies");
                    copiesList.getSelectionModel().select(copiesList.getItems().stream()
                            .map(Row.class::cast).filter(row -> row.id() == secondCopy).findFirst().orElseThrow());
                    assertTrue(menuItem(copies, "editStudentButton").isDisable());
                    copiesList.getSelectionModel().select(copiesList.getItems().stream()
                            .map(Row.class::cast).filter(row -> row.id() == firstCopy).findFirst().orElseThrow());
                    database.insert("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                            firstCopy, criterion, block);
                    database.insert("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                            secondCopy, criterion, comment);
                    interactWithDialog(stage, menuItem(root, "assignedCopiesButton"), dialog -> {
                        ListView<?> itemSelector = (ListView<?>) dialog.lookup("#assignedItemSelector");
                        ListView<?> assignedCopies = (ListView<?>) dialog.lookup("#assignedCopiesList");
                        TextField searchField = (TextField) dialog.lookup("#assignedSearchField");
                        ComboBox<?> typeFilter = (ComboBox<?>) dialog.lookup("#assignedTypeFilter");
                        TextArea itemText = (TextArea) dialog.lookup("#assignedItemText");
                        assertEquals(2, itemSelector.getItems().size());
                        assertEquals(longBlockText, itemText.getText());
                        assertTrue(itemText.isWrapText());
                        assertTrue(itemText.getMaxHeight() <= 110);
                        searchField.setText("commentaire sur deux lignes");
                        assertEquals(1, itemSelector.getItems().size());
                        assertTrue(itemSelector.getItems().get(0).toString().startsWith("Commentaire —"));
                        assertEquals(longCommentText, itemText.getText());
                        assertEquals(1, assignedCopies.getItems().size());
                        assertTrue(assignedCopies.getItems().get(0).toString()
                                .contains("b — anonyme\nÀ corriger"));
                        searchField.clear();
                        typeFilter.getSelectionModel().select(1);
                        assertEquals(1, itemSelector.getItems().size());
                        assertTrue(itemSelector.getItems().get(0).toString().startsWith("Bloc —"));
                        typeFilter.getSelectionModel().select(0);
                        assertEquals(2, itemSelector.getItems().size());
                        int blockIndex = -1;
                        for (int index = 0; index < itemSelector.getItems().size(); index++) {
                            if (itemSelector.getItems().get(index).toString().startsWith("Bloc —")) {
                                blockIndex = index;
                                break;
                            }
                        }
                        assertNotEquals(-1, blockIndex);
                        itemSelector.getSelectionModel().select(blockIndex);
                        assertEquals(1, assignedCopies.getItems().size());
                        assertTrue(assignedCopies.getItems().get(0).toString()
                                .contains("a — Alpha, A\nÀ corriger"));
                        int commentIndex = -1;
                        for (int index = 0; index < itemSelector.getItems().size(); index++) {
                            if (itemSelector.getItems().get(index).toString().startsWith("Commentaire —")) {
                                commentIndex = index;
                                break;
                            }
                        }
                        assertNotEquals(-1, commentIndex);
                        itemSelector.getSelectionModel().select(commentIndex);
                        assertEquals(1, assignedCopies.getItems().size());
                        assertTrue(assignedCopies.getItems().get(0).toString()
                                .contains("b — anonyme\nÀ corriger"));
                    });
                    database.execute("DELETE FROM choix WHERE copie_id=?", firstCopy);
                    database.execute("DELETE FROM commentaire_choisi WHERE copie_id=?", secondCopy);
                    long summaryDeduction = database.insert(
                            "INSERT INTO deduction(evaluation_id,texte,perte) VALUES(?,?,?)",
                            evaluation, "Retard", 1.5);
                    long secondSummaryDeduction = database.insert(
                            "INSERT INTO deduction(evaluation_id,texte,perte) VALUES(?,?,?)",
                            evaluation, "Matériel manquant", 1);
                    database.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                            firstCopy, "C:" + criterion, 8);
                    database.execute("INSERT INTO deduction_choisie(copie_id,deduction_id) VALUES(?,?)",
                            firstCopy, summaryDeduction);
                    database.execute("INSERT INTO deduction_choisie(copie_id,deduction_id,perte_override) VALUES(?,?,?)",
                            firstCopy, secondSummaryDeduction, 0.5);
                    database.execute("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                            secondCopy, criterion, block);
                    main.refreshAll();
                    TableView<?> summaryTable = (TableView<?>) summary.lookup("#summaryTable");
                    assertEquals(2, summaryTable.getItems().size());
                    javafx.scene.control.Label completionWarning =
                            (javafx.scene.control.Label) summary.lookup("#completionWarning");
                    assertTrue(completionWarning.isVisible());
                    assertTrue(completionWarning.getText().contains("2 copies"));
                    assertEquals("Alpha, A", summaryTable.getColumns().get(0).getCellData(0));
                    assertEquals("b", summaryTable.getColumns().get(0).getCellData(1));
                    assertEquals("", summaryTable.getColumns().get(1).getCellData(1));
                    assertEquals("8 (80 %)", summaryTable.getColumns().get(2).getCellData(0));
                    assertEquals("2", summaryTable.getColumns().get(3).getCellData(0));
                    assertEquals("Retard — 1.5 pt\nMatériel manquant — 0.5 pt",
                            summaryTable.getColumns().get(4).getCellData(0));
                    assertEquals("6 (60 %)", summaryTable.getColumns().get(5).getCellData(0));
                    assertEquals("À corriger", summaryTable.getColumns().get(6).getCellData(0));
                    assertEquals("Aucune", summaryTable.getColumns().get(4).getCellData(1));
                    tabs.getSelectionModel().select(3);
                    tabs.applyCss();
                    tabs.layout();
                    summaryTable.applyCss();
                    summaryTable.layout();
                    Button openCopyButton = summaryTable.lookupAll(".button").stream()
                            .filter(Button.class::isInstance)
                            .map(Button.class::cast)
                            .filter(button -> "Ouvrir".equals(button.getText()))
                            .findFirst().orElseThrow();
                    openCopyButton.fire();
                    assertEquals(1, tabs.getSelectionModel().getSelectedIndex());
                    assertEquals(firstCopy, main.selectedCopy().id());
                    database.execute("DELETE FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "C:" + criterion);
                    database.execute("DELETE FROM deduction_choisie WHERE copie_id=? AND deduction_id=?",
                            firstCopy, summaryDeduction);
                    database.execute("DELETE FROM deduction_choisie WHERE copie_id=? AND deduction_id=?",
                            firstCopy, secondSummaryDeduction);
                    database.execute("DELETE FROM choix WHERE copie_id=?", secondCopy);
                    database.execute("DELETE FROM deduction WHERE id=?", summaryDeduction);
                    database.execute("DELETE FROM deduction WHERE id=?", secondSummaryDeduction);
                    main.refreshAll();
                    assertFalse(grid.lookup("#addCriterionButton").isDisabled());
                    assertFalse(grid.lookup("#importGridButton").isDisabled());
                    assertFalse(grid.lookup("#exportEmptyGridButton").isDisabled());
                    assertFalse(grid.lookup("#resetGridButton").isDisabled());
                    assertTrue(grid.lookup("#modifyCriterionButton").isDisabled());
                    assertTrue(grid.lookup("#addBlockButton").isDisabled());
                    assertTrue(grid.lookup("#resetBlocksButton").isDisabled());
                    assertTrue(grid.lookup("#deleteCriterionButton").isDisabled());
                    assertTrue(grid.lookup("#deleteLevelButton").isDisabled());
                    assertEquals("Total des points : 10", ((javafx.scene.control.Label) grid.lookup("#totalPoints")).getText());
                    Button gridLockButton = (Button) grid.lookup("#gridLockButton");
                    assertEquals("Verrouiller la grille", gridLockButton.getText());
                    gridLockButton.fire();
                    assertTrue(grid.lookup("#addCriterionButton").isDisabled());
                    assertTrue(grid.lookup("#addLevelButton").isDisabled());
                    assertTrue(grid.lookup("#importGridButton").isDisabled());
                    assertTrue(grid.lookup("#resetGridButton").isDisabled());
                    assertFalse(grid.lookup("#exportEmptyGridButton").isDisabled());
                    assertEquals(1, database.query("SELECT locked FROM grille_lock WHERE evaluation_id=? AND locked=1",
                            evaluation).size());
                    ComboBox<?> evaluationSelector = (ComboBox<?>) root.lookup("#evaluations");
                    evaluationSelector.getSelectionModel().clearSelection();
                    evaluationSelector.getSelectionModel().select(0);
                    assertEquals("Déverrouiller la grille", gridLockButton.getText());
                    assertTrue(grid.lookup("#addCriterionButton").isDisabled());
                    gridLockButton.fire();
                    assertFalse(grid.lookup("#addCriterionButton").isDisabled());
                    assertFalse(grid.lookup("#importGridButton").isDisabled());
                    assertFalse(grid.lookup("#resetGridButton").isDisabled());
                    assertFalse(copies.lookup("#scanButton").isDisabled());
                    assertTrue(menuItem(copies, "editStudentButton").isDisable());
                    assertTrue(menuItem(copies, "exportCopyButton").isDisable());
                    assertTrue(menuItem(copies, "exportAllButton").isDisable());
                    assertTrue(copyLabel(copyList, firstCopy).contains("À corriger"));
                    assertNoSquareBrackets(copyList);
                    ((ListView<?>) grid.lookup("#criteria")).getSelectionModel().select(0);
                    assertFalse(grid.lookup("#modifyCriterionButton").isDisabled());
                    assertFalse(grid.lookup("#deleteCriterionButton").isDisabled());
                    assertFalse(grid.lookup("#addBlockButton").isDisabled());
                    assertFalse(grid.lookup("#resetBlocksButton").isDisabled());
                    interactWithDialog(stage, (Button) grid.lookup("#addBlockButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        assertEquals(2, inputs.size());
                        assertEquals("", inputs.get(0).getText());
                        assertEquals("", inputs.get(1).getText());
                        inputs.get(0).setText("Description faible\nDeuxième bloc faible");
                    });
                    assertEquals(2, database.query("SELECT id FROM bloc WHERE critere_id=? AND niveau_id IN "
                            + "(SELECT id FROM niveau WHERE nom=?) AND texte IN (?,?)", criterion, "Faible",
                            "Description faible", "Deuxième bloc faible").size());
                    assertEquals(3, ((ListView<?>) grid.lookup("#blocks")).getItems().size());
                    ((ListView<?>) grid.lookup("#levels")).getSelectionModel().select(0);
                    assertFalse(grid.lookup("#addBlockButton").isDisabled());
                    assertFalse(grid.lookup("#deleteLevelButton").isDisabled());
                    assertTrue(grid.lookup("#modifyBlockButton").isDisabled());
                    assertEquals(3, ((ListView<?>) grid.lookup("#blocks")).getItems().size());

                    ((ListView<?>) copies.lookup("#copies")).getSelectionModel().select(0);
                    assertFalse(menuItem(copies, "anonymiseButton").isDisable());
                    assertTrue(menuItem(copies, "deanonymiseButton").isDisable());
                    assertFalse(menuItem(copies, "anonymiseAllButton").isDisable());
                    assertFalse(menuItem(copies, "deanonymiseAllButton").isDisable());
                    tabs.getSelectionModel().select(2);
                    ComboBox<?> copySelector = (ComboBox<?>) grading.lookup("#gradingCopy");
                    assertEquals(2, copySelector.getItems().size());
                    assertEquals(0, copySelector.getSelectionModel().getSelectedIndex());
                    javafx.scene.control.Label copyTotal =
                            (javafx.scene.control.Label) grading.lookup("#copyTotal");
                    CheckBox plagiarism = (CheckBox) grading.lookup("#plagiarismCheckBox");
                    assertFalse(plagiarism.isSelected());
                    assertEquals("Note totale : 0 points (0 %)", copyTotal.getText());
                    Button previousCopy = (Button) grading.lookup("#previousCopyButton");
                    Button nextCopy = (Button) grading.lookup("#nextCopyButton");
                    assertTrue(previousCopy.isDisabled());
                    assertFalse(nextCopy.isDisabled());
                    nextCopy.fire();
                    assertEquals(1, copySelector.getSelectionModel().getSelectedIndex());
                    assertFalse(previousCopy.isDisabled());
                    assertTrue(nextCopy.isDisabled());
                    previousCopy.fire();
                    assertEquals(0, copySelector.getSelectionModel().getSelectedIndex());
                    Button manageDeductions = (Button) grading.lookup("#manageDeductionsButton");
                    assertSame(copyTotal.getParent(), manageDeductions.getParent());
                    assertEquals(Pos.CENTER_LEFT, ((javafx.scene.layout.HBox) copyTotal.getParent()).getAlignment());
                    AtomicReference<ListView<?>> deductionsRef = new AtomicReference<>();
                    interactWithDialog(stage, manageDeductions, dialog -> {
                        ListView<?> deductions = (ListView<?>) dialog.lookup("#deductions");
                        deductionsRef.set(deductions);
                        interactWithDialog(stage, (Button) dialog.lookup("#addDeductionButton"), form -> {
                            List<TextInputControl> inputs = formInputs(form);
                            assertEquals(2, inputs.size());
                            inputs.get(0).setText("Retard");
                            inputs.get(1).setText("2");
                        });
                        clickRow(deductions, 0);
                        assertTrue(deductions.getItems().get(0).toString().contains("(-2) Retard"));
                        dialog.applyCss();
                        dialog.layout();
                        assertTrue(hasChosenCell(deductions));
                        deductions.getSelectionModel().select(0);
                        interactWithDialog(stage, (Button) dialog.lookup("#overrideDeductionButton"), form -> {
                            List<TextInputControl> inputs = formInputs(form);
                            assertEquals(1, inputs.size());
                            inputs.get(0).setText("3");
                        });
                        assertTrue(deductions.getItems().get(0).toString().contains("(-3) Retard"));
                        assertEquals("Note totale : -3 points (-30 %)", copyTotal.getText());
                    });
                    long deduction = ((Number) database.query(
                            "SELECT id FROM deduction WHERE texte=?", "Retard").get(0).get("id")).longValue();
                    assertEquals(1, database.query(
                            "SELECT * FROM deduction_choisie WHERE copie_id=? AND deduction_id=?",
                            firstCopy, deduction).size());
                    nextCopy.fire();
                    assertEquals("Note totale : 0 points (0 %)", copyTotal.getText());
                    interactWithDialog(stage, manageDeductions, dialog -> {
                        deductionsRef.set((ListView<?>) dialog.lookup("#deductions"));
                        assertTrue(deductionsRef.get().getItems().get(0).toString().startsWith("○ "));
                    });
                    previousCopy.fire();
                    assertEquals("Note totale : -3 points (-30 %)", copyTotal.getText());
                    interactWithDialog(stage, manageDeductions, dialog -> {
                        deductionsRef.set((ListView<?>) dialog.lookup("#deductions"));
                        assertTrue(deductionsRef.get().getItems().get(0).toString().startsWith("✓ "));
                        assertTrue(deductionsRef.get().getItems().get(0).toString().contains("(-3) Retard"));
                    });
                    assertNotNull(grading.lookup("#criterionPoints"));
                    ListView<?> criteria = (ListView<?>) grading.lookup("#gradingCriteria");
                    criteria.getSelectionModel().select(0);
                    TextField criterionPoints = (TextField) grading.lookup("#criterionPoints");
                    assertEquals(Pos.CENTER_LEFT, ((HBox) criterionPoints.getParent()).getAlignment());
                    assertEquals(0, ((Number) ((Row) criteria.getItems().get(0)).data()
                            .get("points_entered")).intValue());
                    root.applyCss();
                    root.layout();
                    assertTrue(criteria.lookupAll(".list-cell").stream()
                            .filter(ListCell.class::isInstance).map(ListCell.class::cast)
                            .anyMatch(cell -> cell.getItem() instanceof Row row && row.id() == criterion
                                    && cell.getPseudoClassStates().contains(
                                            PseudoClass.getPseudoClass("points-missing"))));
                    List<Button> quickButtons = ((javafx.scene.layout.FlowPane) grading.lookup("#quickPoints"))
                            .getChildren().stream().map(Button.class::cast).toList();
                    assertEquals(List.of("10", "9", "8", "7", "6", "5",
                            "4", "3", "2", "1", "0"),
                            quickButtons.stream().map(Button::getText).toList());
                    assertEquals("100% de la pondération", quickButtons.get(0).getTooltip().getText());
                    assertEquals("0% de la pondération", quickButtons.get(10).getTooltip().getText());
                    assertFalse(quickButtons.get(5).isDisabled());
                    database.execute("INSERT INTO choix(copie_id,critere_id,bloc_id,serie_id) "
                                    + "VALUES(?,?,?,(SELECT serie_id FROM bloc WHERE id=?))",
                            firstCopy, criterion, block, block);
                    quickButtons.get(5).fire();
                    assertEquals(5.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "C:" + criterion).get(0).get("points")).doubleValue());
                    assertEquals("Note totale : 2 points (20 %)", copyTotal.getText());
                    criterionPoints.setText("0");
                    assertEquals(0.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?", firstCopy, "C:" + criterion)
                            .get(0).get("points")).doubleValue());
                    assertTrue(copyLabel(copyList, firstCopy).contains("Corrigée"));
                    root.applyCss();
                    root.layout();
                    assertTrue(copyList.lookupAll(".list-cell").stream()
                            .filter(ListCell.class::isInstance).map(ListCell.class::cast)
                            .anyMatch(cell -> cell.getItem() instanceof Row row && row.id() == firstCopy
                                    && cell.getPseudoClassStates().contains(
                                            PseudoClass.getPseudoClass("corrected"))));
                    assertEquals("Note totale : -3 points (-30 %)", copyTotal.getText());
                    assertEquals(1, ((Number) ((Row) criteria.getItems().get(0)).data()
                            .get("points_entered")).intValue());
                    assertFalse(criteria.lookupAll(".list-cell").stream()
                            .filter(ListCell.class::isInstance).map(ListCell.class::cast)
                            .anyMatch(cell -> cell.getItem() instanceof Row row && row.id() == criterion
                                    && cell.getPseudoClassStates().contains(
                                            PseudoClass.getPseudoClass("points-missing"))));
                    criterionPoints.setText("5.9");
                    assertEquals(5.9, ((Number) database.query("SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "C:" + criterion).get(0).get("points")).doubleValue());
                    assertEquals("Note totale : 2.9 points (29 %)", copyTotal.getText());
                    database.execute("UPDATE critere SET ponderation=100 WHERE id=?", criterion);
                    main.refreshAll();
                    assertEquals("Note totale : 2.9 points", copyTotal.getText());
                    assertEquals("2.9 (2.9 %)", summaryTable.getColumns().get(5).getCellData(0));
                    assertEquals("100", quickButtons.get(0).getText());
                    database.execute("UPDATE critere SET ponderation=10 WHERE id=?", criterion);
                    main.refreshAll();
                    assertEquals("Note totale : 2.9 points (29 %)", copyTotal.getText());
                    assertEquals("10", quickButtons.get(0).getText());
                    ListView<?> blocks = (ListView<?>) grading.lookup("#gradingBlocks");
                    assertTrue(blocks.getItems().stream().map(Object::toString)
                            .anyMatch(label -> label.contains("Bien 0 – 59 — critère 0 – 5.9")));
                    assertNoSquareBrackets(blocks);
                    assertNoSquareBrackets((ListView<?>) grid.lookup("#levels"));
                    assertNull(grading.lookup("#selectBlockButton"));
                    clickBlock(blocks, 2);
                    assertFalse(blocks.getItems().get(2).toString().contains("["));
                    assertTrue(grading.lookup("#toggleCommentButton").isDisabled());
                    assertEquals(0, database.query("SELECT * FROM choix WHERE copie_id=? AND bloc_id=?", firstCopy, block).size());
                    clickBlock(blocks, 2);
                    assertEquals(1, database.query("SELECT * FROM choix WHERE copie_id=? AND bloc_id=?",
                            firstCopy, block).size());
                    clickBlock(blocks, 2);
                    assertEquals(0, database.query("SELECT * FROM choix WHERE copie_id=? AND bloc_id=?",
                            firstCopy, block).size());
                    clickBlock(blocks, 0);
                    clickBlock(blocks, 1);
                    assertEquals(1, database.query("SELECT * FROM choix WHERE copie_id=? AND critere_id=?",
                            firstCopy, criterion).size());
                    ListView<?> comments = (ListView<?>) grading.lookup("#comments");
                    assertEquals(1, comments.getItems().size());
                    blocks.getSelectionModel().clearSelection();
                    assertEquals(1, comments.getItems().size());
                    comments.getSelectionModel().select(0);
                    assertFalse(grading.lookup("#toggleCommentButton").isDisabled());
                    assertTrue(grading.lookup("#overrideCommentButton").isDisabled());
                    clickRow(comments, 0);
                    assertFalse(grading.lookup("#overrideCommentButton").isDisabled());
                    assertEquals(1, database.query("SELECT * FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?", firstCopy, comment).size());
                    plagiarism.fire();
                    assertEquals(1, ((Number) database.query("SELECT plagiat FROM copie WHERE id=?", firstCopy)
                            .get(0).get("plagiat")).intValue());
                    assertEquals("Note totale : 0 points (plagiat)", copyTotal.getText());
                    assertTrue(copyLabel(copyList, firstCopy).contains("Plagiat"));
                    assertEquals(5.9, ((Number) database.query("SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "C:" + criterion).get(0).get("points")).doubleValue());
                    criterionPoints.setText("6");
                    assertEquals("Note totale : 0 points (plagiat)", copyTotal.getText());
                    main.refreshAll();
                    assertTrue(plagiarism.isSelected());
                    nextCopy.fire();
                    assertFalse(plagiarism.isSelected());
                    previousCopy.fire();
                    assertTrue(plagiarism.isSelected());
                    assertEquals("Note totale : 0 points (plagiat)", copyTotal.getText());
                    plagiarism.fire();
                    assertEquals(0, ((Number) database.query("SELECT plagiat FROM copie WHERE id=?", firstCopy)
                            .get(0).get("plagiat")).intValue());
                    assertEquals("Note totale : 3 points (30 %)", copyTotal.getText());
                    assertEquals(1, database.query("SELECT * FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?",
                            firstCopy, comment).size());
                    assertTrue(comments.getItems().get(0).toString()
                            .contains("(-2) " + longCommentText));
                    assertNoSquareBrackets(criteria);
                    assertNoSquareBrackets(comments);
                    Button copyCommentButton = (Button) grading.lookup("#copyCommentButton");
                    assertFalse(copyCommentButton.isDisabled());
                    interactWithDialog(stage, (Button) grading.lookup("#overrideCommentButton"), dialog ->
                            formInputs(dialog).get(0).setText("3"));
                    copyCommentButton.fire();
                    assertEquals("(-3) " + longCommentText, Clipboard.getSystemClipboard().getString());
                    root.applyCss();
                    root.layout();
                    assertTrue(hasChosenCell(comments));

                    interactWithDialog(stage, (Button) grading.lookup("#addCommentButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Commentaire à supprimer");
                        inputs.get(1).setText("1");
                    });
                    long deletableComment = ((Number) database.query(
                            "SELECT id FROM commentaire WHERE texte=?", "Commentaire à supprimer").get(0).get("id"))
                            .longValue();
                    database.insert("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                            firstCopy, criterion, deletableComment);
                    database.insert("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                            secondCopy, criterion, deletableComment);
                    main.refreshGrading();
                    Row deletableRow = comments.getItems().stream().map(Row.class::cast)
                            .filter(row -> row.id() == deletableComment).findFirst().orElseThrow();
                    comments.getSelectionModel().select(comments.getItems().indexOf(deletableRow));
                    interactWithDialog(stage, (Button) grading.lookup("#deleteCommentButton"), dialog ->
                            assertTrue(dialog.getContentText().contains("2 copies")));
                    assertTrue(database.query("SELECT id FROM commentaire WHERE id=?", deletableComment).isEmpty());
                    assertTrue(database.query("SELECT * FROM commentaire_choisi WHERE commentaire_id=?",
                            deletableComment).isEmpty());
                    assertEquals(1, comments.getItems().size());
                    comments.getSelectionModel().select(0);

                    copySelector.getSelectionModel().select(1);
                    assertEquals(secondCopy, ((Row) ((ListView<?>) copies.lookup("#copies")).getSelectionModel().getSelectedItem()).id());
                    assertTrue(menuItem(copies, "anonymiseButton").isDisable());
                    assertFalse(menuItem(copies, "deanonymiseButton").isDisable());
                    assertTrue(criteria.getItems().get(0).toString().startsWith("○ "));
                    assertTrue(comments.getItems().get(0).toString().startsWith("○ "));
                    assertFalse(grading.lookup("#toggleCommentButton").isDisabled());
                    assertTrue(grading.lookup("#overrideCommentButton").isDisabled());
                    copySelector.getSelectionModel().select(0);
                    assertTrue(criteria.getItems().get(0).toString().startsWith("✓ "));
                    assertTrue(comments.getItems().get(0).toString().startsWith("✓ "));

                    interactWithDialog(stage, menuItem(root, "editPathsButton"), dialog -> {
                        assertTrue(dialog.lookup("#source").isDisabled());
                        assertTrue(dialog.lookup("#chooseSourceButton").isDisabled());
                        TextField destination = (TextField) dialog.lookup("#destination");
                        destination.setText(temp.resolve("inexistant").toString());
                        assertTrue(dialog.lookupButton(ButtonType.OK).isDisabled());
                        destination.setText(temp.toString());
                        assertFalse(dialog.lookupButton(ButtonType.OK).isDisabled());
                    });
                    assertEquals(temp.toString(), database.query("SELECT exports FROM evaluation WHERE id=?", evaluation).get(0).get("exports"));
                    assertEquals(firstCopy, ((Row) copySelector.getSelectionModel().getSelectedItem()).id());
                    assertFalse(menuItem(copies, "exportCopyButton").isDisable());
                    assertFalse(menuItem(copies, "exportAllButton").isDisable());
                    menuItem(copies, "exportCopyButton").fire();
                    assertTrue(java.nio.file.Files.isRegularFile(temp.resolve("Alpha, A.docx")));
                    database.execute("UPDATE copie SET nom='',prenom='',anonyme=0 WHERE id=?", secondCopy);
                    main.refreshAll();
                    Row unassociatedCopy = copySelector.getItems().stream().map(Row.class::cast)
                            .filter(row -> row.id() == secondCopy).findFirst().orElseThrow();
                    copySelector.getSelectionModel().select(copySelector.getItems().indexOf(unassociatedCopy));
                    assertFalse(menuItem(copies, "exportCopyButton").isDisable());
                    assertFalse(menuItem(copies, "exportAllButton").isDisable());
                    assertFalse(copyList.getItems().stream().map(Object::toString)
                            .anyMatch(label -> label.contains("association à compléter")));
                    interactWithDialog(stage, menuItem(copies, "editStudentButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Alpha");
                        inputs.get(1).setText("A");
                    });
                    assertFalse(menuItem(copies, "exportCopyButton").isDisable());
                    assertTrue(menuItem(copies, "exportAllButton").isDisable());
                    interactWithDialog(stage, menuItem(copies, "editStudentButton"), dialog ->
                            formInputs(dialog).get(0).setText("Nom/interdit"));
                    assertTrue(menuItem(copies, "exportCopyButton").isDisable());
                    assertTrue(menuItem(copies, "exportAllButton").isDisable());
                    interactWithDialog(stage, menuItem(copies, "editStudentButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Beta");
                        inputs.get(1).setText("B");
                        inputs.get(2).setText("0012345");
                    });
                    assertEquals("0012345", database.query("SELECT da FROM copie WHERE id=?", secondCopy)
                            .get(0).get("da"));
                    assertTrue(((ListView<?>) copies.lookup("#copies")).getItems().stream()
                            .anyMatch(row -> row.toString().contains("Beta, B (0012345)")));
                    assertFalse(menuItem(copies, "exportCopyButton").isDisable());
                    assertFalse(menuItem(copies, "exportAllButton").isDisable());
                    interactWithDialog(stage, (Button) grid.lookup("#addLevelButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        assertTrue(dialog.lookupButton(ButtonType.OK).isDisabled());
                        inputs.get(0).setText("Très bien");
                        inputs.get(1).setText("50");
                        inputs.get(2).setText("60");
                        assertTrue(dialog.lookupButton(ButtonType.OK).isDisabled());
                        inputs.get(1).setText("59,1");
                        assertFalse(dialog.lookupButton(ButtonType.OK).isDisabled());
                    });
                    interactWithDialog(stage, (Button) grid.lookup("#resetBlocksButton"), dialog ->
                            assertTrue(dialog.getContentText().contains("conservés")));
                    assertEquals(0, database.query("SELECT id FROM bloc WHERE critere_id=?", criterion).size());
                    assertEquals(1, database.query("SELECT id FROM commentaire WHERE critere_id=?", criterion).size());
                    assertEquals(1, database.query("SELECT * FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?",
                            firstCopy, comment).size());
                    assertEquals(0, database.query("SELECT * FROM choix WHERE copie_id=? AND critere_id=?",
                            firstCopy, criterion).size());
                    assertTrue(((ListView<?>) grid.lookup("#blocks")).getItems().isEmpty());
                    assertTrue(grid.lookup("#resetBlocksButton").isDisabled());
                    interactWithDialog(stage, (Button) grid.lookup("#addCriterionButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        assertInstanceOf(javafx.scene.control.TextArea.class, inputs.get(1));
                        inputs.get(0).setText("ZZZ");
                        inputs.get(1).setText("Nouveau critère");
                        inputs.get(2).setText("Indicateur un\n Indicateur deux \n");
                        inputs.get(3).setText("2,5");
                    });
                    long createdCriterion = ((Number) database.query(
                            "SELECT id FROM critere WHERE nom=? AND indicateur=?", "Nouveau critère",
                            "Indicateur un\nIndicateur deux").get(0).get("id")).longValue();
                    assertTrue(copyLabel(copyList, firstCopy).contains("À corriger"));
                    ListView<?> gridCriteria = (ListView<?>) grid.lookup("#criteria");
                    assertEquals(createdCriterion, ((Row) gridCriteria.getSelectionModel().getSelectedItem()).id());
                    assertEquals("Total des points : 12.5", ((javafx.scene.control.Label) grid.lookup("#totalPoints")).getText());

                    interactWithDialog(stage, (Button) grid.lookup("#addIndicatorButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        assertEquals(1, inputs.size());
                        inputs.get(0).setText("Indicateur secondaire");
                    });
                    long secondaryIndicator = ((Number) database.query(
                            "SELECT id FROM indicateur WHERE critere_id=? AND texte=?",
                            createdCriterion, "Indicateur secondaire").get(0).get("id")).longValue();
                    interactWithDialog(stage, (Button) grid.lookup("#addSeriesButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        assertEquals(1, inputs.size());
                        inputs.get(0).setText("Série secondaire");
                    });
                    assertEquals(2, database.query(
                            "SELECT id FROM serie_bloc WHERE indicateur_id=?", secondaryIndicator).size());
                    List<Map<String, Object>> secondarySeries = database.query(
                            "SELECT id FROM serie_bloc WHERE indicateur_id=? ORDER BY ordre,id", secondaryIndicator);
                    long firstSecondarySeries = ((Number) secondarySeries.get(0).get("id")).longValue();
                    long secondSecondarySeries = ((Number) secondarySeries.get(1).get("id")).longValue();
                    database.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                            createdCriterion, firstSecondarySeries, level, "Bloc de la première série");
                    database.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                            createdCriterion, secondSecondarySeries, level, "Bloc de la deuxième série");
                    main.refreshAll();
                    ListView<?> gradingCriterionList = (ListView<?>) grading.lookup("#gradingCriteria");
                    int createdCriterionIndex = -1;
                    for (int index = 0; index < gradingCriterionList.getItems().size(); index++) {
                        if (((Row) gradingCriterionList.getItems().get(index)).id() == createdCriterion) {
                            createdCriterionIndex = index;
                            break;
                        }
                    }
                    assertTrue(createdCriterionIndex >= 0);
                    gradingCriterionList.getSelectionModel().select(createdCriterionIndex);
                    ListView<?> gradingIndicators = (ListView<?>) grading.lookup("#gradingIndicators");
                    ListView<?> gradingSeries = (ListView<?>) grading.lookup("#gradingSeries");
                    ListView<?> gradingBlocks = (ListView<?>) grading.lookup("#gradingBlocks");
                    Button previousSeries = (Button) grading.lookup("#previousSeriesButton");
                    Button nextSeries = (Button) grading.lookup("#nextSeriesButton");
                    assertEquals(2, gradingIndicators.getItems().size());
                    assertTrue(gradingIndicators.getMinHeight() >= 72);
                    assertTrue(gradingSeries.getMinHeight() >= 72);
                    gradingIndicators.getSelectionModel().select(1);
                    assertEquals(2, gradingSeries.getItems().size());
                    gradingSeries.getSelectionModel().select(1);
                    assertEquals(1, gradingBlocks.getItems().size());
                    assertTrue(gradingBlocks.getItems().get(0).toString().contains("Bloc de la deuxième série"));
                    assertFalse(previousSeries.isDisabled());
                    assertTrue(nextSeries.isDisabled());
                    long selectedCriterion = ((Row) gradingCriterionList.getSelectionModel().getSelectedItem()).id();
                    previousSeries.fire();
                    assertEquals(0, gradingSeries.getSelectionModel().getSelectedIndex());
                    previousSeries.fire();
                    assertEquals(0, gradingIndicators.getSelectionModel().getSelectedIndex());
                    assertEquals(0, gradingSeries.getSelectionModel().getSelectedIndex());
                    assertTrue(previousSeries.isDisabled());
                    assertEquals(selectedCriterion, ((Row) gradingCriterionList.getSelectionModel().getSelectedItem()).id());
                    nextSeries.fire();
                    assertEquals(1, gradingIndicators.getSelectionModel().getSelectedIndex());
                    assertEquals(0, gradingSeries.getSelectionModel().getSelectedIndex());
                    nextSeries.fire();
                    assertEquals(1, gradingSeries.getSelectionModel().getSelectedIndex());
                    assertTrue(nextSeries.isDisabled());
                    assertEquals(selectedCriterion, ((Row) gradingCriterionList.getSelectionModel().getSelectedItem()).id());

                    @SuppressWarnings("unchecked")
                    ComboBox<String> pointsMode = (ComboBox<String>) grid.lookup("#pointsMode");
                    pointsMode.setValue("Par indicateur");
                    assertEquals("INDICATEUR", database.query(
                            "SELECT mode_points FROM critere WHERE id=?", createdCriterion)
                            .get(0).get("mode_points"));
                    @SuppressWarnings("unchecked")
                    ListView<Row> gridIndicators = (ListView<Row>) grid.lookup("#indicators");
                    gridIndicators.getSelectionModel().select(0);
                    interactWithDialog(stage, (Button) grid.lookup("#modifyIndicatorButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        assertEquals(2, inputs.size());
                        inputs.get(1).setText("2");
                    });
                    gridIndicators.getSelectionModel().select(1);
                    interactWithDialog(stage, (Button) grid.lookup("#modifyIndicatorButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        assertEquals(2, inputs.size());
                        inputs.get(1).setText("0.5");
                    });
                    assertEquals(List.of(2.0, 0.5), database.query(
                            "SELECT ponderation FROM indicateur WHERE critere_id=? ORDER BY ordre,id",
                            createdCriterion).stream()
                            .map(row -> ((Number) row.get("ponderation")).doubleValue()).toList());
                    @SuppressWarnings("unchecked")
                    ListView<Row> gradingCriteria = (ListView<Row>) grading.lookup("#gradingCriteria");
                    @SuppressWarnings("unchecked")
                    ComboBox<Row> gradingCopy = (ComboBox<Row>) grading.lookup("#gradingCopy");
                    gradingCopy.getItems().stream().filter(row -> row.id() == firstCopy).findFirst()
                            .ifPresent(gradingCopy.getSelectionModel()::select);
                    gradingCriteria.getItems().stream()
                            .filter(row -> row.id() == createdCriterion).findFirst()
                            .ifPresent(gradingCriteria.getSelectionModel()::select);
                    VBox indicatorPointsContainer = (VBox) grading.lookup("#indicatorPointsContainer");
                    assertTrue(indicatorPointsContainer.isVisible());
                    assertEquals(2, indicatorPointsContainer.getChildren().size());
                    TextField indicatorPoints = (TextField) ((HBox) indicatorPointsContainer
                            .getChildren().get(0)).getChildren().get(1);
                    TextField secondaryIndicatorPoints = (TextField) ((HBox) indicatorPointsContainer
                            .getChildren().get(1)).getChildren().get(1);
                    assertTrue(((javafx.scene.control.Label) ((HBox) indicatorPointsContainer
                            .getChildren().get(0)).getChildren().get(0)).getText().contains("2"));
                    indicatorPoints.setText("2.6");
                    assertTrue(((javafx.scene.control.Label) grading.lookup("#indicatorPointsHint")).isVisible());
                    long createdIndicator = ((Number) database.query(
                            "SELECT id FROM indicateur WHERE critere_id=? ORDER BY ordre,id LIMIT 1",
                            createdCriterion).get(0).get("id")).longValue();
                    assertTrue(database.query("SELECT * FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + createdCriterion + ":" + createdIndicator).isEmpty());
                    indicatorPoints.setText("2");
                    assertEquals(2, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + createdCriterion + ":" + createdIndicator)
                            .get(0).get("points")).doubleValue());
                    secondaryIndicatorPoints.setText("0.6");
                    assertTrue(database.query("SELECT * FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + createdCriterion + ":" + secondaryIndicator).isEmpty());
                    secondaryIndicatorPoints.setText("");
                    indicatorPoints.setText("1.8");
                    secondaryIndicatorPoints.setText("0.6");
                    assertTrue(database.query("SELECT * FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + createdCriterion + ":" + secondaryIndicator).isEmpty());
                    secondaryIndicatorPoints.setText("0.5");
                    indicatorPoints.setText("2");
                    assertEquals(0.5, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + createdCriterion + ":" + secondaryIndicator)
                            .get(0).get("points")).doubleValue());
                    main.refreshSummary();
                    assertEquals("8.5 (68 %)", summaryTable.getColumns().get(2).getCellData(0));
                    assertEquals("5.5 (44 %)", summaryTable.getColumns().get(5).getCellData(0));
                    pointsMode.setValue("Par critère");
                    assertEquals("INDICATEUR", database.query(
                            "SELECT mode_points FROM critere WHERE id=?", createdCriterion)
                            .get(0).get("mode_points"));
                    indicatorPoints.setText("");
                    secondaryIndicatorPoints.setText("");
                    pointsMode.setValue("Par critère");
                    assertEquals("CRITERE", database.query(
                            "SELECT mode_points FROM critere WHERE id=?", createdCriterion)
                            .get(0).get("mode_points"));

                    long criterionBlock = database.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                            createdCriterion, level, "Bloc du critère supprimé");
                    long criterionComment = database.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                            createdCriterion, "Commentaire du critère supprimé", 1);
                    database.execute("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                            firstCopy, createdCriterion, criterionBlock);
                    database.execute("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                            firstCopy, createdCriterion, criterionComment);
                    database.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                            firstCopy, "C:" + createdCriterion, 2);
                    database.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                            firstCopy, "R:ZZZ", 2);
                    main.refreshAll();
                    copySelector.getSelectionModel().select(0);
                    @SuppressWarnings("unchecked")
                    ListView<Row> gradingCriteriaAfterCopyChange =
                            (ListView<Row>) grading.lookup("#gradingCriteria");
                    gradingCriteriaAfterCopyChange.getSelectionModel().select(
                            gradingCriteriaAfterCopyChange.getItems().stream()
                                    .filter(row -> row.id() == createdCriterion).findFirst().orElseThrow());
                    nextCopy.fire();
                    assertEquals(secondCopy, main.selectedCopy().id());
                    assertEquals(criterion, ((Row) gradingCriteriaAfterCopyChange.getSelectionModel()
                            .getSelectedItem()).id());
                    gradingCriteriaAfterCopyChange.getSelectionModel().select(
                            gradingCriteriaAfterCopyChange.getItems().stream()
                                    .filter(row -> row.id() == createdCriterion).findFirst().orElseThrow());
                    previousCopy.fire();
                    assertEquals(firstCopy, main.selectedCopy().id());
                    assertEquals(criterion, ((Row) gradingCriteriaAfterCopyChange.getSelectionModel()
                            .getSelectedItem()).id());
                    assertTrue(copyLabel(copyList, firstCopy).contains("À corriger"));
                    interactWithDialog(stage, (Button) grid.lookup("#deleteCriterionButton"), dialog ->
                            assertTrue(dialog.getContentText().contains("notes")));
                    assertEquals(0, database.query("SELECT id FROM critere WHERE id=?", createdCriterion).size());
                    assertEquals(0, database.query("SELECT id FROM bloc WHERE id=?", criterionBlock).size());
                    assertEquals(0, database.query("SELECT id FROM commentaire WHERE id=?", criterionComment).size());
                    assertEquals(0, database.query("SELECT * FROM commentaire_choisi WHERE commentaire_id=?",
                            criterionComment).size());
                    assertEquals(0, database.query("SELECT * FROM choix WHERE critere_id=?",
                            createdCriterion).size());
                    assertEquals(0, database.query("SELECT * FROM note WHERE copie_id=? AND cible IN (?,?)",
                            firstCopy, "C:" + createdCriterion, "R:ZZZ").size());
                    assertEquals("Total des points : 10", ((javafx.scene.control.Label) grid.lookup("#totalPoints")).getText());

                    long levelToDelete = database.insert(
                            "INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                            evaluation, "À supprimer", 100, 200);
                    long levelBlock = database.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                            criterion, levelToDelete, "Bloc du niveau supprimé");
                    long levelComment = database.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                            criterion, "Commentaire du niveau supprimé", 1);
                    database.execute("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                            firstCopy, criterion, levelBlock);
                    database.execute("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                            firstCopy, criterion, levelComment);
                    main.refreshAll();
                    ListView<?> gridLevels = (ListView<?>) grid.lookup("#levels");
                    int levelIndex = gridLevels.getItems().indexOf(gridLevels.getItems().stream()
                            .filter(item -> ((Row) item).id() == levelToDelete).findFirst().orElseThrow());
                    gridLevels.getSelectionModel().select(levelIndex);
                    interactWithDialog(stage, (Button) grid.lookup("#deleteLevelButton"), dialog ->
                            assertTrue(dialog.getContentText().contains("blocs")));
                    assertEquals(0, database.query("SELECT id FROM niveau WHERE id=?", levelToDelete).size());
                    assertEquals(0, database.query("SELECT id FROM bloc WHERE id=?", levelBlock).size());
                    assertEquals(1, database.query("SELECT id FROM commentaire WHERE id=?", levelComment).size());
                    assertEquals(1, database.query("SELECT * FROM commentaire_choisi WHERE commentaire_id=?",
                            levelComment).size());
                    assertEquals(0, database.query("SELECT * FROM choix WHERE bloc_id=?", levelBlock).size());

                    @SuppressWarnings("unchecked")
                    ListView<Row> criteriaForLink = (ListView<Row>) grid.lookup("#criteria");
                    Row sourceCriterion = criteriaForLink.getItems().stream()
                            .filter(row -> row.id() == criterion).findFirst().orElseThrow();
                    criteriaForLink.getSelectionModel().select(sourceCriterion);
                    interactWithDialog(stage, (Button) grid.lookup("#addLinkedCriterionButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Région liée");
                        inputs.get(1).setText("Critère lié");
                    });
                    long linkedCriterion = ((Number) database.query(
                            "SELECT id FROM critere WHERE nom=?", "Critère lié").get(0).get("id")).longValue();
                    database.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?) "
                                    + "ON CONFLICT(copie_id,cible) DO UPDATE SET points=excluded.points",
                            firstCopy, "C:" + criterion, 4);
                    database.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                            firstCopy, "C:" + linkedCriterion, 4);
                    assertEquals(criterion, ((Number) database.query(
                            "SELECT rubrique_id FROM critere WHERE id=?", linkedCriterion)
                            .get(0).get("rubrique_id")).longValue());
                    criteriaForLink.getSelectionModel().select(criteriaForLink.getItems().stream()
                            .filter(row -> row.id() == linkedCriterion).findFirst().orElseThrow());
                    interactWithDialog(stage, (Button) grid.lookup("#modifyCriterionButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(1).setText("Critère lié modifié");
                        inputs.get(2).setText("Indicateur partagé");
                        inputs.get(3).setText("11");
                    });
                    long sharedIndicator = ((Number) database.query(
                            "SELECT id FROM indicateur WHERE critere_id=?", criterion)
                            .get(0).get("id")).longValue();
                    assertEquals("Indicateur partagé", database.query(
                            "SELECT texte FROM indicateur WHERE id=?", sharedIndicator).get(0).get("texte"));
                    assertEquals(11.0, ((Number) database.query(
                            "SELECT ponderation FROM critere WHERE id=?", criterion)
                            .get(0).get("ponderation")).doubleValue());
                    assertEquals(11.0, ((Number) database.query(
                            "SELECT ponderation FROM critere WHERE id=?", linkedCriterion)
                            .get(0).get("ponderation")).doubleValue());
                    assertEquals(4.4, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "C:" + criterion).get(0).get("points")).doubleValue());
                    assertEquals(4.4, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "C:" + linkedCriterion).get(0).get("points")).doubleValue());
                    database.execute("DELETE FROM note WHERE cible IN (?,?)",
                            "C:" + criterion, "C:" + linkedCriterion);
                    pointsMode.setValue("Par indicateur");
                    assertEquals("INDICATEUR", database.query(
                            "SELECT mode_points FROM critere WHERE id=?", criterion).get(0).get("mode_points"));
                    assertEquals("INDICATEUR", database.query(
                            "SELECT mode_points FROM critere WHERE id=?", linkedCriterion).get(0).get("mode_points"));
                    interactWithDialog(stage, (Button) grid.lookup("#modifyIndicatorButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        assertEquals(2, inputs.size());
                        inputs.get(1).setText("6");
                    });
                    assertEquals(6.0, ((Number) database.query(
                            "SELECT ponderation FROM indicateur WHERE id=?", sharedIndicator)
                            .get(0).get("ponderation")).doubleValue());
                    database.insert("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id,perte_override) "
                                    + "VALUES(?,?,?,?)",
                            firstCopy, linkedCriterion, comment, 1.5);
                    long sharedSeries = ((Number) database.query(
                            "SELECT id FROM serie_bloc WHERE indicateur_id=?", sharedIndicator)
                            .get(0).get("id")).longValue();
                    long sharedBlock = database.insert(
                            "INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                            criterion, sharedSeries, level, "Bloc partagé");
                    database.insert("INSERT INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                            firstCopy, criterion, sharedBlock);
                    main.refreshAll();
                    @SuppressWarnings("unchecked")
                    ListView<Row> gradingCriteriaForLink = (ListView<Row>) grading.lookup("#gradingCriteria");
                    gradingCriteriaForLink.getSelectionModel().select(gradingCriteriaForLink.getItems().stream()
                            .filter(row -> row.id() == linkedCriterion).findFirst().orElseThrow());
                    VBox linkedPointsContainer = (VBox) grading.lookup("#indicatorPointsContainer");
                    TextField linkedPoints = (TextField) ((HBox) linkedPointsContainer.getChildren().get(0))
                            .getChildren().get(1);
                    linkedPoints.setText("4");
                    assertEquals(4.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + linkedCriterion + ":" + sharedIndicator)
                            .get(0).get("points")).doubleValue());
                    assertTrue(database.query("SELECT * FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + criterion + ":" + sharedIndicator).isEmpty());
                    ListView<?> linkedBlocks = (ListView<?>) grading.lookup("#gradingBlocks");
                    Row linkedBlock = linkedBlocks.getItems().stream().map(Row.class::cast)
                            .filter(row -> row.id() == sharedBlock).findFirst().orElseThrow();
                    assertEquals(0, ((Number) linkedBlock.data().get("selected")).intValue());
                    ListView<?> linkedComments = (ListView<?>) grading.lookup("#comments");
                    Row linkedComment = linkedComments.getItems().stream().map(Row.class::cast)
                            .filter(row -> row.id() == comment).findFirst().orElseThrow();
                    assertEquals(1.5, ((Number) linkedComment.data().get("perte_override")).doubleValue());
                    gradingCriteriaForLink.getSelectionModel().select(gradingCriteriaForLink.getItems().stream()
                            .filter(row -> row.id() == criterion).findFirst().orElseThrow());
                    ListView<?> rootBlocks = (ListView<?>) grading.lookup("#gradingBlocks");
                    Row rootBlock = rootBlocks.getItems().stream().map(Row.class::cast)
                            .filter(row -> row.id() == sharedBlock).findFirst().orElseThrow();
                    assertEquals(1, ((Number) rootBlock.data().get("selected")).intValue());

                    database.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                            firstCopy, "I:" + criterion + ":" + sharedIndicator, 3);
                    Row linkedCriterionRow = criteriaForLink.getItems().stream()
                            .filter(row -> row.id() == linkedCriterion).findFirst().orElseThrow();
                    criteriaForLink.getSelectionModel().select(linkedCriterionRow);
                    interactWithDialog(stage, (Button) grid.lookup("#modifyCriterionButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(3).setText("22");
                    });
                    assertEquals(12.0, ((Number) database.query(
                            "SELECT ponderation FROM indicateur WHERE id=?", sharedIndicator)
                            .get(0).get("ponderation")).doubleValue());
                    assertEquals(6.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + criterion + ":" + sharedIndicator)
                            .get(0).get("points")).doubleValue());
                    assertEquals(8.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + linkedCriterion + ":" + sharedIndicator)
                            .get(0).get("points")).doubleValue());
                    interactWithDialog(stage, (Button) grid.lookup("#modifyCriterionButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(3).setText("11");
                    });
                    assertEquals(6.0, ((Number) database.query(
                            "SELECT ponderation FROM indicateur WHERE id=?", sharedIndicator)
                            .get(0).get("ponderation")).doubleValue());
                    assertEquals(3.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + criterion + ":" + sharedIndicator)
                            .get(0).get("points")).doubleValue());
                    assertEquals(4.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + linkedCriterion + ":" + sharedIndicator)
                            .get(0).get("points")).doubleValue());

                    criteriaForLink.getSelectionModel().select(criteriaForLink.getItems().stream()
                            .filter(row -> row.id() == criterion).findFirst().orElseThrow());
                    @SuppressWarnings("unchecked")
                    ListView<Row> gridIndicatorsForRescaling = (ListView<Row>) grid.lookup("#indicators");
                    gridIndicatorsForRescaling.getSelectionModel().select(
                            gridIndicatorsForRescaling.getItems().stream()
                                    .filter(row -> row.id() == sharedIndicator).findFirst().orElseThrow());
                    interactWithDialog(stage, (Button) grid.lookup("#modifyIndicatorButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(1).setText("3");
                    });
                    assertEquals(1.5, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + criterion + ":" + sharedIndicator)
                            .get(0).get("points")).doubleValue());
                    assertEquals(2.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + linkedCriterion + ":" + sharedIndicator)
                            .get(0).get("points")).doubleValue());
                    interactWithDialog(stage, (Button) grid.lookup("#modifyIndicatorButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(1).setText("6");
                    });

                    criteriaForLink.getSelectionModel().select(criteriaForLink.getItems().stream()
                            .filter(row -> row.id() == criterion).findFirst().orElseThrow());
                    interactWithDialog(stage, (Button) grid.lookup("#addLinkedCriterionButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Autre région liée");
                        inputs.get(1).setText("Critère lié à supprimer");
                    });
                    long removableLinkedCriterion = ((Number) database.query(
                            "SELECT id FROM critere WHERE nom=?", "Critère lié à supprimer")
                            .get(0).get("id")).longValue();
                    database.insert("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                            firstCopy, "C:" + removableLinkedCriterion, 2);
                    criteriaForLink.getSelectionModel().select(criteriaForLink.getItems().stream()
                            .filter(row -> row.id() == removableLinkedCriterion).findFirst().orElseThrow());
                    interactWithDialog(stage, (Button) grid.lookup("#deleteCriterionButton"), dialog -> {});
                    assertTrue(database.query("SELECT id FROM critere WHERE id=?", removableLinkedCriterion).isEmpty());
                    assertEquals(1, database.query("SELECT id FROM critere WHERE id=?", criterion).size());
                    assertEquals(1, database.query("SELECT id FROM critere WHERE id=?", linkedCriterion).size());
                    assertTrue(database.query("SELECT * FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "C:" + removableLinkedCriterion).isEmpty());
                    assertEquals(1, database.query("SELECT id FROM indicateur WHERE id=?", sharedIndicator).size());

                    criteriaForLink.getSelectionModel().select(criteriaForLink.getItems().stream()
                            .filter(row -> row.id() == criterion).findFirst().orElseThrow());
                    interactWithDialog(stage, (Button) grid.lookup("#deleteCriterionButton"), dialog ->
                            assertTrue(dialog.getContentText().contains("grille partagée")));
                    assertTrue(database.query("SELECT id FROM critere WHERE id=?", criterion).isEmpty());
                    assertTrue(database.query("SELECT id FROM critere WHERE id=?", linkedCriterion).size() == 1);
                    assertTrue(database.query("SELECT id FROM critere WHERE id=? AND rubrique_id IS NULL",
                            linkedCriterion).size() == 1);
                    assertEquals(linkedCriterion, ((Number) database.query(
                            "SELECT critere_id FROM indicateur WHERE id=?", sharedIndicator)
                            .get(0).get("critere_id")).longValue());
                    assertEquals(4, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + linkedCriterion + ":" + sharedIndicator)
                            .get(0).get("points")).intValue());
                    assertEquals(1, database.query(
                            "SELECT * FROM commentaire_choisi WHERE copie_id=? AND critere_id=? AND commentaire_id=?",
                            firstCopy, linkedCriterion, comment).size());
                    assertTrue(database.query(
                            "SELECT * FROM choix WHERE copie_id=? AND critere_id=? AND bloc_id=?",
                            firstCopy, criterion, sharedBlock).isEmpty());

                    long lowerLevel = ((Number) database.query(
                            "SELECT id FROM niveau WHERE evaluation_id=? AND nom=?",
                            evaluation, "Faible").get(0).get("id")).longValue();
                    long secondSeries = database.insert(
                            "INSERT INTO serie_bloc(indicateur_id,nom,ordre) VALUES(?,?,?)",
                            sharedIndicator, "Deuxième série", 2);
                    long extraSeriesMaximum = database.insert(
                            "INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                            linkedCriterion, secondSeries, level, "Bloc maximal — deuxième série");
                    database.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                            linkedCriterion, secondSeries, lowerLevel, "Bloc inférieur — deuxième série");
                    database.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                            linkedCriterion, sharedSeries, lowerLevel, "Bloc inférieur — première série");
                    long secondIndicator = database.insert(
                            "INSERT INTO indicateur(critere_id,texte,ordre,ponderation) VALUES(?,?,?,?)",
                            linkedCriterion, "Indicateur partagé 2", 2, 5);
                    long secondIndicatorSeries = ((Number) database.query(
                            "SELECT id FROM serie_bloc WHERE indicateur_id=?", secondIndicator)
                            .get(0).get("id")).longValue();
                    long secondIndicatorMaximum = database.insert(
                            "INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                            linkedCriterion, secondIndicatorSeries, level, "Bloc maximal — indicateur 2");
                    database.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                            linkedCriterion, secondIndicatorSeries, lowerLevel, "Bloc inférieur — indicateur 2");
                    database.insert("INSERT INTO serie_bloc(indicateur_id,nom,ordre) VALUES(?,?,?)",
                            secondIndicator, "Série sans bloc", 3);
                    @SuppressWarnings("unchecked")
                    ListView<Row> gradingCriteriaForQuickCorrection =
                            (ListView<Row>) grading.lookup("#gradingCriteria");
                    gradingCriteriaForQuickCorrection.getSelectionModel().select(
                            gradingCriteriaForQuickCorrection.getItems().stream()
                                    .filter(row -> row.id() == linkedCriterion).findFirst().orElseThrow());
                    Button quickCorrection = (Button) grading.lookup("#quickCorrectionButton");
                    assertFalse(quickCorrection.isDisabled());
                    quickCorrection.fire();
                    assertEquals(6.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + linkedCriterion + ":" + sharedIndicator)
                            .get(0).get("points")).doubleValue());
                    assertEquals(5.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + linkedCriterion + ":" + secondIndicator)
                            .get(0).get("points")).doubleValue());
                    assertEquals(List.of(sharedBlock, extraSeriesMaximum, secondIndicatorMaximum),
                            database.query("SELECT bloc_id FROM choix WHERE copie_id=? AND critere_id=? "
                                            + "ORDER BY serie_id",
                                    firstCopy, linkedCriterion).stream()
                                    .map(row -> ((Number) row.get("bloc_id")).longValue()).toList());

                    database.execute("UPDATE critere SET mode_points='CRITERE' WHERE id=?", linkedCriterion);
                    main.refreshAll();
                    gradingCriteriaForQuickCorrection.getSelectionModel().select(
                            gradingCriteriaForQuickCorrection.getItems().stream()
                                    .filter(row -> row.id() == linkedCriterion).findFirst().orElseThrow());
                    quickCorrection.fire();
                    assertEquals(11.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "C:" + linkedCriterion).get(0).get("points")).doubleValue());

                    MenuItem addCopyButton = menuItem(copies, "addCopyButton");
                    assertFalse(addCopyButton.isDisable());
                    interactWithDialog(stage, addCopyButton, dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Nouvelle");
                        inputs.get(1).setText("Copie");
                        assertFalse(dialog.lookupButton(ButtonType.OK).isDisabled());
                    });
                    long addedCopy = ((Number) database.query(
                            "SELECT id FROM copie WHERE evaluation_id=? AND dossier=?",
                            evaluation, "Nouvelle, Copie").get(0).get("id")).longValue();
                    java.nio.file.Path addedFolder = temp.resolve("Nouvelle, Copie");
                    assertTrue(java.nio.file.Files.isDirectory(addedFolder));
                    Row addedRow = copyList.getItems().stream().map(Row.class::cast)
                            .filter(row -> row.id() == addedCopy).findFirst().orElseThrow();
                    copyList.getSelectionModel().select(copyList.getItems().indexOf(addedRow));
                    interactWithDialog(stage, menuItem(copies, "deleteCopyButton"), dialog ->
                            assertTrue(dialog.getContentText().contains("conservé")));
                    assertTrue(database.query("SELECT id FROM copie WHERE id=?", addedCopy).isEmpty());
                    assertTrue(java.nio.file.Files.isDirectory(addedFolder));

                    java.nio.file.Path firstCopyFolder = java.nio.file.Files.createDirectory(temp.resolve("a"));
                    java.nio.file.Path secondCopyFolder = java.nio.file.Files.createDirectory(temp.resolve("b"));
                    java.nio.file.Files.writeString(firstCopyFolder.resolve("keep.txt"), "keep");
                    java.nio.file.Files.writeString(secondCopyFolder.resolve("keep.txt"), "keep");
                    interactWithDialog(stage, menuItem(copies, "deleteAllCopiesButton"), dialog ->
                            assertTrue(dialog.getContentText().contains("2 entrée(s)")));
                    assertEquals(0, database.query("SELECT id FROM copie WHERE evaluation_id=?", evaluation).size());
                    assertEquals(0, database.query("SELECT * FROM choix").size());
                    assertEquals("keep", java.nio.file.Files.readString(firstCopyFolder.resolve("keep.txt")));
                    assertEquals("keep", java.nio.file.Files.readString(secondCopyFolder.resolve("keep.txt")));

                    long preservedDeduction = database.insert(
                            "INSERT INTO deduction(evaluation_id,texte,perte) VALUES(?,?,?)",
                            evaluation, "Déduction conservée", 1);
                    interactWithDialog(stage, (Button) grid.lookup("#resetGridButton"), dialog ->
                            assertTrue(dialog.getContentText().contains("Les déductions resteront intactes")));
                    assertTrue(database.query("SELECT id FROM critere WHERE evaluation_id=?", evaluation).isEmpty());
                    assertTrue(database.query("SELECT id FROM niveau WHERE evaluation_id=?", evaluation).isEmpty());
                    assertEquals(1, database.query("SELECT id FROM deduction WHERE id=?", preservedDeduction).size());
                    assertTrue(grid.lookup("#resetGridButton").isDisabled());

                    interactWithDialog(stage, menuItem(root, "editPathsButton"), dialog ->
                            ((TextField) dialog.lookup("#source")).clear());
                    MenuItem addEmptyCopy = menuItem(copies, "addCopyButton");
                    assertFalse(addEmptyCopy.isDisable());
                    interactWithDialog(stage, addEmptyCopy, dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Sans dossier");
                        inputs.get(1).setText("Copie");
                    });
                    assertEquals(1, database.query(
                            "SELECT id FROM copie WHERE evaluation_id=? AND dossier=?",
                            evaluation, "Sans dossier, Copie").size());
                    assertFalse(java.nio.file.Files.exists(temp.resolve("Sans dossier, Copie")));
                    java.nio.file.Path importRoot = java.nio.file.Files.createDirectory(
                            temp.resolve("format-import-root"));
                    java.nio.file.Files.createDirectory(importRoot.resolve("Tremblay, Marie Claire (7654321)"));
                    java.nio.file.Files.createDirectory(importRoot.resolve("illisible"));
                    interactWithDialog(stage, menuItem(root, "editPathsButton"), dialog -> {
                        TextField source = (TextField) dialog.lookup("#source");
                        assertFalse(source.isDisabled());
                        source.setText(importRoot.toString());
                    });
                    interactWithDialog(stage, (Button) copies.lookup("#scanButton"), dialog -> {
                        ComboBox<?> format = (ComboBox<?>) dialog.lookup(".combo-box");
                        assertEquals(List.of("Prénom Nom (DA)", "Nom, Prénom (DA)", "Prénom Nom", "Nom, Prénom"),
                                format.getItems().stream().map(Object::toString).toList());
                        format.getSelectionModel().select(1);
                    });
                    Map<String, Object> importedIdentity = database.query(
                            "SELECT nom,prenom,da FROM copie WHERE evaluation_id=? AND dossier=?",
                            evaluation, "Tremblay, Marie Claire (7654321)").get(0);
                    assertEquals("Tremblay Claire", importedIdentity.get("nom"));
                    assertEquals("Marie", importedIdentity.get("prenom"));
                    assertEquals("7654321", importedIdentity.get("da"));
                    Map<String, Object> unassociated = database.query(
                            "SELECT nom,prenom,da FROM copie WHERE evaluation_id=? AND dossier='illisible'",
                            evaluation).get(0);
                    assertEquals("", unassociated.get("nom"));
                    assertEquals("", unassociated.get("prenom"));
                    assertEquals("", unassociated.get("da"));

                    interactWithDialog(stage, menuItem(root, "addSessionButton"), dialog -> {
                        TextField name = (TextField) dialog.lookup(".text-field");
                        assertTrue(dialog.lookupButton(ButtonType.OK).isDisabled());
                        name.setText("   ");
                        assertTrue(dialog.lookupButton(ButtonType.OK).isDisabled());
                        name.setText("Nouvelle session");
                        assertFalse(dialog.lookupButton(ButtonType.OK).isDisabled());
                    });
                    assertEquals(1, database.query("SELECT id FROM session WHERE nom=?", "Nouvelle session").size());
                    assertTrue(grid.lookup("#addCriterionButton").isDisabled());
                    assertTrue(menuItem(copies, "exportCopyButton").isDisable());
                } finally {
                    stage.close();
                }

                FXMLLoader reopenedLoader = new FXMLLoader(getClass().getResource("main-view.fxml"));
                Parent reopenedRoot = reopenedLoader.load();
                Stage reopenedStage = new Stage();
                reopenedStage.setScene(new Scene(reopenedRoot, 1400, 800));
                MainController reopenedMain = (MainController) reopenedLoader.getController();
                reopenedMain.configure(database, reopenedStage);
                assertEquals(evaluation, reopenedMain.evaluationId());
                reopenedStage.close();
            }
            return null;
        });
        Platform.runLater(workflow);
        try {
            workflow.get(30, TimeUnit.SECONDS);
        } finally {
            Platform.exit();
        }
    }

    private static MenuItem menuItem(Parent root, String id) {
        return root.lookupAll(".menu-bar").stream()
                .filter(MenuBar.class::isInstance)
                .map(MenuBar.class::cast)
                .flatMap(menuBar -> menuBar.getMenus().stream())
                .flatMap(FxmlWorkflowTest::menuItems)
                .filter(item -> id.equals(item.getId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Menu introuvable : " + id));
    }

    private static String copyLabel(ListView<?> copies, long id) {
        return copies.getItems().stream()
                .map(Row.class::cast)
                .filter(row -> row.id() == id)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Copie introuvable : " + id))
                .toString();
    }

    private static void assertNoSquareBrackets(ListView<?> list) {
        assertFalse(list.getItems().stream().map(Object::toString)
                .anyMatch(item -> item.contains("[") || item.contains("]")));
    }

    private static Stream<MenuItem> menuItems(MenuItem item) {
        return Stream.concat(Stream.of(item), item instanceof Menu menu
                ? menu.getItems().stream().flatMap(FxmlWorkflowTest::menuItems)
                : Stream.empty());
    }

    /** Extrait les champs du formulaire dynamique dans leur ordre d'affichage. */
    private static List<TextInputControl> formInputs(DialogPane dialog) {
        GridPane fields = (GridPane) ((VBox) dialog.getContent()).getChildren().get(0);
        return fields.getChildren().stream().filter(TextInputControl.class::isInstance)
                .map(TextInputControl.class::cast).toList();
    }

    /** Simule un clic sur une cellule de bloc et laisse le contrôleur enregistrer son état. */
    private static void clickBlock(ListView<?> blocks, int index) {
        clickRow(blocks, index);
    }

    /** Simule un clic sur une ligne de liste pour déclencher sa sélection directe. */
    private static void clickRow(ListView<?> list, int index) {
        list.getSelectionModel().clearAndSelect(index);
        Row row = (Row) list.getItems().get(index);
        class TestCell extends ListCell<Row> {
            void show(Row item) {
                updateItem(item, false);
            }
        }
        TestCell cell = new TestCell();
        cell.show(row);
        MouseEvent click = new MouseEvent(MouseEvent.MOUSE_CLICKED, 1, 1, 1, 1, MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, true, false, false,
                new PickResult(cell, 1, 1));
        list.getOnMouseClicked().handle(click);
    }

    private static boolean hasChosenCell(ListView<?> list) {
        return list.lookupAll(".list-cell").stream()
                .filter(ListCell.class::isInstance).map(ListCell.class::cast)
                .anyMatch(cell -> cell.getPseudoClassStates().contains(PseudoClass.getPseudoClass("chosen")));
    }

    /** Ferme automatiquement les alertes à bouton OK unique; les dialogues testés restent manuels. */
    private static void autoDismissSimplePopups() {
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                if (!change.wasAdded()) continue;
                for (Window window : change.getAddedSubList()) {
                    Platform.runLater(() -> {
                        if (!window.isShowing() || window.getScene() == null
                                || !(window.getScene().getRoot() instanceof DialogPane dialog)
                                || dialog.getButtonTypes().size() != 1
                                || !dialog.getButtonTypes().contains(ButtonType.OK)) return;
                        ((Button) dialog.lookupButton(ButtonType.OK)).fire();
                    });
                }
            }
        });
    }

    /** Remplit puis confirme un dialogue ouvert par un bouton et propage les erreurs. */
    private static void interactWithDialog(Stage owner, Button button, Consumer<DialogPane> edit) {
        interactWithDialog(owner, button::fire, edit);
    }

    /** Remplit puis confirme un dialogue ouvert par un élément de menu. */
    private static void interactWithDialog(Stage owner, MenuItem item, Consumer<DialogPane> edit) {
        interactWithDialog(owner, item::fire, edit);
    }

    /** Remplit puis confirme un dialogue modal et propage les erreurs de l'interaction. */
    private static void interactWithDialog(Stage owner, Runnable action, Consumer<DialogPane> edit) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            DialogPane pane = null;
            try {
                Window window = Window.getWindows().stream()
                        .filter(candidate -> candidate.isShowing() && candidate != owner
                                && candidate.getScene() != null
                                && candidate.getScene().getRoot() instanceof DialogPane)
                        .reduce((first, second) -> second).orElseThrow();
                pane = (DialogPane) window.getScene().getRoot();
                edit.accept(pane);
            } catch (Throwable exception) {
                failure.set(exception);
            } finally {
                if (pane != null) {
                    ButtonType buttonTypeToFire = failure.get() == null
                            ? (pane.getButtonTypes().contains(ButtonType.CLOSE) ? ButtonType.CLOSE : ButtonType.OK)
                            : (pane.getButtonTypes().contains(ButtonType.CANCEL) ? ButtonType.CANCEL
                                    : ButtonType.CLOSE);
                    ((Button) pane.lookupButton(buttonTypeToFire)).fire();
                }
            }
        });
        action.run();
        if (failure.get() != null) throw new AssertionError("Échec du dialogue", failure.get());
    }
}
