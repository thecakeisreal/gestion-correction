package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import javafx.beans.Observable;
import javafx.beans.binding.Bindings;
import javafx.css.PseudoClass;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Fournit aux contrôleurs les dialogues, la conversion des données et la gestion visible des erreurs.
 *
 * @author AI
 */
abstract class ViewSupport {
    /** Base locale partagée par les contrôleurs. */
    protected Database db;
    /** Fenêtre propriétaire des dialogues. */
    protected Stage stage;
    /** Coordinateur des sélections et des onglets. */
    protected MainController main;

    /** Initialise le support commun des contrôleurs. */
    ViewSupport() {}

    /** Représente une action d'interface susceptible de produire une exception. */
    @FunctionalInterface
    protected interface Action {
        /**
         * Exécute l'action afin que l'appelant puisse afficher toute erreur.
         * @throws Exception si l'action échoue
         */
        void run() throws Exception;
    }

    /**
     * Partage le contrôleur principal, la base et la fenêtre avec un onglet.
     * @param main contrôleur principal partagé
     * @param db base de données utilisée
     * @param stage fenêtre principale
     */
    void configure(MainController main, Database db, Stage stage) {
        this.main = main;
        this.db = db;
        this.stage = stage;
    }

    /**
     * Configure une liste de lignes pour envelopper leur libellé selon la largeur disponible.
     * @param list liste à configurer
     */
    protected static void wrapRows(ListView<Row> list) {
        wrapRows(list, row -> false);
    }

    /**
     * Configure une liste et met en évidence les lignes correspondant au prédicat fourni.
     * @param list liste à configurer
     * @param highlighted prédicat identifiant les lignes choisies
     */
    protected static void wrapRows(ListView<Row> list, Predicate<Row> highlighted) {
        wrapRows(list, highlighted, row -> false);
    }

    /**
     * Configure une liste avec des états visuels pour les lignes choisies et incomplètes.
     * @param list liste à configurer
     * @param highlighted prédicat identifiant les lignes choisies
     * @param pointsMissing prédicat identifiant les lignes dont les points manquent
     */
    protected static void wrapRows(ListView<Row> list, Predicate<Row> highlighted,
                                   Predicate<Row> pointsMissing) {
        wrapRows(list, highlighted, pointsMissing, row -> false);
    }

    /**
     * Configure une liste avec des états visuels pour les lignes choisies, incomplètes ou corrigées.
     * @param list liste à configurer
     * @param highlighted prédicat identifiant les lignes choisies
     * @param pointsMissing prédicat identifiant les lignes dont les points manquent
     * @param corrected prédicat identifiant les lignes corrigées
     */
    protected static void wrapRows(ListView<Row> list, Predicate<Row> highlighted,
                                   Predicate<Row> pointsMissing, Predicate<Row> corrected) {
        PseudoClass highlightedState = PseudoClass.getPseudoClass("chosen");
        PseudoClass pointsMissingState = PseudoClass.getPseudoClass("points-missing");
        PseudoClass correctedState = PseudoClass.getPseudoClass("corrected");
        list.setCellFactory(view -> new ListCell<>() {
            private final Label content = new Label();

            {
                content.setWrapText(true);
                content.setMaxWidth(Double.MAX_VALUE);
                content.prefWidthProperty().bind(widthProperty().subtract(24));
                content.textFillProperty().bind(textFillProperty());
                setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            }

            @Override
            protected void updateItem(Row row, boolean empty) {
                super.updateItem(row, empty);
                if (empty || row == null) {
                    setGraphic(null);
                } else {
                    content.setText(row.toString());
                    setGraphic(content);
                }
                pseudoClassStateChanged(highlightedState, !empty && row != null && highlighted.test(row));
                pseudoClassStateChanged(pointsMissingState, !empty && row != null && pointsMissing.test(row));
                pseudoClassStateChanged(correctedState, !empty && row != null && corrected.test(row));
            }
        });
    }

    /**
     * Exécute une action et affiche explicitement toute erreur à l'utilisateur.
     * @param action opération à exécuter
     */
    protected void safe(Action action) {
        try {
            action.run();
        } catch (Exception exception) {
            exception.printStackTrace();
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.initOwner(stage);
            alert.setTitle("Erreur");
            alert.setHeaderText("L'opération n'a pas pu être terminée.");
            alert.setContentText(exception.getMessage() == null ? exception.toString() : exception.getMessage());
            UiStyles.apply(alert);
            alert.showAndWait();
        }
    }

