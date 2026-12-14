package ca.gestioncorrection.ui;

import ca.gestioncorrection.service.GridDocxImporter;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Dialogue de sélection d'une grille, de configuration des niveaux et d'importation. */
final class GridImportDialog {
    private final Stage owner;
    private final GridDocxImporter importer;

    GridImportDialog(Stage owner, GridDocxImporter importer) {
        this.owner = owner;
        this.importer = importer;
    }

    /** Affiche le formulaire et retourne la grille configurée si l'utilisateur confirme. */
    Optional<GridDocxImporter.Grid> showAndWait() {
        Dialog<GridDocxImporter.Grid> dialog = new Dialog<>();
        UiStyles.apply(dialog.getDialogPane());
        dialog.initOwner(owner);
        dialog.setTitle("Importer une grille");
        dialog.setHeaderText("Sélectionnez une grille, puis définissez les intervalles de ses niveaux.");
        ButtonType importButton = new ButtonType("Importer", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(importButton, ButtonType.CANCEL);

        Label fileLabel = new Label("Aucune grille sélectionnée");
        fileLabel.setWrapText(true);
        fileLabel.setId("gridImportFile");
        Button browseButton = new Button("Choisir une grille DOCX…");
        browseButton.setId("gridImportBrowse");
        HBox fileChooserRow = new HBox(10, browseButton, fileLabel);
        HBox.setHgrow(fileLabel, Priority.ALWAYS);

        GridPane levelsGrid = new GridPane();
        levelsGrid.setHgap(10);
        levelsGrid.setVgap(6);
        levelsGrid.add(new Label("Niveau"), 0, 0);
        levelsGrid.add(new Label("Minimum"), 1, 0);
        levelsGrid.add(new Label("Maximum"), 2, 0);
        VBox levelsSection = new VBox(8);
        levelsSection.getChildren().add(new Label("Intervalles de points"));
        levelsSection.getChildren().add(levelsGrid);

        ScrollPane levelsScroll = new ScrollPane(levelsSection);
        levelsScroll.setFitToWidth(true);
        levelsScroll.setPrefViewportHeight(230);
        levelsScroll.setMaxHeight(300);

        CheckBox reverseOrder = new CheckBox(
                "Inverser l'ordre des niveaux (du plus fort au plus faible → du plus faible au plus fort)");
        reverseOrder.setId("reverseGridLevels");
        reverseOrder.setWrapText(true);
        reverseOrder.setMaxWidth(Double.MAX_VALUE);
        Label hint = new Label("Chaque niveau doit avoir un minimum et un maximum numériques; les intervalles "
                + "ne doivent pas se chevaucher.");
        hint.setWrapText(true);
        hint.getStyleClass().add("validation-hint");

        VBox configurableFields = new VBox(12, levelsScroll, reverseOrder, hint);
        VBox content = new VBox(12, fileChooserRow, configurableFields);
        content.setPrefWidth(700);
        dialog.getDialogPane().setContent(content);

        List<LevelFields> levelFields = new ArrayList<>();
        GridDocxImporter.Grid[] selectedGrid = {null};
        levelsScroll.setDisable(true);
        reverseOrder.setDisable(true);
        Button importControl = (Button) dialog.getDialogPane().lookupButton(importButton);
        importControl.setDisable(true);

        Runnable validateForm = () -> {
            boolean ready = selectedGrid[0] != null && validIntervals(levelFields);
            importControl.setDisable(!ready);
            if (selectedGrid[0] == null) {
                hint.setText("Sélectionnez d'abord une grille DOCX.");
            } else if (!ready) {
                hint.setText("Saisissez des intervalles numériques valides pour chaque niveau, sans chevauchement.");
            } else {
                hint.setText("Les niveaux seront importés dans l'ordre affiché "
                        + (reverseOrder.isSelected() ? "inversé." : "du document."));
            }
        };
        validateForm.run();
        reverseOrder.selectedProperty().addListener((observable, oldValue, newValue) -> validateForm.run());
        browseButton.setOnAction(event -> chooseGrid(fileLabel, levelsGrid, levelFields,
                levelsScroll, reverseOrder, selectedGrid, validateForm));

        dialog.setResultConverter(button -> {
            if (button != importButton || selectedGrid[0] == null) return null;
            List<GridDocxImporter.Level> configured = levelFields.stream()
                    .map(fields -> new GridDocxImporter.Level(fields.name(),
                            parseInterval(fields.minimum().getText()), parseInterval(fields.maximum().getText())))
                    .toList();
            return importer.withLevelIntervals(selectedGrid[0], configured, reverseOrder.isSelected());
        });
        return dialog.showAndWait();
    }

    private void chooseGrid(Label fileLabel, GridPane levelsGrid, List<LevelFields> levelFields,
                            ScrollPane levelsScroll, CheckBox reverseOrder,
                            GridDocxImporter.Grid[] selectedGrid, Runnable validateForm) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Sélectionner la grille à importer");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Document Word (*.docx)", "*.docx"));
        File selected = chooser.showOpenDialog(owner);
        if (selected == null) return;

        selectedGrid[0] = null;
        levelFields.clear();
        levelsGrid.getChildren().removeIf(node -> GridPane.getRowIndex(node) != null
                && GridPane.getRowIndex(node) > 0);
        reverseOrder.setSelected(false);
        levelsScroll.setDisable(true);
        reverseOrder.setDisable(true);
        fileLabel.setText(selected.getAbsolutePath());
        validateForm.run();

        try {
            GridDocxImporter.Grid grid = importer.read(selected.toPath());
            selectedGrid[0] = grid;
            for (int index = 0; index < grid.levels().size(); index++) {
                GridDocxImporter.Level level = grid.levels().get(index);
                Label name = new Label(level.name());
                name.setWrapText(true);
                TextField minimum = new TextField(level.minimum() == null ? "" : formatInterval(level.minimum()));
                TextField maximum = new TextField(level.maximum() == null ? "" : formatInterval(level.maximum()));
                minimum.setPromptText("Minimum");
                maximum.setPromptText("Maximum");
                minimum.setPrefColumnCount(9);
                maximum.setPrefColumnCount(9);
                minimum.setId("levelMinimum" + index);
                maximum.setId("levelMaximum" + index);
                LevelFields fields = new LevelFields(level.name(), minimum, maximum);
                levelFields.add(fields);
                levelsGrid.add(name, 0, index + 1);
                levelsGrid.add(minimum, 1, index + 1);
                levelsGrid.add(maximum, 2, index + 1);
                minimum.textProperty().addListener((observable, oldValue, newValue) -> validateForm.run());
                maximum.textProperty().addListener((observable, oldValue, newValue) -> validateForm.run());
            }
            levelsScroll.setDisable(false);
            reverseOrder.setDisable(false);
        } catch (Exception exception) {
            selectedGrid[0] = null;
            levelFields.clear();
            levelsGrid.getChildren().removeIf(node -> GridPane.getRowIndex(node) != null
                    && GridPane.getRowIndex(node) > 0);
            levelsScroll.setDisable(true);
            reverseOrder.setDisable(true);
            exception.printStackTrace();
            Alert alert = new Alert(Alert.AlertType.ERROR);
            UiStyles.apply(alert.getDialogPane());
            alert.initOwner(owner);
            alert.setTitle("Importation impossible");
            alert.setHeaderText("Le document sélectionné n'a pas pu être chargé comme grille.");
            alert.setContentText(exception.getMessage() == null ? exception.toString() : exception.getMessage());
            alert.showAndWait();
        }
        validateForm.run();
    }

    private static boolean validIntervals(List<LevelFields> fields) {
        if (fields.isEmpty()) return false;
        List<double[]> intervals = new ArrayList<>();
        for (LevelFields level : fields) {
            Double minimum = parseInterval(level.minimum().getText());
            Double maximum = parseInterval(level.maximum().getText());
            if (minimum == null || maximum == null || minimum > maximum) return false;
            for (double[] interval : intervals) {
                if (minimum <= interval[1] && maximum >= interval[0]) return false;
            }
            intervals.add(new double[]{minimum, maximum});
        }
        return true;
    }

    private static Double parseInterval(String value) {
        try {
            double interval = Double.parseDouble(value.trim().replace(',', '.'));
            return Double.isFinite(interval) ? interval : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static String formatInterval(double value) {
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private record LevelFields(String name, TextField minimum, TextField maximum) {}
}
