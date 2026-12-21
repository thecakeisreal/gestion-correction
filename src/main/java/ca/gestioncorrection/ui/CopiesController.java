package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import ca.gestioncorrection.service.CopyFileService;
import ca.gestioncorrection.service.DocxExporter;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Gère les associations d'étudiants et les opérations sur les dossiers de copies.
 *
 * @author AI
 */
public class CopiesController extends ViewSupport {
    /** Types d'identité persistés pour une copie et affichés dans son formulaire d'association. */
    private enum AssociationType {
        /** Copie associée à une personne. */
        PERSONNE("Personne", "PERSONNE"),
        /** Copie associée à une équipe. */
        EQUIPE("Équipe", "EQUIPE");

        /** Libellé affiché dans le formulaire. */
        private final String label;
        /** Valeur enregistrée en base. */
        private final String databaseValue;

        /**
         * Associe un libellé à la valeur persistée du type.
         * @param label libellé affiché
         * @param databaseValue valeur enregistrée en base
         */
        AssociationType(String label, String databaseValue) {
            this.label = label;
            this.databaseValue = databaseValue;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * Valeurs de nom retournées par le formulaire personne/équipe.
     * @param type type d'association choisi
     * @param name nom de famille ou nom d'équipe
     * @param firstName prénom de la personne, si applicable
     * @param studentNumber numéro de l'élève, si applicable
     */
    private record CopyAssociation(AssociationType type, String name, String firstName, String studentNumber) {}

    /** Copies affichées pour l'évaluation courante. */
    private final ObservableList<Row> copies = FXCollections.observableArrayList();
    /** Copie sélectionnée, partagée avec les autres vues. */
    private final ObjectProperty<Row> selectedCopy = new SimpleObjectProperty<>();
    /** Commande d'importation des dossiers de copies. */
    @FXML private Button scanButton;
    /** Commande d'ajout de copies à partir d'une liste d'élèves. */
    @FXML private Button addStudentsButton;
    /** Menu des opérations sur les copies. */
    @FXML private Menu copyCommands;
    /** Commande de création d'une copie vide. */
    @FXML private MenuItem addCopyButton;
    /** Commande de menu d'ajout de copies à partir d'une liste d'élèves. */
    @FXML private MenuItem addStudentsMenuItem;
    /** Commande de modification de l'association d'une copie. */
    @FXML private MenuItem editAssociationButton;
    /** Commande de suppression de la copie sélectionnée. */
    @FXML private MenuItem deleteCopyButton;
    /** Commande de suppression de toutes les copies. */
    @FXML private MenuItem deleteAllCopiesButton;
    /** Commande d'anonymisation de la copie sélectionnée. */
    @FXML private MenuItem anonymiseButton;
    /** Commande de désanonymisation de la copie sélectionnée. */
    @FXML private MenuItem deanonymiseButton;
    /** Commande d'anonymisation de toutes les copies. */
    @FXML private MenuItem anonymiseAllButton;
    /** Commande de désanonymisation de toutes les copies. */
    @FXML private MenuItem deanonymiseAllButton;
    /** Commande d'aplatissement des dossiers de copies. */
    @FXML private MenuItem flattenButton;
    /** Commande d'exportation de la copie sélectionnée. */
    @FXML private MenuItem exportCopyButton;
    /** Commande d'exportation de toutes les copies. */
    @FXML private MenuItem exportAllButton;
    /** Service des opérations sur les dossiers de copies. */
    private CopyFileService files;

    /** Crée le contrôleur instancié par le chargeur FXML. */
    public CopiesController() {}

    /** Configure le service de fichiers et lie les actions à leurs prérequis. */
    @Override
    void configure(MainController main, Database db, Stage stage) {
        super.configure(main, db, stage);
        files = new CopyFileService(db);
        String sourceHelp = "Une copie vide peut être ajoutée sans dossier configuré. "
                + "Le dossier sert à importer ou gérer les fichiers de copies.";
        UiStyles.tooltip(addStudentsButton, sourceHelp);
        UiStyles.tooltip(scanButton, sourceHelp);
        BooleanBinding noEvaluation = main.evaluationProperty().isNull();
        BooleanBinding noSource = Bindings.createBooleanBinding(
                () -> main.currentEvaluation() == null || text(main.currentEvaluation().data(), "copies").isBlank(),
                main.evaluationProperty());
        BooleanBinding noCopy = selectedCopy.isNull();
        BooleanBinding noCopies = Bindings.isEmpty(copies);
        BooleanBinding selectedAnonymous = Bindings.createBooleanBinding(
                () -> selectedCopy() != null && number(selectedCopy().data(), "anonyme") != 0,
                selectedCopy);
        BooleanBinding noIdentifiedCopies = Bindings.createBooleanBinding(
                () -> copies.stream().noneMatch(row -> number(row.data(), "anonyme") == 0),
                copies);
        BooleanBinding noAnonymousCopies = Bindings.createBooleanBinding(
                () -> copies.stream().noneMatch(row -> number(row.data(), "anonyme") != 0),
                copies);
        BooleanBinding noExportPath = Bindings.createBooleanBinding(
                () -> main.currentEvaluation() == null
                        || text(main.currentEvaluation().data(), "exports").isBlank(),
                main.evaluationProperty());
        BooleanBinding invalidCopyName = Bindings.createBooleanBinding(
                () -> !hasValidExportName(selectedCopy()), selectedCopy);
        BooleanBinding invalidBatch = Bindings.createBooleanBinding(
                () -> !hasDistinctExportNames(), copies);
        scanButton.disableProperty().bind(noSource);
        addCopyButton.disableProperty().bind(noEvaluation);
        addStudentsButton.disableProperty().bind(noEvaluation);
        addStudentsMenuItem.disableProperty().bind(noEvaluation);
        editAssociationButton.disableProperty().bind(noEvaluation.or(noCopy).or(selectedAnonymous));
        deleteCopyButton.disableProperty().bind(noEvaluation.or(noCopy));
        deleteAllCopiesButton.disableProperty().bind(noEvaluation.or(noCopies));
        anonymiseButton.disableProperty().bind(noSource.or(noCopy).or(selectedAnonymous));
        deanonymiseButton.disableProperty().bind(noSource.or(noCopy).or(selectedAnonymous.not()));
        anonymiseAllButton.disableProperty().bind(noSource.or(noIdentifiedCopies));
        deanonymiseAllButton.disableProperty().bind(noSource.or(noAnonymousCopies));
        flattenButton.disableProperty().bind(noSource.or(noCopies));
        exportCopyButton.disableProperty().bind(noExportPath.or(invalidCopyName));
        exportAllButton.disableProperty().bind(noExportPath.or(invalidBatch));
        selectedCopy.addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading()) safe(main::copyChanged);
        });
    }

    /**
     * Place les commandes de copies au début du menu fourni, devant les commandes qu'il contient déjà.
     * @param menu menu dans lequel insérer les commandes de copies
     */
    void addMenuItemsTo(Menu menu) {
        List<MenuItem> items = List.copyOf(copyCommands.getItems());
        copyCommands.getItems().clear();
        menu.getItems().addAll(0, items);
    }

    /**
     * Retourne la copie sélectionnée, ou {@code null}.
     * @return copie sélectionnée, ou {@code null}
     */
    Row selectedCopy() {
        return selectedCopy.get();
    }

    /**
     * Retourne un instantané des copies affichées.
     * @return instantané des copies affichées
     */
    List<Row> copies() {
        return List.copyOf(copies);
    }

    /**
     * Répercute la copie choisie dans le tableau ou l'onglet de correction.
     * @param copy copie à sélectionner, ou {@code null} pour vider la sélection
     */
    void selectCopy(Row copy) {
        selectedCopy.set(copy == null ? null : copies.stream()
                .filter(row -> row.id() == copy.id()).findFirst().orElse(null));
    }

    /**
     * Recharge les copies et leurs états d'anonymisation pour l'évaluation courante.
     * @throws Exception si le chargement des données échoue
     */
    void refreshList() throws Exception {
        if (main.currentEvaluation() == null) {
            copies.clear();
            selectedCopy.set(null);
            return;
        }
        Row selected = selectedCopy();
        copies.setAll(rows("SELECT cp.*, CASE WHEN EXISTS (SELECT 1 FROM critere c "
                        + "WHERE c.evaluation_id=cp.evaluation_id) AND NOT EXISTS "
                        + "(SELECT 1 FROM critere c WHERE c.evaluation_id=cp.evaluation_id "
                        + "AND (EXISTS (SELECT 1 FROM serie_bloc sb JOIN indicateur i "
                        + "ON i.id=sb.indicateur_id WHERE i.critere_id=COALESCE(c.rubrique_id,c.id) "
                        + "AND NOT EXISTS (SELECT 1 FROM choix ch WHERE ch.copie_id=cp.id "
                        + "AND ch.critere_id=c.id AND ch.serie_id=sb.id)) "
                        + "OR (c.mode_points='CRITERE' AND NOT EXISTS (SELECT 1 FROM note n "
                        + "WHERE n.copie_id=cp.id AND n.cible='C:'||c.id)) "
                        + "OR (c.mode_points='INDICATEUR' AND EXISTS (SELECT 1 FROM indicateur i "
                        + "WHERE i.critere_id=COALESCE(c.rubrique_id,c.id) AND NOT EXISTS (SELECT 1 FROM note n "
                        + "WHERE n.copie_id=cp.id AND n.cible='I:'||c.id||':'||i.id))))) "
                        + "THEN 1 ELSE 0 END corrected "
                        + "FROM copie cp WHERE cp.evaluation_id=? ORDER BY "
                        + "CASE WHEN cp.anonyme=1 THEN cp.dossier ELSE cp.nom END,"
                        + "CASE WHEN cp.anonyme=1 THEN cp.dossier ELSE cp.prenom END,cp.dossier",
                CopiesController::copyLabel, main.evaluationId()));
        selectCopy(selected);
    }

    /**
     * Construit le libellé utilisé dans les autres sélecteurs de copies.
     * @param row données de la copie et de son état
     * @return libellé de la copie, de son identité et de son état
     */
    private static String copyLabel(Map<String, Object> row) {
        String identity = number(row, "anonyme") == 1 ? " — anonyme"
                : text(row, "nom").isBlank() ? ""
                : " — " + ("EQUIPE".equals(text(row, "association_type"))
                        ? "Équipe : " + text(row, "nom")
                        : text(row, "nom") + ", " + text(row, "prenom")
                                + (text(row, "da").isBlank() ? "" : " (" + text(row, "da") + ")"));
        return text(row, "dossier") + identity
                + (number(row, "plagiat") != 0 ? "\nPlagiat"
                : number(row, "corrected") == 1 ? "\n✓ Corrigée" : "\nÀ corriger");
    }

    /**
     * Résout et valide le dossier de copies configuré pour l'évaluation.
     * @return chemin du dossier de copies validé
     * @throws Exception si le dossier configuré est invalide ou inaccessible
     */
    private Path source() throws Exception {
        return CopyFileService.directory(text(main.currentEvaluation().data(), "copies"));
    }

    /** Déclenche l'importation des sous-dossiers de copies. */
    @FXML private void scan() { safe(this::importCopies); }
    /** Ajoute une copie vide, avec dossier physique seulement si une racine est configurée. */
    @FXML private void addCopy() { safe(this::createEmptyCopy); }
    /** Ouvre la saisie répétée des élèves. */
    @FXML private void addStudents() { safe(this::showStudentEntry); }
    /** Ouvre l'association du nom et du prénom de la copie sélectionnée. */
    @FXML private void editAssociation() { safe(this::associateCopy); }
    /** Supprime l'entrée de la copie sélectionnée en conservant son dossier sur disque. */
    @FXML private void deleteCopy() { safe(this::removeSelectedCopy); }
    /** Supprime toutes les entrées de copies en conservant leurs dossiers sur disque. */
    @FXML private void deleteAllCopies() { safe(this::removeAllCopies); }
    /** Anonymise la copie sélectionnée après confirmation. */
    @FXML private void anonymise() { safe(() -> rename(false, true)); }
    /** Rétablit le nom original de la copie sélectionnée après confirmation. */
    @FXML private void deanonymise() { safe(() -> rename(false, false)); }
    /** Anonymise les copies non anonymisées après confirmation. */
    @FXML private void anonymiseAll() { safe(() -> rename(true, true)); }
    /** Rétablit les noms originaux des copies anonymisées après confirmation. */
    @FXML private void deanonymiseAll() { safe(() -> rename(true, false)); }
    /** Présente l'aperçu d'aplatissement de toutes les copies. */
    @FXML private void flatten() { safe(this::flattenAllCopies); }
    /** Exporte la grille de la copie sélectionnée. */
    @FXML private void exportCopy() { safe(this::exportSelectedCopy); }
    /** Exporte les grilles de toutes les copies après confirmation. */
    @FXML private void exportAll() { safe(this::exportAllCopies); }

    /**
     * Choisit le format des noms, importe les dossiers et invite à vérifier les associations proposées.
     * @throws Exception si l'importation des dossiers ou le rechargement des copies échoue
     */
    private void importCopies() throws Exception {
        long evaluation = main.evaluationId();
        Path root = source();
        List<CopyFileService.StudentNameFormat> formats = List.of(
                CopyFileService.StudentNameFormat.FIRST_LAST_WITH_DA,
                CopyFileService.StudentNameFormat.LAST_FIRST_WITH_DA,
                CopyFileService.StudentNameFormat.FIRST_LAST,
                CopyFileService.StudentNameFormat.LAST_FIRST);
        ChoiceDialog<CopyFileService.StudentNameFormat> dialog =
                new ChoiceDialog<>(formats.get(0), formats);
        UiStyles.apply(dialog.getDialogPane());
        UiStyles.limitWidth(dialog.getDialogPane());
        dialog.initOwner(stage);
        dialog.setTitle("Format des noms des copies");
        dialog.setHeaderText("Les dossiers non conformes seront importés sans association. "
                + "Les noms supplémentaires sont ajoutés au nom de famille.");
        dialog.setContentText("Format des dossiers :");
        Optional<CopyFileService.StudentNameFormat> format = dialog.showAndWait();
        if (format.isEmpty()) return;
        files.scan(evaluation, root, format.get());
        main.refreshAll();
        info("Dossiers importés. Vérifiez ou complétez les associations nom/prénom/DA avant l'export.");
    }

    /**
     * Enregistre l'association de la copie sélectionnée à une personne ou à une équipe.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void associateCopy() throws Exception {
        Row copy = selectedCopy();
        id(copy, "Sélectionnez une copie.");
        if (number(copy.data(), "anonyme") != 0) {
            throw new IllegalStateException("Désanonymisez la copie avant de consulter son association.");
        }
        AssociationType initialType = "EQUIPE".equals(text(copy.data(), "association_type"))
                ? AssociationType.EQUIPE : AssociationType.PERSONNE;
        Optional<CopyAssociation> selection = associationForm("Associer la copie",
                "Choisissez une personne ou une équipe.", initialType,
                text(copy.data(), "nom"), text(copy.data(), "prenom"), text(copy.data(), "da"), false);
        if (selection.isEmpty()) return;
        CopyAssociation association = selection.get();
        boolean team = association.type() == AssociationType.EQUIPE;
        db.execute("UPDATE copie SET association_type=?,nom=?,prenom=?,da=? WHERE id=?",
                association.type().databaseValue, association.name(), team ? "" : association.firstName(),
                team ? "" : association.studentNumber(), copy.id());
        main.refreshAll();
    }

    /**
     * Affiche un formulaire commun aux associations existantes et aux nouvelles copies vides.
     * @param title titre du formulaire
     * @param header en-tête du formulaire
     * @param initialType type d'association initial
     * @param initialName nom initial de la personne ou de l'équipe
     * @param initialFirstName prénom initial
     * @param initialStudentNumber numéro d'élève initial
     * @param validateFolderName indique si le nom doit aussi être valide comme nom de dossier
     * @return association confirmée, ou résultat vide si le formulaire est annulé
     */
    private Optional<CopyAssociation> associationForm(String title, String header, AssociationType initialType,
                                                       String initialName, String initialFirstName,
                                                       String initialStudentNumber, boolean validateFolderName) {
        Dialog<CopyAssociation> dialog = new Dialog<>();
        UiStyles.apply(dialog.getDialogPane());
        dialog.initOwner(stage);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        ComboBox<AssociationType> associationType = new ComboBox<>();
        associationType.getItems().setAll(AssociationType.values());
        associationType.setValue(initialType);
        associationType.setId("associationType");
        TextField name = new TextField(initialName);
        name.setId("associationName");
        TextField firstName = new TextField(initialFirstName);
        firstName.setId("associationFirstName");
        TextField studentNumber = new TextField(initialStudentNumber);
        studentNumber.setId("associationStudentNumber");
        Label nameLabel = new Label();
        Label firstNameLabel = new Label("Prénom");
        Label studentNumberLabel = new Label("Numéro de DA (facultatif)");
        Label typeLabel = new Label("Type");
        typeLabel.setLabelFor(associationType);
        nameLabel.setLabelFor(name);
        firstNameLabel.setLabelFor(firstName);
        studentNumberLabel.setLabelFor(studentNumber);
        UiStyles.tooltip(associationType, "Une équipe est enregistrée avec un seul nom; le prénom et le numéro de DA "
                + "s'appliquent seulement aux personnes.");

        GridPane fields = new GridPane();
        fields.setHgap(10);
        fields.setVgap(8);
        fields.add(typeLabel, 0, 0);
        fields.add(associationType, 1, 0);
        fields.add(nameLabel, 0, 1);
        fields.add(name, 1, 1);
        fields.add(firstNameLabel, 0, 2);
        fields.add(firstName, 1, 2);
        fields.add(studentNumberLabel, 0, 3);
        fields.add(studentNumber, 1, 3);
        dialog.getDialogPane().setContent(new VBox(8, fields));

        Runnable updateFields = () -> {
            boolean team = associationType.getValue() == AssociationType.EQUIPE;
            nameLabel.setText(team ? "Nom de l'équipe" : "Nom");
            firstNameLabel.setVisible(!team);
            firstNameLabel.setManaged(!team);
            firstName.setVisible(!team);
            firstName.setManaged(!team);
            studentNumberLabel.setVisible(!team);
            studentNumberLabel.setManaged(!team);
            studentNumber.setVisible(!team);
            studentNumber.setManaged(!team);
        };
        updateFields.run();
        associationType.valueProperty().addListener((observable, oldValue, newValue) -> updateFields.run());
        dialog.getDialogPane().lookupButton(ButtonType.OK).disableProperty().bind(Bindings.createBooleanBinding(
                () -> !validAssociation(associationType.getValue(), name.getText(), firstName.getText(),
                        validateFolderName),
                associationType.valueProperty(), name.textProperty(), firstName.textProperty()));
        dialog.setResultConverter(button -> button == ButtonType.OK
                ? new CopyAssociation(associationType.getValue(), name.getText().trim(),
                        firstName.getText().trim(), studentNumber.getText().trim())
                : null);
        return dialog.showAndWait();
    }

    /**
     * Valide le nom selon le type d'association sélectionné.
     * @param type type d'association
     * @param name nom de famille ou nom d'équipe
     * @param firstName prénom de la personne associée
     * @param validateFolderName indique si le nom doit aussi être valide comme nom de dossier
     * @return {@code true} si les noms sont valides pour ce type d'association
     */
    private static boolean validAssociation(AssociationType type, String name, String firstName,
                                            boolean validateFolderName) {
        boolean validNames = type == AssociationType.EQUIPE
                ? name != null && !name.isBlank()
                : name != null && !name.isBlank() && firstName != null && !firstName.isBlank();
        if (!validNames || !validateFolderName) return validNames;
        try {
            if (type == AssociationType.EQUIPE) DocxExporter.filename(name.trim());
            else DocxExporter.filename(name.trim(), firstName.trim());
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * Vérifie qu'une copie possède un nom de fichier accepté par l'exporteur.
     * @param copy copie dont le nom doit être vérifié
     * @return {@code true} si le nom d'export est valide
     */
    private boolean hasValidExportName(Row copy) {
        if (copy == null) return false;
        try {
            DocxExporter.filename(copy.data());
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * Vérifie que le lot n'est pas vide et ne contient aucun nom de fichier invalide ou dupliqué.
     * @return {@code true} si le lot n'est pas vide et si tous les noms sont valides et distincts
     */
    private boolean hasDistinctExportNames() {
        if (copies.isEmpty()) return false;
        Set<String> names = new HashSet<>();
        for (Row copy : copies) {
            if (!hasValidExportName(copy)) return false;
            if (!names.add(DocxExporter.filename(copy.data()))) return false;
        }
        return true;
    }

    /**
     * Exporte un document pour la copie courante et affiche son chemin.
     * @throws Exception si l'exportation du document échoue
     */
    private void exportSelectedCopy() throws Exception {
        main.evaluationId();
        Row copy = selectedCopy();
        id(copy, "Sélectionnez une copie.");
        Path result = new DocxExporter(db).export(main.currentEvaluation().data(), copy.data());
        infoExport("Grille exportée", result.getParent(), result.getFileName());
    }

    /**
     * Exporte le lot et indique le nombre de documents créés si une erreur l'interrompt.
     * @throws Exception si l'exportation du lot échoue
     */
    private void exportAllCopies() throws Exception {
        main.evaluationId();
        List<Row> allCopies = copies();
        if (allCopies.isEmpty()) throw new IllegalArgumentException("Aucune copie à exporter.");
        if (!confirm("Exporter les grilles",
                allCopies.size() + " grille(s) seront créées; les fichiers existants seront remplacés. Continuer ?")) return;
        Path exportDirectory = CopyFileService.directory(text(main.currentEvaluation().data(), "exports"));
        int completed = 0;
        try {
            for (Row copy : allCopies) {
                new DocxExporter(db).export(main.currentEvaluation().data(), copy.data());
                completed++;
            }
        } catch (Exception exception) {
            throw new Exception(completed + " grille(s) exportées avant l'erreur : "
                    + exception.getMessage(), exception);
        }
        infoExport(completed + " grille(s) exportées.", exportDirectory, null);
    }

    /**
     * Crée une copie vide associée à une personne ou une équipe.
     * @throws Exception si la création ou le rechargement de la copie échoue
     */
    private void createEmptyCopy() throws Exception {
        long evaluation = main.evaluationId();
        Optional<CopyAssociation> selection = associationForm("Ajouter une copie vide",
                "Choisissez une personne ou une équipe.", AssociationType.PERSONNE,
                "", "", "", true);
        if (selection.isEmpty()) return;
        CopyAssociation association = selection.get();
        String copiesPath = text(main.currentEvaluation().data(), "copies");
        if (association.type() == AssociationType.EQUIPE) {
            if (copiesPath.isBlank()) {
                files.createEmptyTeamCopyWithoutFolder(evaluation, association.name());
            } else {
                files.createEmptyTeamCopy(evaluation, source(), association.name());
            }
        } else {
            if (copiesPath.isBlank()) {
                files.createEmptyCopyWithoutFolder(evaluation, association.name(), association.firstName(),
                        association.studentNumber());
            } else {
                files.createEmptyCopy(evaluation, source(), association.name(), association.firstName(),
                        association.studentNumber());
            }
        }
        main.refreshAll();
        info(copiesPath.isBlank()
                ? "Copie ajoutée sans dossier physique."
                : "Copie ajoutée avec un dossier vide.");
    }

    /** Permet d'enregistrer plusieurs élèves sans refermer le formulaire. */
    private void showStudentEntry() {
        long evaluation = main.evaluationId();
        Dialog<Void> dialog = new Dialog<>();
        UiStyles.apply(dialog.getDialogPane());
        dialog.initOwner(stage);
        dialog.setTitle("Ajouter des élèves en série");
        dialog.setHeaderText("Chaque ajout est enregistré immédiatement.");
        ButtonType add = new ButtonType("Ajouter", ButtonBar.ButtonData.OTHER);
        dialog.getDialogPane().getButtonTypes().addAll(add, ButtonType.CLOSE);

        TextField name = new TextField();
        name.setId("batchStudentName");
        TextField firstName = new TextField();
        firstName.setId("batchStudentFirstName");
        TextField studentNumber = new TextField();
        studentNumber.setId("batchStudentNumber");
        GridPane fields = new GridPane();
        fields.setHgap(10);
        fields.setVgap(8);
        Label nameLabel = new Label("Nom");
        Label firstNameLabel = new Label("Prénom");
        Label studentNumberLabel = new Label("Numéro de DA (facultatif)");
        nameLabel.setLabelFor(name);
        firstNameLabel.setLabelFor(firstName);
        studentNumberLabel.setLabelFor(studentNumber);
        fields.addRow(0, nameLabel, name);
        fields.addRow(1, firstNameLabel, firstName);
        fields.addRow(2, studentNumberLabel, studentNumber);
        Label result = new Label();
        result.setId("batchStudentResult");
        result.setWrapText(true);
        dialog.getDialogPane().setContent(new VBox(8, fields, result));
        Button addButton = (Button) dialog.getDialogPane().lookupButton(add);
        addButton.setId("batchAddButton");
        addButton.disableProperty().bind(Bindings.createBooleanBinding(
                () -> !validAssociation(AssociationType.PERSONNE, name.getText(), firstName.getText(), true),
                name.textProperty(), firstName.textProperty()));
        addButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            event.consume();
            result.setText("");
            safe(() -> {
                String copiesPath = text(main.currentEvaluation().data(), "copies");
                if (copiesPath.isBlank()) {
                    files.createEmptyCopyWithoutFolder(evaluation, name.getText(), firstName.getText(),
                            studentNumber.getText());
                } else {
                    files.createEmptyCopy(evaluation, source(), name.getText(), firstName.getText(),
                            studentNumber.getText());
                }
                result.setText("Élève ajouté : " + name.getText().trim() + ", " + firstName.getText().trim());
                name.clear();
                firstName.clear();
                studentNumber.clear();
                main.refreshAll();
                name.requestFocus();
            });
        });
        dialog.showAndWait();
    }

    /**
     * Vérifie les champs de nom et prénom pour l'exportation.
     * @param values champs de nom et prénom
     * @return {@code true} si les deux noms forment un nom d'export valide
     */
    private static boolean validStudentName(List<String> values) {
        if (values.size() < 2 || !notBlank(values.get(0)) || !notBlank(values.get(1))) return false;
        try {
            DocxExporter.filename(values.get(0).trim(), values.get(1).trim());
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * Supprime après confirmation la copie sélectionnée sans supprimer son dossier.
     * @throws Exception si la suppression ou le rechargement des données échoue
     */
    private void removeSelectedCopy() throws Exception {
        Row copy = selectedCopy();
        id(copy, "Sélectionnez une copie.");
        if (!confirm("Supprimer la copie",
                "L'entrée de « " + text(copy.data(), "dossier") + " » et ses données de correction seront supprimées. "
                        + "Le dossier et ses fichiers sur disque seront conservés. Continuer ?")) return;
        removeCopyRecords(List.of(copy));
        main.refreshAll();
        info("Copie supprimée de l'évaluation; son dossier a été conservé.");
    }

    /**
     * Supprime après confirmation toutes les copies sans supprimer leurs dossiers.
     * @throws Exception si la suppression ou le rechargement des données échoue
     */
    private void removeAllCopies() throws Exception {
        List<Row> allCopies = copies();
        if (allCopies.isEmpty()) {
            info("Aucune copie à supprimer.");
            return;
        }
        if (!confirm("Supprimer toutes les copies",
                allCopies.size() + " entrée(s) et leurs données de correction seront supprimées. "
                        + "Les dossiers et fichiers sur disque seront conservés. Continuer ?")) return;
        removeCopyRecords(allCopies);
        main.refreshAll();
        info(allCopies.size() + " copie(s) supprimée(s) de l'évaluation; les dossiers ont été conservés.");
    }

    /**
     * Supprime transactionnellement les copies et leurs données de correction.
     * @param removedCopies copies dont les données doivent être supprimées
     * @throws Exception si la transaction échoue
     */
    private void removeCopyRecords(List<Row> removedCopies) throws Exception {
        long evaluation = main.evaluationId();
        db.beginTransaction();
        try {
            for (Row copy : removedCopies) {
                db.execute("DELETE FROM choix WHERE copie_id=?", copy.id());
                db.execute("DELETE FROM commentaire_choisi WHERE copie_id=?", copy.id());
                db.execute("DELETE FROM deduction_choisie WHERE copie_id=?", copy.id());
                db.execute("DELETE FROM note WHERE copie_id=?", copy.id());
                db.execute("DELETE FROM copie WHERE id=? AND evaluation_id=?", copy.id(), evaluation);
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
    }

    /**
     * Renomme une ou plusieurs copies et indique le nombre traité si une erreur interrompt le lot.
     * @param all indique si toutes les copies doivent être traitées
     * @param anonymise indique s'il s'agit d'une anonymisation plutôt que d'une restauration
     * @throws Exception si le renommage ou le rechargement des copies échoue
     */
    private void rename(boolean all, boolean anonymise) throws Exception {
        main.evaluationId();
        Path root = source();
        List<Row> selected;
        if (all) {
            selected = copies().stream()
                    .filter(row -> (number(row.data(), "anonyme") == 0) == anonymise).toList();
        } else {
            Row copy = selectedCopy();
            id(copy, "Sélectionnez une copie.");
            selected = List.of(copy);
        }
        if (selected.isEmpty()) {
            info("Aucune copie à modifier.");
            return;
        }
        String fileNames = anonymise
                ? "\nLes noms de fichiers contenant le nom ou le prénom de l'élève seront aussi anonymisés."
                : "\nLes noms de fichiers anonymisés seront restaurés.";
        if (!confirm(anonymise ? "Anonymiser" : "Désanonymiser", selected.size()
                + " dossier(s) seront renommés dans :\n" + root + fileNames
                + "\nUne sauvegarde préalable est recommandée.")) return;
        int completed = 0;
        try {
            for (Row copy : selected) {
                files.rename(root, copy.data(), anonymise);
                completed++;
            }
        } catch (Exception exception) {
            throw new Exception(completed + " dossier(s) traités avant l'erreur : " + exception.getMessage(), exception);
        } finally {
            main.refreshAll();
        }
        info(completed + " dossier(s) renommés.");
    }

    /**
     * Choisit un sous-chemin après le premier niveau puis traite les copies correspondantes.
     * @throws Exception si la préparation ou l'aplatissement des dossiers échoue
     */
    private void flattenAllCopies() throws Exception {
        List<Row> allCopies = copies();
        if (allCopies.isEmpty()) {
            info("Aucune copie à aplatir.");
            return;
        }
        Path root = source();
        List<Path> directories = new ArrayList<>();
        for (Row copy : allCopies) {
            directories.add(CopyFileService.child(root, text(copy.data(), "dossier")));
        }
        List<Path> options = CopyFileService.flattenOptionsIgnoringFirstLevel(directories);
        if (options.isEmpty()) {
            info("Aucun sous-dossier n'a été trouvé sous le premier niveau des copies.");
            return;
        }
        List<String> choices = options.stream().map(Path::toString).toList();
        ChoiceDialog<String> dialog = new ChoiceDialog<>(choices.get(0), choices);
        UiStyles.apply(dialog.getDialogPane());
        UiStyles.limitWidth(dialog.getDialogPane());
        dialog.initOwner(stage);
        dialog.setTitle("Choisir un sous-dossier");
        dialog.setHeaderText("Le premier niveau (nom de l'élève) est ignoré. Sélectionnez le sous-chemin à conserver.");
        dialog.setContentText("Sous-dossier :");
        Optional<String> selected = dialog.showAndWait();
        if (selected.isEmpty()) return;

        Path relative = Path.of(selected.get()).normalize();
        List<CopyFileService.FlattenPlan> plans = new ArrayList<>();
        int missing = 0;
        int ambiguous = 0;
        for (Path directory : directories) {
            List<Path> matches = CopyFileService.matchingFlattenOptions(directory, relative);
            if (matches.size() == 1) {
                plans.add(CopyFileService.flattenPlan(directory, matches.get(0)));
            } else if (matches.isEmpty()) {
                missing++;
            } else {
                ambiguous++;
            }
        }
        if (plans.isEmpty()) {
            info("Aucune copie ne contient un seul sous-dossier correspondant à « " + relative + " ».");
            return;
        }
        String warning = (missing == 0 ? "" : "\nAvertissement : " + missing
                + " dossier(s) sans ce sous-dossier seront ignorés.")
                + (ambiguous == 0 ? "" : "\nAvertissement : " + ambiguous
                        + " dossier(s) avec plusieurs correspondances seront ignorés.");
        if (confirm("Aperçu de l'aplatissement",
                "Le contenu de « " + relative + " » sera déplacé à la racine de "
                        + plans.size() + " dossier(s) sur " + allCopies.size()
                        + ". Les autres fichiers et sous-dossiers des dossiers traités seront supprimés."
                        + warning + "\n\n"
                        + "Une sauvegarde préalable est recommandée.")) {
            CopyFileService.flattenAll(plans);
            info(plans.size() + " dossier(s) aplati(s)."
                    + (missing + ambiguous == 0 ? ""
                            : " Avertissement : " + (missing + ambiguous) + " dossier(s) ignoré(s)."));
        }
    }
}