    /**
     * Demande confirmation et considère la fermeture du dialogue comme une annulation.
     * @param title titre du dialogue
     * @param text description de l'opération
     * @return {@code true} si l'utilisateur confirme
     */
    protected boolean confirm(String title, String text) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL);
        UiStyles.apply(alert);
        alert.initOwner(stage);
        alert.setTitle(title);
        alert.setHeaderText(title);
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    /**
     * Affiche un message d'information dans un dialogue rattaché à la fenêtre principale.
     * @param text message à présenter
     */
    protected void info(String text) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, text, ButtonType.OK);
        UiStyles.apply(alert);
        alert.initOwner(stage);
        alert.setHeaderText(null);
        alert.showAndWait();
    }

    /**
     * Présente le dossier et le fichier exportés dans des zones lisibles et sélectionnables.
     * @param message résultat de l'export
     * @param directory dossier de destination
     * @param filename nom du fichier, ou {@code null} pour un export en série
     */
    protected void infoExport(String message, Path directory, Path filename) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, "", ButtonType.OK);
        UiStyles.apply(alert.getDialogPane());
        alert.initOwner(stage);
        alert.setTitle("Export terminé");
        alert.setHeaderText(message);
        Path directoryName = directory.getFileName();
        VBox content = new VBox(6,
                exportPathField("Dossier d'export",
                        directoryName == null ? directory.toString() : directoryName.toString(), "exportDirectoryName", 2),
                exportPathField("Chemin du dossier", directory.toString(), "exportDirectory", 3));
        if (filename != null) {
            content.getChildren().add(exportPathField("Fichier exporté", filename.toString(), "exportFilename", 2));
        }
        alert.getDialogPane().setContent(content);
        alert.getDialogPane().setPrefWidth(620);
        alert.setResizable(true);
        alert.showAndWait();
    }

    /**
     * Conserve les chemins longs accessibles, même sans espace permettant une coupure naturelle.
     * @param caption libellé du champ
     * @param value chemin à afficher
     * @param id identifiant du champ de texte
     * @param rows nombre de lignes préférées
     * @return conteneur du libellé et du champ de chemin
     */
    private static VBox exportPathField(String caption, String value, String id, int rows) {
        TextArea text = new TextArea(value);
        text.setId(id);
        text.setEditable(false);
        text.setWrapText(true);
        text.setPrefRowCount(rows);
        text.setAccessibleText(caption);
        Label label = new Label(caption);
        label.setLabelFor(text);
        return new VBox(4, label, text);
    }

    /**
     * Construit un formulaire dont le bouton de confirmation suit la validation des champs.
     * @param title titre du formulaire
     * @param labels libellés des champs, dans l'ordre
     * @param valid prédicat appliqué aux valeurs courantes dans le même ordre
     * @param hint indication affichée sur les valeurs attendues
     * @param values valeurs initiales facultatives, dans l'ordre des champs
     * @return valeurs confirmées, ou résultat vide si le dialogue est annulé
     * @throws IOException si le modèle FXML du formulaire ne peut pas être chargé
     */
    protected Optional<List<String>> form(String title, String[] labels, Predicate<List<String>> valid,
                                           String hint, String... values) throws IOException {
        Dialog<List<String>> dialog = new Dialog<>();
        UiStyles.apply(dialog.getDialogPane());
        dialog.initOwner(stage);
        dialog.setTitle(title);
        dialog.setHeaderText(title);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        GridPane grid = FXMLLoader.load(ViewSupport.class.getResource("form-fields.fxml"));
        List<TextInputControl> fields = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            TextInputControl field;
            if (labels[i].contains("Texte") || labels[i].contains("Indicateur")
                    || labels[i].contains("Critère")) {
                TextArea area = new TextArea();
                area.setPrefRowCount(3);
                area.setWrapText(true);
                field = area;
            } else {
                field = new TextField();
            }
            if (i < values.length) field.setText(values[i]);
            field.setPrefWidth(400);
            fields.add(field);
            grid.add(new Label(labels[i]), 0, i);
            grid.add(field, 1, i);
        }
        Label validationHint = new Label(hint);
        validationHint.getStyleClass().add("validation-hint");
        validationHint.setWrapText(true);
        dialog.getDialogPane().setContent(new VBox(4, grid, validationHint));
        Observable[] dependencies = fields.stream().map(TextInputControl::textProperty).toArray(Observable[]::new);
        dialog.getDialogPane().lookupButton(ButtonType.OK).disableProperty().bind(Bindings.createBooleanBinding(
                () -> !valid.test(fields.stream().map(TextInputControl::getText).toList()), dependencies));
        dialog.setResultConverter(button -> button == ButtonType.OK
                ? fields.stream().map(TextInputControl::getText).toList() : null);
        return dialog.showAndWait();
    }

    /**
     * Convertit les résultats d'une requête en lignes identifiables pour les contrôles JavaFX.
     * @param sql requête retournant une colonne {@code id}
     * @param label fonction construisant le texte affiché pour chaque ligne
     * @param args paramètres SQL
     * @return lignes prêtes à afficher
     * @throws Exception si la requête échoue
     */
    protected List<Row> rows(String sql, Function<Map<String, Object>, String> label, Object... args) throws Exception {
        return db.query(sql, args).stream()
                .map(row -> new Row(number(row, "id"), label.apply(row), row))
                .toList();
    }

    /**
     * Remplace les lignes d'une liste et rétablit si possible la sélection par identifiant.
     * @param list liste à mettre à jour
     * @param rows nouvelles lignes
     */
    protected static void setRows(ListView<Row> list, List<Row> rows) {
        Row selected = list.getSelectionModel().getSelectedItem();
        list.getItems().setAll(rows);
        if (selected != null) {
            rows.stream().filter(row -> row.id() == selected.id())
                    .findFirst().ifPresent(row -> list.getSelectionModel().select(row));
        }
    }

    /**
     * Exige une ligne sélectionnée et retourne son identifiant.
     * @param row ligne sélectionnée, éventuellement nulle
     * @param message message d'erreur si la ligne manque
     * @return identifiant de la ligne
     * @throws IllegalArgumentException si aucune ligne n'est sélectionnée
     */
    protected static long id(Row row, String message) {
        if (row == null) throw new IllegalArgumentException(message);
        return row.id();
    }

    /**
     * Lit une colonne textuelle, en représentant une valeur absente ou nulle par une chaîne vide.
     * @param row données de la ligne
     * @param key nom de la colonne
     * @return représentation textuelle ou chaîne vide
     */
    protected static String text(Map<String, Object> row, String key) {
        return Objects.toString(row.get(key), "");
    }

    /**
     * Formate un nombre sans décimale s'il est entier et avec au plus une sinon.
     * @param value valeur numérique à formater
     * @return représentation arrondie du nombre
     */
    protected static String formatNumber(Object value) {
        DecimalFormat format = new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(new BigDecimal(value.toString()));
    }

    /**
     * Convertit une colonne numérique requise en entier.
     * @param row données de la ligne
     * @param key nom de la colonne numérique
     * @return valeur convertie en {@code long}
     */
    protected static long number(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).longValue();
    }

    /**
     * Analyse un nombre fini avec virgule ou point, en imposant au besoin une valeur positive ou nulle.
     * @param value texte à analyser
     * @param nonnegative indique si les valeurs négatives sont interdites
     * @return nombre analysé
     * @throws IllegalArgumentException si la saisie est invalide
     */
    protected static double decimal(String value, boolean nonnegative) {
        double result;
        try {
            result = Double.parseDouble(value.trim().replace(',', '.'));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Nombre invalide : " + value);
        }
        if (!Double.isFinite(result) || (nonnegative && result < 0))
            throw new IllegalArgumentException("Le nombre doit être fini" + (nonnegative ? " et positif ou nul." : "."));
        return result;
    }

    /**
     * Indique si une saisie numérique respecte les règles de {@link #decimal(String, boolean)}.
     * @param value texte à vérifier
     * @param nonnegative indique si les valeurs négatives sont interdites
     * @return {@code true} si la saisie est valide
     */
    protected static boolean validDecimal(String value, boolean nonnegative) {
        try {
            decimal(value, nonnegative);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * Indique si un champ contient au moins un caractère non blanc.
     * @param value texte à vérifier, éventuellement nul
     * @return {@code true} si le texte n'est pas vide ou blanc
     */
    protected static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Retourne une valeur obligatoire sans espaces périphériques ou signale son absence.
     * @param value texte à vérifier
     * @param field nom du champ à utiliser dans le message d'erreur
     * @return valeur sans espaces périphériques
     * @throws IllegalArgumentException si la valeur est vide ou blanche
     */
    protected static String required(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " est obligatoire.");
        return value.trim();
    }
}
