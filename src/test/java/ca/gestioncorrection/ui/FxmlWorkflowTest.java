package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.fxml.FXMLLoader;
import javafx.event.Event;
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
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.HBox;
import javafx.scene.layout.GridPane;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
                String installedProperty = System.getProperty("gestioncorrection.installed");
                try {
                    System.setProperty("gestioncorrection.installed", "true");
                    FXMLLoader installedLoader = new FXMLLoader(getClass().getResource("main-view.fxml"));
                    Parent installedRoot = installedLoader.load();
                    Stage installedStage = new Stage();
                    installedStage.setScene(new Scene(installedRoot));
                    ((MainController) installedLoader.getController()).configure(database, installedStage);
                    MenuBar installedMenuBar = (MenuBar) installedRoot.lookup(".menu-bar");
                    assertEquals(List.of("Évaluations", "Gestion", "Copies"),
                            installedMenuBar.getMenus().stream().map(Menu::getText).toList());
                    assertTrue(menuItem(installedRoot, "exportKeyButton").isVisible());
                    assertTrue(menuItem(installedRoot, "restoreKeyButton").isVisible());
                    assertNotNull(menuItem(installedRoot, "exportKeyButton").getOnAction());
                    assertNotNull(menuItem(installedRoot, "restoreKeyButton").getOnAction());
                    installedStage.close();
                } finally {
                    if (installedProperty == null) System.clearProperty("gestioncorrection.installed");
                    else System.setProperty("gestioncorrection.installed", installedProperty);
                }
                stage.show();
                try {
                    verifyNativeTitleBar(stage);
                    TabPane tabs = (TabPane) root.lookup(".tab-pane");
                    assertEquals(4, tabs.getTabs().size());
                    assertEquals("Correction", tabs.getTabs().get(2).getText());
                    tabs.requestFocus();
                    root.applyCss();
                    root.layout();
                    javafx.scene.layout.Region tabFocus =
                            (javafx.scene.layout.Region) tabs.lookup(".tab:selected .focus-indicator");
                    assertNotNull(tabFocus);
                    assertEquals(Color.TRANSPARENT,
                            tabFocus.getBorder().getStrokes().get(0).getTopStroke());
                    if (tabs.isFocused()) {
                        javafx.scene.layout.Region selectedTab =
                                (javafx.scene.layout.Region) tabs.lookup(".tab:selected");
                        assertEquals(Color.web("#f3d9aa"),
                                selectedTab.getBorder().getStrokes().get(0).getBottomStroke());
                    }
                    assertTrue(root.lookupAll(".app-title").isEmpty());
                    Parent grid = (Parent) tabs.getTabs().get(0).getContent();
                    Parent copies = (Parent) tabs.getTabs().get(1).getContent();
                    Parent grading = (Parent) tabs.getTabs().get(2).getContent();
                    SplitPane gradingSplitPane = (SplitPane) grading.lookup("#gradingSplitPane");
                    assertEquals(3, gradingSplitPane.getItems().size());
                    assertEquals(2, gradingSplitPane.getDividerPositions().length);
                    SplitPane gradingListsSplitPane = (SplitPane) grading.lookup("#gradingListsSplitPane");
                    assertEquals(javafx.geometry.Orientation.VERTICAL, gradingListsSplitPane.getOrientation());
                    assertEquals(3, gradingListsSplitPane.getItems().size());
                    SplitPane commentSectionsSplitPane = (SplitPane) grading.lookup("#commentSectionsSplitPane");
                    assertEquals(javafx.geometry.Orientation.VERTICAL, commentSectionsSplitPane.getOrientation());
                    assertEquals(3, commentSectionsSplitPane.getItems().size());
                    Parent summary = copies;
                    tabs.getSelectionModel().select(3);
                    Parent emptyStatistics = (Parent) tabs.getTabs().get(3).getContent();
                    assertTrue(emptyStatistics.lookup("#averagesTable").isDisabled());
                    assertTrue(emptyStatistics.lookup("#commentsTable").isDisabled());
                    assertEquals("0 copie(s)", ((javafx.scene.control.Label)
                            emptyStatistics.lookup("#groupSize")).getText());
                    tabs.getSelectionModel().select(0);
                    assertEquals(1, root.lookupAll(".menu-bar").size());
                    assertTrue(copies.lookupAll(".menu-bar").isEmpty());
                    assertTrue(((ComboBox<?>) root.lookup("#sessions")).getPrefWidth() >= 300);
                    assertTrue(((ComboBox<?>) root.lookup("#courses")).getPrefWidth() >= 300);
                    assertTrue(((ComboBox<?>) root.lookup("#evaluations")).getPrefWidth() >= 300);
                    assertTrue(copies.lookup("#addStudentsButton").isDisabled());
                    Button addStudentsHelp = (Button) copies.lookup("#addStudentsButton");
                    assertTrue(addStudentsHelp.getTooltip().getText().contains("sans dossier configuré"));
                    assertTrue(addStudentsHelp.getAccessibleHelp().contains("F1"));
                    assertNull(copies.lookup("#sourceHint"));
                    assertNull(copies.lookup("#exportHint"));
                    assertTrue(menuItem(root, "addStudentsMenuItem").isDisable());
                    assertNull(copies.lookup("#copies"));
                    @SuppressWarnings("unchecked")
                    TableView<SummaryController.SummaryRow> summaryTable =
                            (TableView<SummaryController.SummaryRow>) summary.lookup("#summaryTable");
                    assertTrue(summaryTable.isDisabled());
                    assertEquals("0 copie(s)", ((javafx.scene.control.Label) summary.lookup("#summaryInfo")).getText());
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
                    assertTrue(((javafx.scene.control.Label) root.lookup("#status")).getText().contains("Cours : Cours"));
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
                    assertFalse(copyLabel(main, secondCopy).contains("Beta"));
                    assertFalse(copyLabel(main, secondCopy).contains("7654321"));
                    selectSummaryCopy(summaryTable, secondCopy);
                    String anonymousStatus = ((javafx.scene.control.Label) root.lookup("#status")).getText();
                    assertTrue(anonymousStatus.contains("Cours : Cours modifié"));
                    assertTrue(anonymousStatus.contains("Copie sélectionnée : b"));
                    assertFalse(anonymousStatus.contains("Beta"));
                    assertFalse(anonymousStatus.contains("7654321"));
                    assertTrue(menuItem(copies, "editAssociationButton").isDisable());
                    selectSummaryCopy(summaryTable, firstCopy);
                    String selectedStatus = ((javafx.scene.control.Label) root.lookup("#status")).getText();
                    assertTrue(selectedStatus.contains("Copie sélectionnée : a"));
                    assertFalse(selectedStatus.contains("Alpha"));
                    assertFalse(selectedStatus.contains("À corriger"));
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
                    tabs.getSelectionModel().select(3);
                    Parent statistics = (Parent) tabs.getTabs().get(3).getContent();
                    TableView<?> averages = (TableView<?>) statistics.lookup("#averagesTable");
                    TableView<?> frequentComments = (TableView<?>) statistics.lookup("#commentsTable");
                    assertEquals("2 copie(s)", ((javafx.scene.control.Label) statistics.lookup("#groupSize")).getText());
                    assertEquals(1, averages.getItems().size());
                    assertEquals("8 / 10", averages.getColumns().get(2).getCellData(0));
                    assertEquals("1", averages.getColumns().get(3).getCellData(0));
                    assertTrue(frequentComments.getItems().isEmpty());
                    ComboBox<?> statisticsEvaluationSelector = (ComboBox<?>) root.lookup("#evaluations");
                    statisticsEvaluationSelector.getSelectionModel().clearSelection();
                    assertEquals("0 copie(s)", ((javafx.scene.control.Label) statistics.lookup("#groupSize")).getText());
                    assertTrue(averages.getItems().isEmpty());
                    statisticsEvaluationSelector.getSelectionModel().select(0);
                    assertEquals("2 copie(s)", ((javafx.scene.control.Label) statistics.lookup("#groupSize")).getText());
                    assertEquals("8 / 10", averages.getColumns().get(2).getCellData(0));
                    database.execute("INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id) VALUES(?,?,?)",
                            firstCopy, criterion, comment);
                    tabs.getSelectionModel().select(0);
                    tabs.getSelectionModel().select(3);
                    assertEquals(1, frequentComments.getItems().size());
                    assertEquals(longCommentText, frequentComments.getColumns().get(1).getCellData(0));
                    assertEquals("50 % (1/2)", frequentComments.getColumns().get(2).getCellData(0));
                    database.execute("DELETE FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?",
                            firstCopy, comment);
                    tabs.getSelectionModel().select(0);
                    assertEquals(2, summaryTable.getItems().size());
                    javafx.scene.control.Label summaryInfo =
                            (javafx.scene.control.Label) summary.lookup("#summaryInfo");
                    assertEquals("2 copie(s)", summaryInfo.getText());
                    VBox summaryContainer = (VBox) summaryTable.getParent();
                    assertTrue(summaryContainer.getChildren().indexOf(summaryInfo)
                            > summaryContainer.getChildren().indexOf(summaryTable));
                    javafx.scene.control.Label completionWarning =
                            (javafx.scene.control.Label) summary.lookup("#completionWarning");
                    assertTrue(completionWarning.isVisible());
                    assertTrue(completionWarning.getText().contains("2 copies"));
                    assertEquals("Alpha, A", summaryTable.getColumns().get(0).getCellData(0));
                    assertEquals("b", summaryTable.getColumns().get(0).getCellData(1));
                    assertEquals("", summaryTable.getColumns().get(1).getCellData(1));
                    assertEquals("8 (80 %)", summaryTable.getColumns().get(2).getCellData(0));
                    assertEquals("2", summaryTable.getColumns().get(3).getCellData(0));
                    assertEquals("", summaryTable.getColumns().get(3).getCellData(1));
                    assertEquals("Retard — 1.5 pt\nMatériel manquant — 0.5 pt",
                            summaryTable.getColumns().get(4).getCellData(0));
                    assertEquals("6 (60 %)", summaryTable.getColumns().get(5).getCellData(0));
                    assertEquals("À corriger", summaryTable.getColumns().get(6).getCellData(0));
                    assertEquals("Aucune", summaryTable.getColumns().get(4).getCellData(1));
                    assertEquals("a", summaryTable.getColumns().get(7).getCellData(0));
                    tabs.getSelectionModel().select(1);
                    tabs.applyCss();
                    tabs.layout();
                    gradingSplitPane.setDividerPosition(0, 0.3);
                    assertEquals(0.3, gradingSplitPane.getDividerPositions()[0], 0.02);
                    tabs.getSelectionModel().select(2);
                    tabs.applyCss();
                    tabs.layout();
                    gradingListsSplitPane.setDividerPosition(0, 0.3);
                    commentSectionsSplitPane.setDividerPosition(0, 0.3);
                    assertEquals(0.3, gradingListsSplitPane.getDividerPositions()[0], 0.02);
                    assertEquals(0.3, commentSectionsSplitPane.getDividerPositions()[0], 0.02);
                    tabs.getSelectionModel().select(1);
                    tabs.applyCss();
                    tabs.layout();
                    assertNotNull(tabs.getBorder());
                    assertFalse(tabs.getBorder().getStrokes().isEmpty());
                    Button addStudents = (Button) copies.lookup("#addStudentsButton");
                    assertTrue(contrast((Color) addStudents.getTextFill(),
                            (Color) addStudents.getBackground().getFills().get(0).getFill()) >= 4.5);
                    MenuBar bar = (MenuBar) root.lookup(".menu-bar");
                    assertTrue(menuItem(root, "exportKeyButton").isVisible());
                    assertTrue(menuItem(root, "restoreKeyButton").isVisible());
                    List<String> copyMenuIds = List.of("addCopyButton", "editAssociationButton", "anonymiseButton",
                            "exportCopyButton", "deleteCopyButton", "anonymiseAllButton", "exportAllButton",
                            "deleteAllCopiesButton", "assignedCopiesButton");
                    Menu copiesMenu = bar.getMenus().get(2);
                    for (String id : copyMenuIds) {
                        assertTrue(copiesMenu.getItems().stream().anyMatch(item -> id.equals(item.getId())), id);
                    }
                    assertTrue(bar.getMenus().get(0).getItems().stream()
                            .anyMatch(item -> "editEvaluationButton".equals(item.getId())));
                    assertTrue(bar.getMenus().get(1).getItems().stream()
                            .anyMatch(item -> "editPathsButton".equals(item.getId())));
                    javafx.geometry.Bounds barBounds = bar.localToScene(bar.getBoundsInLocal());
                    assertEquals(0, barBounds.getMinX(), 0.5);
                    assertEquals(0, barBounds.getMinY(), 0.5);
                    assertEquals(root.getScene().getWidth(), barBounds.getWidth(), 0.5);
                    javafx.scene.control.Label menuLabel =
                            (javafx.scene.control.Label) bar.lookup(".menu-button .label");
                    assertTrue(contrast((Color) menuLabel.getTextFill(),
                            (Color) bar.getBackground().getFills().get(0).getFill()) >= 4.5);
                    assertTrue(summaryTable.getTooltip().getText().contains("déductions"));
                    assertTrue(summaryTable.getTooltip().getText().contains("exporter"));
                    addStudents.requestFocus();
                    Event.fireEvent(addStudents, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F1,
                            false, false, false, false));
                    assertTrue(addStudents.getTooltip().isShowing());
                    Event.fireEvent(addStudents, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F1,
                            false, false, false, false));
                    assertFalse(addStudents.getTooltip().isShowing());
                    summaryTable.applyCss();
                    summaryTable.layout();
                    Button openSecondCopy = summaryTable.lookupAll(".table-cell").stream()
                            .filter(TableCell.class::isInstance).map(TableCell.class::cast)
                            .filter(cell -> cell.getTableColumn() == summaryTable.getColumns().get(8))
                            .filter(cell -> cell.getTableRow().getItem() instanceof SummaryController.SummaryRow row
                                    && row.copy().id() == secondCopy)
                            .map(TableCell::getGraphic).filter(Button.class::isInstance).map(Button.class::cast)
                            .findFirst().orElseThrow();
                    openSecondCopy.fire();
                    assertEquals(2, tabs.getSelectionModel().getSelectedIndex());
                    assertEquals(secondCopy, main.selectedCopy().id());
                    tabs.getSelectionModel().select(1);
                    selectSummaryCopy(summaryTable, firstCopy);
                    selectSummaryCopy(summaryTable, secondCopy);
                    assertEquals(secondCopy, main.selectedCopy().id());
                    selectSummaryCopy(summaryTable, firstCopy);
                    assertEquals(1, tabs.getSelectionModel().getSelectedIndex());
                    assertEquals(firstCopy, main.selectedCopy().id());
                    summaryTable.requestFocus();
                    summaryTable.applyCss();
                    summaryTable.layout();
                    TableRow<?> selectedRow = summaryTable.lookupAll(".table-row-cell").stream()
                            .filter(TableRow.class::isInstance).map(TableRow.class::cast)
                            .filter(TableRow::isSelected).findFirst().orElseThrow();
                    TableCell<?, ?> selectedCell = selectedRow.lookupAll(".table-cell").stream()
                            .filter(TableCell.class::isInstance).map(TableCell.class::cast)
                            .filter(cell -> cell.getBorder() != null && !cell.getBorder().getStrokes().isEmpty())
                            .findFirst().orElseThrow();
                    Color separator = (Color) selectedCell.getBorder().getStrokes().get(0).getRightStroke();
                    assertTrue(separator.getOpacity() <= 0.2);
                    TableColumn<SummaryController.SummaryRow, ?> nameColumn = summaryTable.getColumns().get(0);
                    nameColumn.setSortType(TableColumn.SortType.DESCENDING);
                    summaryTable.getSortOrder().add(nameColumn);
                    selectSummaryCopy(summaryTable, secondCopy);
                    assertEquals(secondCopy, ((Row) ((ComboBox<?>) grading.lookup("#gradingCopy")).getValue()).id());
                    main.refreshAll();
                    assertEquals(secondCopy, summaryTable.getSelectionModel().getSelectedItem().copy().id());
                    assertEquals(secondCopy, main.selectedCopy().id());
                    summaryTable.getSelectionModel().clearSelection();
                    assertNull(main.selectedCopy());
                    assertTrue(menuItem(copies, "deleteCopyButton").isDisable());
                    summaryTable.getSortOrder().clear();
                    selectSummaryCopy(summaryTable, firstCopy);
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
                    assertTrue(grid.lookup("#deleteBlockButton").isDisabled());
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
                    assertTrue(menuItem(copies, "editAssociationButton").isDisable());
                    assertTrue(menuItem(copies, "exportCopyButton").isDisable());
                    assertTrue(menuItem(copies, "exportAllButton").isDisable());
                    assertTrue(copyLabel(main, firstCopy).contains("À corriger"));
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
                    selectSummaryCopy(summaryTable, firstCopy);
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
                    database.execute("INSERT INTO note(copie_id,cible,points) VALUES(?,?,?)",
                            firstCopy, "C:" + criterion, 7);
                    main.refreshAll();
                    Button transferCorrection = (Button) grading.lookup("#transferCorrectionButton");
                    TextField transferPoints = (TextField) grading.lookup("#criterionPoints");
                    transferPoints.setText("invalide");
                    assertTrue(transferCorrection.isDisabled());
                    transferPoints.setText("7");
                    interactWithDialog(stage, transferCorrection, dialog -> {
                        ComboBox<?> destination = (ComboBox<?>) dialog.lookup("#transferDestination");
                        assertEquals(1, destination.getItems().size());
                        assertFalse(destination.getItems().get(0).toString().contains("Beta"));
                        assertTrue(((CheckBox) dialog.lookup("#resetSourceCorrection")).isSelected());
                        assertTrue(dialog.lookupButton(ButtonType.OK).isDisabled());
                        destination.getSelectionModel().selectFirst();
                    });
                    assertTrue(database.query("SELECT * FROM note WHERE copie_id=?", firstCopy).isEmpty());
                    assertEquals(7, ((Number) database.query("SELECT points FROM note WHERE copie_id=?",
                            secondCopy).get(0).get("points")).intValue());
                    nextCopy.fire();
                    interactWithDialog(stage, transferCorrection, dialog -> {
                        ((ComboBox<?>) dialog.lookup("#transferDestination")).getSelectionModel().selectFirst();
                        ((CheckBox) dialog.lookup("#resetSourceCorrection")).setSelected(false);
                    });
                    assertEquals(1, database.query("SELECT * FROM note WHERE copie_id=?", firstCopy).size());
                    assertEquals(1, database.query("SELECT * FROM note WHERE copie_id=?", secondCopy).size());
                    database.execute("UPDATE note SET points=4 WHERE copie_id=?", firstCopy);
                    AtomicReference<Throwable> confirmationFailure = new AtomicReference<>();
                    interactWithDialog(stage, transferCorrection, dialog -> {
                        ((ComboBox<?>) dialog.lookup("#transferDestination")).getSelectionModel().selectFirst();
                        Platform.runLater(() -> {
                            DialogPane confirmation = null;
                            try {
                                confirmation = (DialogPane) Window.getWindows().stream()
                                        .filter(window -> window.isShowing() && window != stage
                                                && window.getScene() != null
                                                && window.getScene().getRoot() instanceof DialogPane)
                                        .reduce((first, second) -> second).orElseThrow().getScene().getRoot();
                                assertTrue(confirmation.getContentText().contains("remplacer"));
                            } catch (Throwable failure) {
                                confirmationFailure.set(failure);
                            } finally {
                                if (confirmation != null) {
                                    ((Button) confirmation.lookupButton(ButtonType.CANCEL)).fire();
                                }
                            }
                        });
                    });
                    assertNull(confirmationFailure.get());
                    assertEquals(4, ((Number) database.query("SELECT points FROM note WHERE copie_id=?",
                            firstCopy).get(0).get("points")).intValue());
                    assertEquals(7, ((Number) database.query("SELECT points FROM note WHERE copie_id=?",
                            secondCopy).get(0).get("points")).intValue());
                    database.execute("DELETE FROM note WHERE copie_id IN (?,?)", firstCopy, secondCopy);
                    previousCopy.fire();
                    main.refreshAll();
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
                    assertFalse(criteria.getItems().get(0).toString().contains("Pondération suggérée"));
                    assertFalse(criteria.getItems().get(0).toString().contains("Indicateurs :"));
                    assertEquals(Pos.CENTER_LEFT, ((HBox) criterionPoints.getParent()).getAlignment());
                    assertEquals(0, ((Number) ((Row) criteria.getItems().get(0)).data()
                            .get("points_entered")).intValue());
                    assertTrue(criteria.getItems().get(0).toString().contains("Points non saisis"));
                    assertTrue(((ListView<?>) grading.lookup("#gradingBlocks")).getTooltip().getText().contains("Espace"));
                    root.applyCss();
                    root.layout();
                    assertTrue(criteria.lookupAll(".list-cell").stream()
                            .filter(ListCell.class::isInstance).map(ListCell.class::cast)
                            .anyMatch(cell -> cell.getItem() instanceof Row row && row.id() == criterion
                                    && cell.getPseudoClassStates().contains(
                                            PseudoClass.getPseudoClass("points-missing"))));
                    assertNull(grading.lookup("#quickPoints"));
                    database.execute("INSERT INTO choix(copie_id,critere_id,bloc_id,serie_id) "
                                    + "VALUES(?,?,?,(SELECT serie_id FROM bloc WHERE id=?))",
                            firstCopy, criterion, block, block);
                    criterionPoints.setText("5");
                    assertEquals(5.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "C:" + criterion).get(0).get("points")).doubleValue());
                    assertEquals("Note totale : 2 points (20 %)", copyTotal.getText());
                    criterionPoints.setText("0");
                    assertEquals(0.0, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?", firstCopy, "C:" + criterion)
                            .get(0).get("points")).doubleValue());
                    assertTrue(copyLabel(main, firstCopy).contains("Corrigée"));
                    tabs.getSelectionModel().select(1);
                    root.applyCss();
                    root.layout();
                    assertTrue(summaryTable.lookupAll(".table-row-cell").stream()
                            .filter(javafx.scene.control.TableRow.class::isInstance)
                            .map(javafx.scene.control.TableRow.class::cast)
                            .anyMatch(row -> row.getItem() instanceof SummaryController.SummaryRow item
                                    && item.copy().id() == firstCopy
                                    && row.getPseudoClassStates().contains(PseudoClass.getPseudoClass("corrected"))));
                    tabs.getSelectionModel().select(2);
                    assertEquals("Note totale : -3 points (-30 %)", copyTotal.getText());
                    assertEquals(1, ((Number) ((Row) criteria.getItems().get(0)).data()
                            .get("points_entered")).intValue());
                    assertFalse(criteria.getItems().get(0).toString().contains("Points non saisis"));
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
                    database.execute("UPDATE critere SET ponderation=10 WHERE id=?", criterion);
                    main.refreshAll();
                    assertEquals("Note totale : 2.9 points (29 %)", copyTotal.getText());
                    ListView<?> blocks = (ListView<?>) grading.lookup("#gradingBlocks");
                    assertTrue(blocks.getItems().stream().map(Object::toString)
                            .anyMatch(label -> label.contains("Bien 0 – 59 — critère 0 – 5.9")));
                    assertNoSquareBrackets(blocks);
                    assertNoSquareBrackets((ListView<?>) grid.lookup("#levels"));
                    assertNull(grading.lookup("#selectBlockButton"));
                    clickBlock(blocks, 2);
                    assertFalse(blocks.getItems().get(2).toString().contains("["));
                    assertNull(grading.lookup("#toggleCommentButton"));
                    assertNull(grading.lookup("#editCommentButton"));
                    assertNull(grading.lookup("#deleteCommentButton"));
                    assertNull(grading.lookup("#hideCommentButton"));
                    assertEquals(0, database.query("SELECT * FROM choix WHERE copie_id=? AND bloc_id=?", firstCopy, block).size());
                    clickBlock(blocks, 2);
                    assertEquals(1, database.query("SELECT * FROM choix WHERE copie_id=? AND bloc_id=?",
                            firstCopy, block).size());
                    clickBlock(blocks, 2);
                    assertEquals(0, database.query("SELECT * FROM choix WHERE copie_id=? AND bloc_id=?",
                            firstCopy, block).size());
                    Event.fireEvent(blocks, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                            false, false, false, false));
                    assertTrue(blocks.getItems().get(2).toString().startsWith("✓ "));
                    assertEquals(1, database.query("SELECT * FROM choix WHERE copie_id=? AND bloc_id=?",
                            firstCopy, block).size());
                    Event.fireEvent(blocks, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.SPACE,
                            false, false, false, false));
                    assertTrue(blocks.getItems().get(2).toString().startsWith("○ "));
                    assertEquals(0, database.query("SELECT * FROM choix WHERE copie_id=? AND bloc_id=?",
                            firstCopy, block).size());
                    clickBlock(blocks, 0);
                    clickBlock(blocks, 1);
                    assertEquals(1, database.query("SELECT * FROM choix WHERE copie_id=? AND critere_id=?",
                            firstCopy, criterion).size());
                    ListView<?> comments = (ListView<?>) grading.lookup("#criterionComments");
                    assertEquals(1, comments.getItems().size());
                    blocks.getSelectionModel().clearSelection();
                    assertEquals(1, comments.getItems().size());
                    comments.getSelectionModel().select(0);
                    assertTrue(grading.lookup("#overrideCommentButton").isDisabled());
                    assertEquals(0, database.query("SELECT * FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?",
                            firstCopy, comment).size());
                    assertFalse(commentCheckBox(comments, comment).isSelected());
                    commentCheckBox(comments, comment).fire();
                    CheckBox selectedComment = commentCheckBox(comments, comment);
                    assertTrue(selectedComment.isSelected());
                    selectedComment.pseudoClassStateChanged(PseudoClass.getPseudoClass("focused"), true);
                    selectedComment.applyCss();
                    assertTrue(selectedComment.getBorder() == null
                            || selectedComment.getBorder().getStrokes().isEmpty());
                    javafx.scene.layout.Region checkBoxBox =
                            (javafx.scene.layout.Region) selectedComment.lookup(".box");
                    assertNotNull(checkBoxBox);
                    assertTrue(checkBoxBox.getBackground().getFills().stream()
                            .anyMatch(fill -> Color.web("#495c9a").equals(fill.getFill())));
                    assertTrue(checkBoxBox.getBackground().getFills().stream()
                            .noneMatch(fill -> Color.web("#9a5708").equals(fill.getFill())
                                    || Color.web("#f3d9aa").equals(fill.getFill())
                                    || Color.web("#a65d08").equals(fill.getFill())));
                    selectedComment.pseudoClassStateChanged(PseudoClass.getPseudoClass("focused"), false);
                    assertFalse(grading.lookup("#overrideCommentButton").isDisabled());
                    assertEquals(1, database.query("SELECT * FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?", firstCopy, comment).size());
                    plagiarism.fire();
                    assertEquals(1, ((Number) database.query("SELECT plagiat FROM copie WHERE id=?", firstCopy)
                            .get(0).get("plagiat")).intValue());
                    assertEquals("Note totale : 0 points (plagiat)", copyTotal.getText());
                    assertTrue(copyLabel(main, firstCopy).contains("Plagiat"));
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
                    javafx.scene.control.Label suggestion = (javafx.scene.control.Label) grading.lookup("#suggestedPoints");
                    assertEquals("Suggérée : 8", suggestion.getText());
                    String pointsBeforeSuggestion = criterionPoints.getText();
                    ((Button) grading.lookup("#applySuggestionButton")).fire();
                    assertEquals("8", criterionPoints.getText());
                    assertEquals(8.0, ((Number) database.query("SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "C:" + criterion).get(0).get("points")).doubleValue());
                    assertEquals("←", ((Button) grading.lookup("#applySuggestionButton")).getText());
                    criterionPoints.setText(pointsBeforeSuggestion);
                    assertEquals(1, database.query("SELECT * FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?",
                            firstCopy, comment).size());
                    assertTrue(comments.getItems().get(0).toString()
                            .contains("(-2) " + longCommentText));
                    assertNoSquareBrackets(criteria);
                    assertNoSquareBrackets(comments);
                    assertNull(grading.lookup("#copyCommentButton"));
                    interactWithDialog(stage, (Button) grading.lookup("#overrideCommentButton"), dialog ->
                            formInputs(dialog).get(0).setText("3"));
                    commentButton(comments, comment, "copy").fire();
                    assertEquals("(-3) " + longCommentText, Clipboard.getSystemClipboard().getString());
                    assertEquals("⚙", commentButton(comments, comment, "edit").getText());
                    assertNotNull(commentButton(comments, comment, "move").getTooltip());
                    double originalWidth = root.getLayoutBounds().getWidth();
                    double originalHeight = root.getLayoutBounds().getHeight();
                    root.resize(1000, originalHeight);
                    assertEquals(1000, root.getLayoutBounds().getWidth(), 0.5);
                    root.applyCss();
                    root.layout();
                    for (String action : List.of("visibility", "copy", "move", "edit", "delete")) {
                        Button rowAction = commentButton(comments, comment, action);
                        var bounds = comments.sceneToLocal(rowAction.localToScene(rowAction.getBoundsInLocal()));
                        assertTrue(bounds.getMinX() >= 0 && bounds.getMaxX() <= comments.getWidth(),
                                "Action hors de la liste à la largeur minimale : " + action);
                    }
                    root.resize(originalWidth, originalHeight);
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
                    ListView<?> deletableIndicatorComments = (ListView<?>) grading.lookup("#comments");
                    assertTrue(commentCheckBox(deletableIndicatorComments, deletableComment).isSelected());
                    interactWithDialog(stage, commentButton(deletableIndicatorComments, deletableComment, "delete"), dialog -> {
                        assertTrue(dialog.getContentText().contains("2 copies"));
                        assertTextFullyVisible(dialog);
                    });
                    assertTrue(database.query("SELECT id FROM commentaire WHERE id=?", deletableComment).isEmpty());
                    assertTrue(database.query("SELECT * FROM commentaire_choisi WHERE commentaire_id=?",
                            deletableComment).isEmpty());
                    assertEquals(1, comments.getItems().size());
                    comments.getSelectionModel().select(0);

                    copySelector.getSelectionModel().select(1);
                    assertEquals(secondCopy, summaryTable.getSelectionModel().getSelectedItem().copy().id());
                    assertTrue(menuItem(copies, "anonymiseButton").isDisable());
                    assertFalse(menuItem(copies, "deanonymiseButton").isDisable());
                    assertTrue(criteria.getItems().get(0).toString().startsWith("○ "));
                    assertFalse(commentCheckBox(comments, comment).isSelected());
                    interactWithDialog(stage, commentButton(comments, comment, "move"), dialog ->
                            assertTrue(dialog.getContentText().contains("déjà appliqué")));
                    assertEquals(criterion, ((Number) database.query(
                            "SELECT critere_id FROM commentaire WHERE id=?", comment)
                            .get(0).get("critere_id")).longValue());
                    assertEquals(3.0, ((Number) database.query(
                            "SELECT perte_override FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?",
                            firstCopy, comment).get(0).get("perte_override")).doubleValue());
                    assertTrue(grading.lookup("#overrideCommentButton").isDisabled());
                    copySelector.getSelectionModel().select(0);
                    assertTrue(criteria.getItems().get(0).toString().startsWith("✓ "));
                    assertTrue(commentCheckBox(comments, comment).isSelected());

                    Path longExportDirectory = java.nio.file.Files.createDirectory(
                            temp.resolve("dossier_exportation_" + "x".repeat(100)));
                    interactWithDialog(stage, menuItem(root, "editPathsButton"), dialog -> {
                        assertTrue(dialog.lookup("#source").isDisabled());
                        assertTrue(dialog.lookup("#chooseSourceButton").isDisabled());
                        TextField destination = (TextField) dialog.lookup("#destination");
                        destination.setText(temp.resolve("inexistant").toString());
                        assertTrue(dialog.lookupButton(ButtonType.OK).isDisabled());
                        destination.setText(longExportDirectory.toString());
                        assertFalse(dialog.lookupButton(ButtonType.OK).isDisabled());
                    });
                    assertEquals(longExportDirectory.toString(), database.query(
                            "SELECT exports FROM evaluation WHERE id=?", evaluation).get(0).get("exports"));
                    assertEquals(firstCopy, ((Row) copySelector.getSelectionModel().getSelectedItem()).id());
                    assertFalse(menuItem(copies, "exportCopyButton").isDisable());
                    assertFalse(menuItem(copies, "exportAllButton").isDisable());
                    interactWithDialog(stage, menuItem(copies, "exportCopyButton"), dialog -> {
                        TextArea directory = (TextArea) dialog.lookup("#exportDirectory");
                        TextArea directoryName = (TextArea) dialog.lookup("#exportDirectoryName");
                        TextArea filename = (TextArea) dialog.lookup("#exportFilename");
                        assertEquals(longExportDirectory.toString(), directory.getText());
                        assertEquals(longExportDirectory.getFileName().toString(), directoryName.getText());
                        assertEquals("Alpha, A.docx", filename.getText());
                        assertTrue(directory.isWrapText());
                        assertTrue(directoryName.isWrapText());
                        assertTrue(filename.isWrapText());
                        assertFalse(directory.isEditable());
                        assertTrue(directory.getWidth() > 0);
                        javafx.scene.text.Text unwrapped = new javafx.scene.text.Text(directoryName.getText());
                        unwrapped.setFont(directoryName.getFont());
                        assertTrue(unwrapped.getLayoutBounds().getWidth() > directoryName.getWidth());
                        unwrapped.setWrappingWidth(directoryName.getWidth() - 24);
                        assertTrue(unwrapped.getLayoutBounds().getHeight() <= directoryName.getHeight() - 12);
                    });
                    assertTrue(java.nio.file.Files.isRegularFile(longExportDirectory.resolve("Alpha, A.docx")));
                    database.execute("UPDATE evaluation SET exports=? WHERE id=?", temp.toString(), evaluation);
                    main.refreshAll();
                    database.execute("UPDATE copie SET nom='',prenom='',anonyme=0 WHERE id=?", secondCopy);
                    main.refreshAll();
                    Row unassociatedCopy = copySelector.getItems().stream().map(Row.class::cast)
                            .filter(row -> row.id() == secondCopy).findFirst().orElseThrow();
                    copySelector.getSelectionModel().select(copySelector.getItems().indexOf(unassociatedCopy));
                    assertFalse(menuItem(copies, "exportCopyButton").isDisable());
                    assertFalse(menuItem(copies, "exportAllButton").isDisable());
                    assertFalse(main.copies().stream().map(Object::toString)
                            .anyMatch(label -> label.contains("association à compléter")));
                    interactWithDialog(stage, menuItem(copies, "editAssociationButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Alpha");
                        inputs.get(1).setText("A");
                    });
                    assertFalse(menuItem(copies, "exportCopyButton").isDisable());
                    assertTrue(menuItem(copies, "exportAllButton").isDisable());
                    interactWithDialog(stage, menuItem(copies, "editAssociationButton"), dialog ->
                            formInputs(dialog).get(0).setText("Nom/interdit"));
                    assertTrue(menuItem(copies, "exportCopyButton").isDisable());
                    assertTrue(menuItem(copies, "exportAllButton").isDisable());
                    interactWithDialog(stage, menuItem(copies, "editAssociationButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Beta");
                        inputs.get(1).setText("B");
                        inputs.get(2).setText("0012345");
                    });
                    assertEquals("0012345", database.query("SELECT da FROM copie WHERE id=?", secondCopy)
                            .get(0).get("da"));
                    assertTrue(main.copies().stream()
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
                    ListView<?> gridBlocks = (ListView<?>) grid.lookup("#blocks");
                    Row blockToRemove = gridBlocks.getItems().stream().map(Row.class::cast)
                            .filter(row -> row.toString().contains("Deuxième bloc faible"))
                            .findFirst().orElseThrow();
                    database.execute("INSERT OR IGNORE INTO choix(copie_id,critere_id,bloc_id) VALUES(?,?,?)",
                            firstCopy, criterion, blockToRemove.id());
                    gridBlocks.getSelectionModel().select(gridBlocks.getItems().indexOf(blockToRemove));
                    Button deleteBlockButton = (Button) grid.lookup("#deleteBlockButton");
                    assertFalse(deleteBlockButton.isDisabled());
                    interactWithDialog(stage, deleteBlockButton, dialog -> {
                        assertTrue(dialog.getContentText().contains("Deuxième bloc faible"));
                        assertTrue(dialog.getContentText().contains("Faible"));
                    });
                    assertTrue(database.query("SELECT id FROM bloc WHERE id=?", blockToRemove.id()).isEmpty());
                    assertTrue(database.query("SELECT * FROM choix WHERE bloc_id=?", blockToRemove.id()).isEmpty());
                    assertTrue(gridBlocks.getItems().stream().map(Object::toString)
                            .anyMatch(label -> label.contains("Description faible")));
                    assertEquals(2, gridBlocks.getItems().size());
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
                    assertTrue(copyLabel(main, firstCopy).contains("À corriger"));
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
                        inputs.get(0).setText(
                                "Une description d'indicateur assez longue pour tester la largeur de saisie");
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
                    long createdIndicator = ((Number) database.query(
                            "SELECT id FROM indicateur WHERE critere_id=? ORDER BY ordre,id LIMIT 1",
                            createdCriterion).get(0).get("id")).longValue();
                    CheckBox criterionCommentScope = (CheckBox) grading.lookup("#criterionCommentScope");
                    assertTrue(criterionCommentScope.isVisible());
                    assertFalse(criterionCommentScope.isSelected());
                    interactWithDialog(stage, (Button) grading.lookup("#addCommentButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Commentaire lié au premier indicateur");
                        inputs.get(1).setText("0.5");
                    });
                    long indicatorComment = ((Number) database.query(
                            "SELECT id FROM commentaire WHERE texte=?", "Commentaire lié au premier indicateur")
                            .get(0).get("id")).longValue();
                    assertEquals(createdIndicator, ((Number) database.query(
                            "SELECT indicateur_id FROM commentaire WHERE id=?", indicatorComment)
                            .get(0).get("indicateur_id")).longValue());
                    criterionCommentScope.setSelected(true);
                    interactWithDialog(stage, (Button) grading.lookup("#addCommentButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Commentaire lié au critère");
                        inputs.get(1).setText("0.5");
                    });
                    long criterionScopedComment = ((Number) database.query(
                            "SELECT id FROM commentaire WHERE texte=?", "Commentaire lié au critère")
                            .get(0).get("id")).longValue();
                    assertNull(database.query("SELECT indicateur_id FROM commentaire WHERE id=?",
                            criterionScopedComment).get(0).get("indicateur_id"));
                    @SuppressWarnings("unchecked")
                    ListView<Row> criterionComments = (ListView<Row>) grading.lookup("#criterionComments");
                    assertTrue(criterionComments.getItems().stream()
                            .anyMatch(row -> row.id() == criterionScopedComment));
                    criterionCommentScope.setSelected(false);
                    @SuppressWarnings("unchecked")
                    ListView<Row> indicatorComments = (ListView<Row>) grading.lookup("#comments");
                    assertTrue(indicatorComments.getItems().stream().anyMatch(row -> row.id() == indicatorComment));
                    gradingIndicators.getSelectionModel().select(1);
                    assertTrue(indicatorComments.getItems().stream().noneMatch(row -> row.id() == indicatorComment));
                    gradingIndicators.getSelectionModel().select(0);
                    assertTrue(indicatorComments.getItems().stream().anyMatch(row -> row.id() == indicatorComment));

                    HBox firstIndicatorRow = (HBox) indicatorPointsContainer.getChildren().get(0);
                    HBox secondIndicatorRow = (HBox) indicatorPointsContainer.getChildren().get(1);
                    TextField indicatorPoints = (TextField) firstIndicatorRow.getChildren().get(1);
                    TextField secondaryIndicatorPoints = (TextField) secondIndicatorRow.getChildren().get(1);
                    assertEquals("(2) Une description d'indicateur assez longue pour tester la largeur de saisie",
                            ((javafx.scene.control.Label) firstIndicatorRow.getChildren().get(0)).getText());
                    assertEquals(4, indicatorPoints.getPrefColumnCount());
                    assertTrue(indicatorPoints.getMinWidth() >= 64);
                    assertNull(grading.lookup("#quickPoints-" + secondaryIndicator));
                    secondaryIndicatorPoints.setText("0.5");
                    assertEquals(0.5, ((Number) database.query(
                            "SELECT points FROM note WHERE copie_id=? AND cible=?",
                            firstCopy, "I:" + createdCriterion + ":" + secondaryIndicator)
                            .get(0).get("points")).doubleValue());
                    secondaryIndicatorPoints.setText("");
                    indicatorPoints.setText("2.6");
                    assertTrue(((javafx.scene.control.Label) grading.lookup("#indicatorPointsHint")).isVisible());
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
                    assertFalse(criterionCommentScope.isVisible());
                    interactWithDialog(stage, (Button) grading.lookup("#addCommentButton"), dialog -> {
                        List<TextInputControl> inputs = formInputs(dialog);
                        inputs.get(0).setText("Commentaire par indicateur en mode critère");
                        inputs.get(1).setText("0.5");
                    });
                    long criterionModeIndicatorComment = ((Number) database.query(
                            "SELECT id FROM commentaire WHERE texte=?",
                            "Commentaire par indicateur en mode critère").get(0).get("id")).longValue();
                    assertEquals(createdIndicator, ((Number) database.query(
                            "SELECT indicateur_id FROM commentaire WHERE id=?", criterionModeIndicatorComment)
                            .get(0).get("indicateur_id")).longValue());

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
                    assertTrue(copyLabel(main, firstCopy).contains("À corriger"));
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
                    @SuppressWarnings("unchecked")
                    ListView<Row> linkedComments = (ListView<Row>) grading.lookup("#criterionComments");
                    Row linkedComment = linkedComments.getItems().stream().map(Row.class::cast)
                            .filter(row -> row.id() == comment).findFirst().orElseThrow();
                    assertEquals(1.5, ((Number) linkedComment.data().get("perte_override")).doubleValue());
                    Row linkedCriterionSelection = gradingCriteriaForLink.getSelectionModel().getSelectedItem();
                    assertEquals(((Number) linkedCriterionSelection.data().get("ponderation")).doubleValue() - 1.5,
                            ((Number) linkedCriterionSelection.data().get("suggested_ponderation")).doubleValue(),
                            1e-9);
                    @SuppressWarnings("unchecked")
                    ListView<Row> hiddenComments = (ListView<Row>) grading.lookup("#hiddenComments");
                    Button hideCommentButton = commentButton(linkedComments, comment, "visibility");
                    assertEquals("▼", hideCommentButton.getText());
                    hideCommentButton.fire();
                    assertTrue(linkedComments.getItems().stream().map(Row.class::cast)
                            .noneMatch(row -> row.id() == comment));
                    assertTrue(hiddenComments.getItems().stream().map(Row.class::cast)
                            .anyMatch(row -> row.id() == comment));
                    assertEquals(1, ((Number) database.query(
                            "SELECT masque FROM commentaire WHERE id=?", comment).get(0).get("masque")).intValue());
                    assertEquals(1, database.query(
                            "SELECT * FROM commentaire_choisi WHERE copie_id=? AND critere_id=? AND commentaire_id=?",
                            firstCopy, linkedCriterion, comment).size());
                    assertTrue(commentCheckBox(hiddenComments, comment).isSelected());
                    hideCommentButton = commentButton(hiddenComments, comment, "visibility");
                    assertEquals("▲", hideCommentButton.getText());
                    hideCommentButton.fire();
                    assertTrue(linkedComments.getItems().stream().map(Row.class::cast)
                            .anyMatch(row -> row.id() == comment));
                    assertTrue(hiddenComments.getItems().stream().map(Row.class::cast)
                            .noneMatch(row -> row.id() == comment));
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
                        assertTrue(((ComboBox<?>) dialog.lookup("#associationType")).getTooltip().getText()
                                .contains("équipe"));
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
                    interactWithDialog(stage, (Button) copies.lookup("#addStudentsButton"), dialog -> {
                        TextField name = (TextField) dialog.lookup("#batchStudentName");
                        TextField firstName = (TextField) dialog.lookup("#batchStudentFirstName");
                        TextField da = (TextField) dialog.lookup("#batchStudentNumber");
                        Button addStudent = (Button) dialog.lookup("#batchAddButton");
                        assertTrue(addStudent.isDisabled());
                        name.setText("Invalide/");
                        firstName.setText("Élève");
                        assertTrue(addStudent.isDisabled());
                        name.setText("Lot");
                        firstName.setText("Physique");
                        da.setText("1234567");
                        addStudent.fire();
                        assertEquals("", name.getText());
                        assertTrue(addStudent.isDisabled());
                        assertTrue(java.nio.file.Files.isDirectory(temp.resolve("Lot, Physique")));
                    });
                    assertEquals("1234567", database.query(
                            "SELECT da FROM copie WHERE evaluation_id=? AND dossier=?",
                            evaluation, "Lot, Physique").get(0).get("da"));
                    database.execute("DELETE FROM copie WHERE evaluation_id=? AND dossier=?",
                            evaluation, "Lot, Physique");
                    main.refreshAll();
                    selectSummaryCopy(summaryTable, addedCopy);
                    interactWithDialog(stage, menuItem(copies, "deleteCopyButton"), dialog ->
                            assertTrue(dialog.getContentText().contains("conservé")));
                    assertTrue(database.query("SELECT id FROM copie WHERE id=?", addedCopy).isEmpty());
                    assertEquals("2 copie(s)", summaryInfo.getText());
                    assertNull(summaryTable.getSelectionModel().getSelectedItem());
                    assertNull(main.selectedCopy());
                    assertTrue(menuItem(copies, "deleteCopyButton").isDisable());
                    assertNull(((ComboBox<?>) grading.lookup("#gradingCopy")).getValue());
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
                        inputs.get(2).setText("2345678");
                    });
                    assertEquals("2345678", database.query(
                            "SELECT da FROM copie WHERE evaluation_id=? AND dossier=?",
                            evaluation, "Sans dossier, Copie").get(0).get("da"));
                    assertFalse(java.nio.file.Files.exists(temp.resolve("Sans dossier, Copie")));
                    interactWithDialog(stage, addEmptyCopy, dialog -> {
                        ((ComboBox<?>) dialog.lookup("#associationType")).getSelectionModel().select(1);
                        List<TextInputControl> inputs = formInputs(dialog);
                        assertFalse(inputs.get(1).isVisible());
                        assertFalse(inputs.get(2).isVisible());
                        inputs.get(0).setText("Équipe vide");
                    });
                    Map<String, Object> emptyTeam = database.query(
                            "SELECT dossier,association_type,nom,prenom,da FROM copie "
                                    + "WHERE evaluation_id=? AND dossier=?",
                            evaluation, "Équipe vide").get(0);
                    assertEquals("EQUIPE", emptyTeam.get("association_type"));
                    assertEquals("Équipe vide", emptyTeam.get("nom"));
                    assertEquals("", emptyTeam.get("prenom"));
                    assertEquals("", emptyTeam.get("da"));
                    assertFalse(java.nio.file.Files.exists(temp.resolve("Équipe vide")));
                    interactWithDialog(stage, menuItem(root, "addStudentsMenuItem"), dialog -> {
                        TextField name = (TextField) dialog.lookup("#batchStudentName");
                        TextField firstName = (TextField) dialog.lookup("#batchStudentFirstName");
                        TextField da = (TextField) dialog.lookup("#batchStudentNumber");
                        Button addStudent = (Button) dialog.lookup("#batchAddButton");
                        name.setText("Lot");
                        firstName.setText("Un");
                        da.setText("7654321");
                        addStudent.fire();
                        name.setText("Lot");
                        firstName.setText("Deux");
                        addStudent.fire();
                        name.setText("Lot");
                        firstName.setText("Deux");
                        addStudent.fire();
                        assertEquals("Lot", name.getText());
                        assertEquals("Deux", firstName.getText());
                    });
                    assertEquals("7654321", database.query(
                            "SELECT da FROM copie WHERE evaluation_id=? AND dossier=?",
                            evaluation, "Lot, Un").get(0).get("da"));
                    assertEquals(1, database.query("SELECT id FROM copie WHERE evaluation_id=? AND dossier=?",
                            evaluation, "Lot, Deux").size());
                    assertFalse(java.nio.file.Files.exists(temp.resolve("Lot, Un")));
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
                    Row copyWithoutAssociation = main.copies().stream()
                            .filter(row -> "illisible".equals(row.data().get("dossier")))
                            .findFirst().orElseThrow();
                    selectSummaryCopy(summaryTable, copyWithoutAssociation.id());
                    interactWithDialog(stage, menuItem(copies, "editAssociationButton"), dialog -> {
                        ((ComboBox<?>) dialog.lookup("#associationType")).getSelectionModel().select(1);
                        List<TextInputControl> inputs = formInputs(dialog);
                        assertEquals(3, inputs.size());
                        assertFalse(inputs.get(1).isVisible());
                        assertFalse(inputs.get(2).isVisible());
                        inputs.get(0).setText("Équipe des hiboux");
                        assertFalse(dialog.lookupButton(ButtonType.OK).isDisabled());
                    });
                    Map<String, Object> teamAssociation = database.query(
                            "SELECT association_type,nom,prenom,da FROM copie WHERE id=?",
                            copyWithoutAssociation.id()).get(0);
                    assertEquals("EQUIPE", teamAssociation.get("association_type"));
                    assertEquals("Équipe des hiboux", teamAssociation.get("nom"));
                    assertEquals("", teamAssociation.get("prenom"));
                    assertEquals("", teamAssociation.get("da"));
                    assertTrue(copyLabel(main, copyWithoutAssociation.id())
                            .contains("Équipe : Équipe des hiboux"));
                    assertEquals(copyWithoutAssociation.id(), summaryTable.getSelectionModel()
                            .getSelectedItem().copy().id());
                    TableView<?> summaryRows = (TableView<?>) summary.lookup("#summaryTable");
                    TableColumn<?, ?> associationColumn = (TableColumn<?, ?>) summaryRows.getColumns().get(0);
                    assertEquals("Élève ou équipe", associationColumn.getText());
                    boolean teamShownInSummary = false;
                    for (int row = 0; row < summaryRows.getItems().size(); row++) {
                        if ("Équipe : Équipe des hiboux".equals(associationColumn.getCellData(row))) {
                            teamShownInSummary = true;
                            break;
                        }
                    }
                    assertTrue(teamShownInSummary);

                    long moveSource = database.insert(
                            "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                            evaluation, "", "Source du déplacement", "Indicateur source", 10);
                    long linkedSource = database.insert(
                            "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation,rubrique_id) "
                                    + "VALUES(?,?,?,?,?,?)",
                            evaluation, "", "Source liée", "Indicateur source", 10, moveSource);
                    long moveTarget = database.insert(
                            "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                            evaluation, "", "Destination", "Indicateur destination", 10);
                    long linkedTarget = database.insert(
                            "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation,rubrique_id) "
                                    + "VALUES(?,?,?,?,?,?)",
                            evaluation, "", "Destination liée", "Indicateur destination", 10, moveTarget);
                    long otherEvaluation = database.insert(
                            "INSERT INTO evaluation(cours_id,nom) VALUES(?,?)", course, "Autre évaluation");
                    database.insert(
                            "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                            otherEvaluation, "", "Critère étranger", "Indicateur étranger", 10);
                    long movableComment = database.insert(
                            "INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                            moveSource, "Commentaire à déplacer", 2);
                    long hiddenMovableComment = database.insert(
                            "INSERT INTO commentaire(critere_id,texte,perte,masque) VALUES(?,?,?,1)",
                            moveSource, "Commentaire masqué à déplacer", 4);
                    long racedComment = database.insert(
                            "INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                            moveSource, "Commentaire modifié pendant le dialogue", 1);
                    long anotherCopy = ((Number) database.query(
                            "SELECT id FROM copie WHERE evaluation_id=? AND id<>? LIMIT 1",
                            evaluation, copyWithoutAssociation.id()).get(0).get("id")).longValue();
                    main.refreshAll();
                    main.selectCopy(copyWithoutAssociation);
                    tabs.getSelectionModel().select(2);
                    gradingCriteriaForLink.getSelectionModel().select(gradingCriteriaForLink.getItems().stream()
                            .filter(row -> row.id() == moveSource).findFirst().orElseThrow());
                    root.applyCss();
                    root.layout();
                    interactWithDialog(stage, commentButton(linkedComments, movableComment, "move"), dialog ->
                            ((Button) dialog.lookupButton(ButtonType.CANCEL)).fire());
                    assertEquals(moveSource, ((Number) database.query(
                            "SELECT critere_id FROM commentaire WHERE id=?", movableComment)
                            .get(0).get("critere_id")).longValue());
                    interactWithDialog(stage, commentButton(linkedComments, movableComment, "move"), dialog -> {
                        assertTrue(dialog.getHeaderText().contains("portée choisie"));
                        ComboBox<?> destinations = (ComboBox<?>) dialog.lookup(".combo-box");
                        List<String> labels = destinations.getItems().stream().map(Object::toString).toList();
                        assertFalse(labels.stream().anyMatch(label -> label.contains("Critère étranger")));
                        assertFalse(labels.stream().anyMatch(label -> label.contains("Source du déplacement")));
                        assertFalse(labels.stream().anyMatch(label -> label.contains("Source liée")));
                        int targetIndex = labels.indexOf("Critère : Destination");
                        assertTrue(targetIndex >= 0);
                        destinations.getSelectionModel().select(targetIndex);
                    });
                    assertEquals(moveTarget, ((Number) database.query(
                            "SELECT critere_id FROM commentaire WHERE id=?", movableComment)
                            .get(0).get("critere_id")).longValue());
                    assertEquals(((Number) database.query(
                            "SELECT id FROM indicateur WHERE critere_id=? LIMIT 1", moveTarget)
                            .get(0).get("id")).longValue(),
                            ((Number) database.query(
                                    "SELECT indicateur_id FROM commentaire WHERE id=?", movableComment)
                                    .get(0).get("indicateur_id")).longValue());
                    assertTrue(linkedComments.getItems().stream().noneMatch(row -> row.id() == movableComment));
                    gradingCriteriaForLink.getSelectionModel().select(gradingCriteriaForLink.getItems().stream()
                            .filter(row -> row.id() == linkedSource).findFirst().orElseThrow());
                    interactWithDialog(stage, commentButton(hiddenComments, hiddenMovableComment, "move"), dialog -> {
                        ComboBox<?> destinations = (ComboBox<?>) dialog.lookup(".combo-box");
                        List<String> labels = destinations.getItems().stream().map(Object::toString).toList();
                        int targetIndex = labels.indexOf(
                                "Indicateur : Destination liée — Indicateur destination");
                        assertTrue(targetIndex >= 0);
                        destinations.getSelectionModel().select(targetIndex);
                    });
                    Map<String, Object> movedHidden = database.query(
                            "SELECT critere_id,masque,perte FROM commentaire WHERE id=?", hiddenMovableComment).get(0);
                    assertEquals(moveTarget, ((Number) movedHidden.get("critere_id")).longValue());
                    assertEquals(((Number) database.query(
                            "SELECT id FROM indicateur WHERE critere_id=? LIMIT 1", moveTarget)
                            .get(0).get("id")).longValue(),
                            ((Number) database.query(
                                    "SELECT indicateur_id FROM commentaire WHERE id=?", hiddenMovableComment)
                                    .get(0).get("indicateur_id")).longValue());
                    assertEquals(1, ((Number) movedHidden.get("masque")).intValue());
                    assertEquals(4.0, ((Number) movedHidden.get("perte")).doubleValue());
                    interactWithDialog(stage, commentButton(linkedComments, racedComment, "move"), dialog -> {
                        ComboBox<?> destinations = (ComboBox<?>) dialog.lookup(".combo-box");
                        List<String> labels = destinations.getItems().stream().map(Object::toString).toList();
                        destinations.getSelectionModel().select(labels.indexOf("Critère : Destination"));
                        assertDoesNotThrow(() -> database.insert(
                                "INSERT INTO commentaire_choisi(copie_id,critere_id,commentaire_id,perte_override) "
                                        + "VALUES(?,?,?,?)", anotherCopy, moveSource, racedComment, 2));
                    });
                    assertEquals(moveSource, ((Number) database.query(
                            "SELECT critere_id FROM commentaire WHERE id=?", racedComment)
                            .get(0).get("critere_id")).longValue());
                    assertEquals(2.0, ((Number) database.query(
                            "SELECT perte_override FROM commentaire_choisi WHERE copie_id=? AND commentaire_id=?",
                            anotherCopy, racedComment).get(0).get("perte_override")).doubleValue());
                    gradingCriteriaForLink.getSelectionModel().select(gradingCriteriaForLink.getItems().stream()
                            .filter(row -> row.id() == linkedTarget).findFirst().orElseThrow());
                    assertTrue(indicatorComments.getItems().stream().anyMatch(row -> row.id() == movableComment));
                    assertTrue(hiddenComments.getItems().stream().anyMatch(row -> row.id() == hiddenMovableComment));
                    commentButton(hiddenComments, hiddenMovableComment, "copy").fire();
                    assertEquals("(-4) Commentaire masqué à déplacer", Clipboard.getSystemClipboard().getString());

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
        if (root.getScene() != null) root = root.getScene().getRoot();
        return root.lookupAll(".menu-bar").stream()
                .filter(MenuBar.class::isInstance)
                .map(MenuBar.class::cast)
                .flatMap(menuBar -> menuBar.getMenus().stream())
                .flatMap(FxmlWorkflowTest::menuItems)
                .filter(item -> id.equals(item.getId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Menu introuvable : " + id));
    }

    private static String copyLabel(MainController main, long id) {
        return main.copies().stream()
                .filter(row -> row.id() == id)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Copie introuvable : " + id))
                .toString();
    }

    /** Sélectionne une copie par identifiant, indépendamment du tri du tableau. */
    private static void selectSummaryCopy(TableView<SummaryController.SummaryRow> table, long id) {
        SummaryController.SummaryRow selected = table.getItems().stream()
                .filter(row -> row.copy().id() == id)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Copie introuvable : " + id));
        table.getSelectionModel().select(selected);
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

    /** Vérifie que le texte d'une alerte s'enveloppe et n'est pas tronqué par une hauteur sous-évaluée. */
    private static void assertTextFullyVisible(DialogPane dialog) {
        dialog.applyCss();
        dialog.layout();
        javafx.scene.control.ScrollPane scroll = (javafx.scene.control.ScrollPane) dialog.getContent();
        javafx.scene.control.Label label = (javafx.scene.control.Label) scroll.getContent();
        assertTrue(label.isWrapText());
        assertTrue(scroll.getViewportBounds().getHeight() + 1
                >= Math.min(label.prefHeight(label.getWidth()), 320));
    }

    /** Retourne la cellule affichée du commentaire, après avoir laissé la liste créer ses cellules. */
    private static ListCell<?> commentCell(ListView<?> list, long id) {
        list.applyCss();
        list.layout();
        return list.lookupAll(".list-cell").stream()
                .filter(ListCell.class::isInstance).map(ListCell.class::cast)
                .filter(cell -> cell.getItem() instanceof Row row && row.id() == id)
                .findFirst().orElseThrow(() -> new AssertionError("Cellule introuvable : " + id));
    }

    /** Retourne la case qui applique le commentaire à la copie. */
    private static CheckBox commentCheckBox(ListView<?> list, long id) {
        return (CheckBox) commentCell(list, id).lookup(".check-box");
    }

    /** Retourne un bouton de ligne du commentaire : visibility, edit ou delete. */
    private static Button commentButton(ListView<?> list, long id, String action) {
        return (Button) commentCell(list, id).lookup(".comment-" + action + "-button");
    }

    private static boolean hasChosenCell(ListView<?> list) {
        return list.lookupAll(".list-cell").stream()
                .filter(ListCell.class::isInstance).map(ListCell.class::cast)
                .anyMatch(cell -> cell.getPseudoClassStates().contains(PseudoClass.getPseudoClass("chosen")));
    }

    /** Vérifie que Windows accepte les couleurs et que le titre de la fenêtre est conservé. */
    private static void verifyNativeTitleBar(Stage stage) {
        if (!System.getProperty("os.name").startsWith("Windows")) return;
        String oldTitle = stage.getTitle();
        try {
            String title = "test-gestion-correction-" + UUID.randomUUID();
            stage.setTitle(title);
            WindowTitleBar.User32 user = Native.load("user32", WindowTitleBar.User32.class);
            Pointer window = user.FindWindowW(null, new WString(title));
            assertNotNull(window);
            if (!WindowTitleBar.apply(stage)) {
                System.out.println("Couleurs natives de barre de titre non prises en charge.");
                return;
            }
            assertEquals(title, stage.getTitle());
        } finally {
            stage.setTitle(oldTitle);
        }
    }

    /** Calcule le contraste WCAG de deux couleurs opaques. */
    private static double contrast(Color first, Color second) {
        double a = luminance(first);
        double b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(Color color) {
        return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen())
                + 0.0722 * linear(color.getBlue());
    }

    private static double linear(double value) {
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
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
                if (pane != null && pane.getScene().getWindow().isShowing()) {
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
