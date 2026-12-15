package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import ca.gestioncorrection.service.CopyFileService;
import ca.gestioncorrection.service.DocxExporter;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Gère les associations d'étudiants et les opérations sur les dossiers de copies.
 *
 * @author AI
 */
public class CopiesController extends ViewSupport {
    @FXML private ListView<Row> copies;
    @FXML private Button scanButton;
    @FXML private MenuItem addCopyButton;
    @FXML private MenuItem editStudentButton;
    @FXML private MenuItem deleteCopyButton;
    @FXML private MenuItem deleteAllCopiesButton;
    @FXML private MenuItem anonymiseButton;
    @FXML private MenuItem deanonymiseButton;
    @FXML private MenuItem anonymiseAllButton;
    @FXML private MenuItem deanonymiseAllButton;
    @FXML private MenuItem flattenButton;
    @FXML private MenuItem exportCopyButton;
    @FXML private MenuItem exportAllButton;
    @FXML private Label sourceHint;
    @FXML private Label exportHint;
    private CopyFileService files;

    /** Crée le contrôleur instancié par le chargeur FXML. */
    public CopiesController() {}

    /** Configure le service de fichiers et lie les actions à leurs prérequis. */
    @Override
    void configure(MainController main, Database db, Stage stage) {
        super.configure(main, db, stage);
        files = new CopyFileService(db);
        wrapRows(copies, row -> false, row -> false,
                row -> number(row.data(), "plagiat") == 0 && number(row.data(), "corrected") != 0);
        BooleanBinding noEvaluation = main.evaluationProperty().isNull();
        BooleanBinding noSource = Bindings.createBooleanBinding(
                () -> main.currentEvaluation() == null || text(main.currentEvaluation().data(), "copies").isBlank(),
                main.evaluationProperty());
        BooleanBinding noCopy = copies.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noCopies = Bindings.isEmpty(copies.getItems());
        BooleanBinding selectedAnonymous = Bindings.createBooleanBinding(
                () -> selectedCopy() != null && number(selectedCopy().data(), "anonyme") != 0,
                copies.getSelectionModel().selectedItemProperty());
        BooleanBinding noIdentifiedCopies = Bindings.createBooleanBinding(
                () -> copies.getItems().stream().noneMatch(row -> number(row.data(), "anonyme") == 0),
                copies.getItems());
        BooleanBinding noAnonymousCopies = Bindings.createBooleanBinding(
                () -> copies.getItems().stream().noneMatch(row -> number(row.data(), "anonyme") != 0),
                copies.getItems());
        BooleanBinding noExportPath = Bindings.createBooleanBinding(
                () -> main.currentEvaluation() == null
                        || text(main.currentEvaluation().data(), "exports").isBlank(),
                main.evaluationProperty());
        BooleanBinding invalidCopyName = Bindings.createBooleanBinding(
                () -> !hasValidExportName(selectedCopy()), copies.getSelectionModel().selectedItemProperty());
        BooleanBinding invalidBatch = Bindings.createBooleanBinding(
                () -> !hasDistinctExportNames(), copies.getItems());
        copies.disableProperty().bind(noEvaluation);
        scanButton.disableProperty().bind(noSource);
        addCopyButton.disableProperty().bind(noEvaluation);
        editStudentButton.disableProperty().bind(noEvaluation.or(noCopy).or(selectedAnonymous));
        deleteCopyButton.disableProperty().bind(noEvaluation.or(noCopy));
        deleteAllCopiesButton.disableProperty().bind(noEvaluation.or(noCopies));
        anonymiseButton.disableProperty().bind(noSource.or(noCopy).or(selectedAnonymous));
        deanonymiseButton.disableProperty().bind(noSource.or(noCopy).or(selectedAnonymous.not()));
        anonymiseAllButton.disableProperty().bind(noSource.or(noIdentifiedCopies));
        deanonymiseAllButton.disableProperty().bind(noSource.or(noAnonymousCopies));
        flattenButton.disableProperty().bind(noSource.or(noCopies));
        exportCopyButton.disableProperty().bind(noExportPath.or(invalidCopyName));
        exportAllButton.disableProperty().bind(noExportPath.or(invalidBatch));
        exportHint.visibleProperty().bind(exportCopyButton.disableProperty().or(exportAllButton.disableProperty()));
        exportHint.managedProperty().bind(exportHint.visibleProperty());
        sourceHint.visibleProperty().bind(noSource);
        sourceHint.managedProperty().bind(sourceHint.visibleProperty());
        copies.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading()) safe(main::copyChanged);
        });
    }

    /** Retourne la copie sélectionnée, ou {@code null}. */
    Row selectedCopy() {
        return copies.getSelectionModel().getSelectedItem();
    }

    /** Retourne un instantané des copies affichées. */
    List<Row> copies() {
        return List.copyOf(copies.getItems());
    }

    /** Répercute dans la liste la copie choisie depuis l'onglet de correction. */
    void selectCopy(Row copy) {
        copies.getSelectionModel().select(copy);
    }

    /** Recharge les copies et leurs états d'anonymisation pour l'évaluation courante. */
    void refreshList() throws Exception {
        if (main.currentEvaluation() == null) {
            copies.getItems().clear();
            return;
        }
        setRows(copies, rows("SELECT cp.*, CASE WHEN EXISTS (SELECT 1 FROM critere c "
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
                        + "CASE WHEN cp.anonyme=1 THEN cp.dossier ELSE cp.prenom END,cp.dossier", row ->
                text(row, "dossier")
                        + (number(row, "anonyme") == 1 ? " — anonyme"
                                : text(row, "nom").isBlank() ? ""
                                        : " — " + text(row, "nom") + ", " + text(row, "prenom")
                                                + (text(row, "da").isBlank()
                                                        ? "" : " (" + text(row, "da") + ")"))
                        + (number(row, "plagiat") != 0 ? "\nPlagiat"
                        : number(row, "corrected") == 1 ? "\n✓ Corrigée" : "\nÀ corriger"), main.evaluationId()));
    }

    /** Résout et valide le dossier de copies configuré pour l'évaluation. */
    private Path source() throws Exception {
        return CopyFileService.directory(text(main.currentEvaluation().data(), "copies"));
    }

    /** Déclenche l'importation des sous-dossiers de copies. */
    @FXML private void scan() { safe(this::importCopies); }
    /** Ajoute une copie vide, avec dossier physique seulement si une racine est configurée. */
    @FXML private void addCopy() { safe(this::createEmptyCopy); }
    /** Ouvre l'association du nom et du prénom de la copie sélectionnée. */
    @FXML private void editStudent() { safe(this::associateStudent); }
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

    /** Choisit le format des noms, importe les dossiers et invite à vérifier les associations proposées. */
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

    /** Enregistre le nom, le prénom et le numéro de DA associés à la copie sélectionnée. */
    private void associateStudent() throws Exception {
        Row copy = selectedCopy();
        id(copy, "Sélectionnez une copie.");
        if (number(copy.data(), "anonyme") != 0) {
            throw new IllegalStateException("Désanonymisez la copie avant de consulter son association.");
        }
        Optional<List<String>> fields = form("Associer l'étudiant",
                new String[]{"Nom", "Prénom", "Numéro de DA (facultatif)"},
                values -> notBlank(values.get(0)) && notBlank(values.get(1)),
                "Le nom et le prénom sont obligatoires; le numéro de DA est facultatif.",
                text(copy.data(), "nom"), text(copy.data(), "prenom"), text(copy.data(), "da"));
        if (fields.isEmpty()) return;
        db.execute("UPDATE copie SET nom=?,prenom=?,da=? WHERE id=?", required(fields.get().get(0), "Le nom"),
                required(fields.get().get(1), "Le prénom"), fields.get().get(2).trim(), copy.id());
        main.refreshAll();
    }

    /** Vérifie qu'une copie possède un nom de fichier accepté par l'exporteur. */
    private boolean hasValidExportName(Row copy) {
        if (copy == null) return false;
        try {
            DocxExporter.filename(copy.data());
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /** Vérifie que le lot n'est pas vide et ne contient aucun nom de fichier invalide ou dupliqué. */
    private boolean hasDistinctExportNames() {
        if (copies.getItems().isEmpty()) return false;
        Set<String> names = new HashSet<>();
        for (Row copy : copies.getItems()) {
            if (!hasValidExportName(copy)) return false;
            if (!names.add(DocxExporter.filename(copy.data()))) return false;
        }
        return true;
    }

    /** Exporte un document pour la copie courante et affiche son chemin. */
    private void exportSelectedCopy() throws Exception {
        main.evaluationId();
        Row copy = selectedCopy();
        id(copy, "Sélectionnez une copie.");
        Path result = new DocxExporter(db).export(main.currentEvaluation().data(), copy.data());
        info("Grille exportée :\n" + result);
    }

    /** Exporte le lot et indique le nombre de documents créés si une erreur l'interrompt. */
    private void exportAllCopies() throws Exception {
        main.evaluationId();
        List<Row> allCopies = copies();
        if (allCopies.isEmpty()) throw new IllegalArgumentException("Aucune copie à exporter.");
        if (!confirm("Exporter les grilles",
                allCopies.size() + " grille(s) seront créées; les fichiers existants seront remplacés. Continuer ?")) return;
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
        info(completed + " grille(s) exportées.");
    }

    private void createEmptyCopy() throws Exception {
        long evaluation = main.evaluationId();
        Optional<List<String>> fields = form("Ajouter une copie vide",
                new String[]{"Nom", "Prénom"}, CopiesController::validStudentName,
                "Le nom et le prénom sont requis et doivent être valides pour un dossier Windows.", "", "");
        if (fields.isEmpty()) return;
        List<String> values = fields.get();
        String copiesPath = text(main.currentEvaluation().data(), "copies");
        String nom = required(values.get(0), "Le nom");
        String prenom = required(values.get(1), "Le prénom");
        if (copiesPath.isBlank()) {
            files.createEmptyCopyWithoutFolder(evaluation, nom, prenom);
        } else {
            files.createEmptyCopy(evaluation, source(), nom, prenom);
        }
        main.refreshAll();
        info(copiesPath.isBlank()
                ? "Copie ajoutée sans dossier physique."
                : "Copie ajoutée avec un dossier vide.");
    }

    private static boolean validStudentName(List<String> values) {
        if (values.size() < 2 || !notBlank(values.get(0)) || !notBlank(values.get(1))) return false;
        try {
            DocxExporter.filename(values.get(0).trim(), values.get(1).trim());
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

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

    /** Renomme une ou plusieurs copies et indique le nombre traité si une erreur interrompt le lot. */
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

    /** Choisit un sous-chemin après le premier niveau puis traite les copies correspondantes. */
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
