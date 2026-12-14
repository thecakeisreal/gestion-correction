package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import ca.gestioncorrection.service.DocxExporter;
import ca.gestioncorrection.service.GridDocxImporter;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Gère les critères, niveaux et blocs descriptifs de la grille d'une évaluation.
 *
 * @author AI
 */
public class GridController extends ViewSupport {
    @FXML private ListView<Row> criteria;
    @FXML private ListView<Row> levels;
    @FXML private ListView<Row> blocks;
    @FXML private Label totalPoints;
    @FXML private Button addCriterionButton;
    @FXML private Button modifyCriterionButton;
    @FXML private Button deleteCriterionButton;
    @FXML private Button addLevelButton;
    @FXML private Button modifyLevelButton;
    @FXML private Button deleteLevelButton;
    @FXML private Button addBlockButton;
    @FXML private Button modifyBlockButton;
    @FXML private Button resetBlocksButton;
    @FXML private Button gridLockButton;
    @FXML private Button importGridButton;
    @FXML private Button exportEmptyGridButton;
    private final SimpleBooleanProperty gridLocked = new SimpleBooleanProperty();

    /** Crée le contrôleur instancié par le chargeur FXML. */
    public GridController() {}

    /** Configure les dépendances et active les actions selon les sélections courantes. */
    @Override
    void configure(MainController main, Database db, Stage stage) {
        super.configure(main, db, stage);
        wrapRows(criteria);
        wrapRows(levels);
        wrapRows(blocks);
        BooleanBinding noEvaluation = main.evaluationProperty().isNull();
        BooleanBinding noCriterion = criteria.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noLevel = levels.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noBlock = blocks.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding gridReadOnly = noEvaluation.or(gridLocked);
        criteria.disableProperty().bind(noEvaluation);
        levels.disableProperty().bind(noEvaluation);
        addCriterionButton.disableProperty().bind(gridReadOnly);
        addLevelButton.disableProperty().bind(gridReadOnly);
        modifyCriterionButton.disableProperty().bind(gridReadOnly.or(noCriterion));
        deleteCriterionButton.disableProperty().bind(gridReadOnly.or(noCriterion));
        modifyLevelButton.disableProperty().bind(gridReadOnly.or(noLevel));
        deleteLevelButton.disableProperty().bind(gridReadOnly.or(noLevel));
        blocks.disableProperty().bind(noEvaluation.or(noCriterion));
        addBlockButton.disableProperty().bind(gridReadOnly.or(noCriterion));
        modifyBlockButton.disableProperty().bind(gridReadOnly.or(noCriterion).or(noBlock));
        resetBlocksButton.disableProperty().bind(gridReadOnly.or(noCriterion).or(Bindings.isEmpty(blocks.getItems())));
        gridLockButton.disableProperty().bind(noEvaluation);
        importGridButton.disableProperty().bind(noEvaluation.or(gridLocked));
        exportEmptyGridButton.disableProperty().bind(noEvaluation);
        gridLockButton.textProperty().bind(Bindings.when(gridLocked)
                .then("Déverrouiller la grille").otherwise("Verrouiller la grille"));
        criteria.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading()) safe(this::loadBlocks);
        });
    }

    /** Recharge les critères et les niveaux de l'évaluation tout en conservant la sélection. */
    void refreshLists() throws Exception {
        if (main.currentEvaluation() == null) {
            gridLocked.set(false);
            totalPoints.setText("Total des points : 0");
            criteria.getItems().clear();
            levels.getItems().clear();
            blocks.getItems().clear();
            return;
        }
        long evaluation = main.evaluationId();
        List<Map<String, Object>> lock = db.query("SELECT locked FROM grille_lock WHERE evaluation_id=?", evaluation);
        gridLocked.set(!lock.isEmpty() && number(lock.get(0), "locked") != 0);
        double total = ((Number) db.query(
                "SELECT COALESCE(SUM(ponderation),0) total FROM critere WHERE evaluation_id=?", evaluation)
                .get(0).get("total")).doubleValue();
        totalPoints.setText("Total des points : " + formatNumber(total));
        setRows(criteria, rows("SELECT * FROM critere WHERE evaluation_id=? ORDER BY region,id",
                row -> (text(row, "region").isBlank() ? "" : text(row, "region") + " — ")
                        + text(row, "nom") + "\nIndicateurs : " + text(row, "indicateur")
                        + "\nPondération : " + formatNumber(row.get("ponderation")), evaluation));
        setRows(levels, rows("SELECT * FROM niveau WHERE evaluation_id=? ORDER BY minimum,id",
                row -> text(row, "nom") + " — " + formatNumber(row.get("minimum")) + " – "
                        + formatNumber(row.get("maximum")), evaluation));
    }

    /** Charge tous les blocs du critère sélectionné et indique leur niveau. */
    void loadBlocks() throws Exception {
        Row criterion = criteria.getSelectionModel().getSelectedItem();
        if (criterion == null) {
            blocks.getItems().clear();
            return;
        }
        setRows(blocks, rows("SELECT b.*,n.nom niveau,n.minimum FROM bloc b "
                        + "JOIN niveau n ON n.id=b.niveau_id WHERE b.critere_id=? ORDER BY n.minimum,n.id,b.id",
                row -> text(row, "niveau") + " — " + text(row, "texte"), criterion.id()));
    }

    /** Ouvre le formulaire de création d'un critère. */
    @FXML private void addCriterion() { safe(() -> editCriterion(false)); }
    /** Ouvre le formulaire de modification du critère sélectionné. */
    @FXML private void modifyCriterion() { safe(() -> editCriterion(true)); }
    /** Supprime le critère sélectionné et ses données liées après confirmation. */
    @FXML private void deleteCriterion() { safe(this::removeCriterion); }
    /** Ouvre le formulaire de création d'un niveau. */
    @FXML private void addLevel() { safe(() -> editLevel(false)); }
    /** Ouvre le formulaire de modification du niveau sélectionné. */
    @FXML private void modifyLevel() { safe(() -> editLevel(true)); }
    /** Supprime le niveau sélectionné et ses blocs liés après confirmation. */
    @FXML private void deleteLevel() { safe(this::removeLevel); }
    /** Ouvre un formulaire unique pour saisir les descriptions de tous les niveaux du critère. */
    @FXML private void addBlock() { safe(this::editBlocks); }
    /** Ouvre le formulaire de modification du bloc sélectionné. */
    @FXML private void modifyBlock() { safe(this::editBlock); }
    /** Supprime tous les blocs du critère sélectionné après confirmation. */
    @FXML private void resetBlocks() { safe(this::deleteBlocks); }
    /** Verrouille ou déverrouille les modifications de la grille de l'évaluation courante. */
    @FXML private void toggleGridLock() { safe(this::toggleLock); }
    /** Importe une grille DOCX après validation et confirmation du remplacement si nécessaire. */
    @FXML private void importGrid() { safe(this::chooseAndImportGrid); }
    /** Exporte un modèle DOCX sans sélections ni notes propres à une copie. */
    @FXML private void exportEmptyGrid() { safe(this::chooseAndExportEmptyGrid); }

    /** Choisit un document, le valide, puis remplace la grille de l'évaluation courante. */
    private void chooseAndImportGrid() throws Exception {
        long evaluation = main.evaluationId();
        if (gridLocked.get()) {
            throw new IllegalStateException("Déverrouillez la grille avant d'en importer une autre.");
        }
        FileChooser chooser = docxChooser("Importer une grille");
        File selected = chooser.showOpenDialog(stage);
        if (selected == null) return;
        GridDocxImporter importer = new GridDocxImporter();
        GridDocxImporter.Grid imported = importer.read(selected.toPath());
        boolean hasExistingGrid = !db.query(
                "SELECT 1 FROM critere WHERE evaluation_id=? UNION ALL "
                        + "SELECT 1 FROM niveau WHERE evaluation_id=? LIMIT 1",
                evaluation, evaluation).isEmpty();
        if (hasExistingGrid && !confirm("Remplacer la grille",
                "La grille existante, ses blocs, commentaires, sélections et notes associées seront supprimés. "
                        + "Les déductions resteront intactes. Continuer ?")) {
            return;
        }
        importer.importInto(db, evaluation, imported, hasExistingGrid);
        main.refreshAll();
        info("Grille importée.");
    }

    /** Choisit la destination et écrit un modèle vierge au format DOCX des grilles. */
    private void chooseAndExportEmptyGrid() throws Exception {
        main.evaluationId();
        FileChooser chooser = docxChooser("Exporter une grille vide");
        String name = text(main.currentEvaluation().data(), "nom")
                .replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_").trim();
        chooser.setInitialFileName((name.isBlank() ? "Grille" : name) + " - grille vide.docx");
        File selected = chooser.showSaveDialog(stage);
        if (selected == null) return;
        Path target = withDocxExtension(selected.toPath());
        if (Files.exists(target) && !confirm("Remplacer le fichier",
                "Le fichier existe déjà. Voulez-vous le remplacer ?")) {
            return;
        }
        Path result = new DocxExporter(db).exportEmptyGrid(main.currentEvaluation().data(), target);
        info("Grille vide exportée :\n" + result);
    }

    /** Crée un sélecteur de fichiers limité aux documents DOCX. */
    private static FileChooser docxChooser(String title) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Document Word (*.docx)", "*.docx"));
        return chooser;
    }

    /** Ajoute l'extension DOCX lorsque le sélecteur de fichiers ne l'a pas fournie. */
    private static Path withDocxExtension(Path path) {
        String filename = path.getFileName().toString();
        return filename.toLowerCase(Locale.ROOT).endsWith(".docx")
                ? path : path.resolveSibling(filename + ".docx");
    }

    /** Crée ou modifie un critère et sélectionne le nouveau critère après son enregistrement. */
    private void editCriterion(boolean edit) throws Exception {
        long evaluation = main.evaluationId();
        Row selected = criteria.getSelectionModel().getSelectedItem();
        if (edit) id(selected, "Sélectionnez un critère.");
        Map<String, Object> existing = edit ? selected.data() : Map.of();
        Optional<List<String>> fields = form(edit ? "Modifier le critère" : "Ajouter un critère",
                new String[]{"Région (facultative)", "Critère d'évaluation", "Indicateur", "Pondération"},
                values -> notBlank(values.get(1)) && notBlank(values.get(2)) && validDecimal(values.get(3), true),
                "Le critère et l'indicateur sont obligatoires ; la pondération doit être un nombre positif ou nul.",
                text(existing, "region"), text(existing, "nom"), text(existing, "indicateur"),
                edit ? text(existing, "ponderation") : "0");
        if (fields.isEmpty()) return;

        List<String> values = fields.get();
        String region = values.get(0).trim();
        String name = required(values.get(1), "Le critère");
        String indicator = String.join("\n", values.get(2).lines()
                .map(String::trim).filter(GridController::notBlank).toList());
        double weight = decimal(values.get(3), true);
        long criterionId;
        if (edit) {
            if (!region.equals(text(existing, "region"))
                    && !db.query("SELECT n.copie_id FROM note n JOIN copie cp ON cp.id=n.copie_id WHERE cp.evaluation_id=?", evaluation).isEmpty()) {
                throw new IllegalArgumentException("La région ne peut pas être modifiée après la saisie de points pour cette évaluation.");
            }
            db.execute("UPDATE critere SET region=?,nom=?,indicateur=?,ponderation=? WHERE id=?",
                    region, name, indicator, weight, selected.id());
            criterionId = selected.id();
        } else {
            criterionId = db.insert("INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                    evaluation, region, name, indicator, weight);
        }
        main.refreshAll();
        if (!edit) {
            long createdId = criterionId;
            criteria.getItems().stream().filter(criterion -> criterion.id() == createdId)
                    .findFirst().ifPresent(criteria.getSelectionModel()::select);
        }
    }

    /** Crée ou modifie un niveau après validation de sa plage. */
    private void editLevel(boolean edit) throws Exception {
        long evaluation = main.evaluationId();
        Row selected = levels.getSelectionModel().getSelectedItem();
        if (edit) id(selected, "Sélectionnez un niveau.");
        Map<String, Object> existing = edit ? selected.data() : Map.of();
        Optional<List<String>> fields = form(edit ? "Modifier le niveau" : "Ajouter un niveau",
                new String[]{"Nom", "Minimum inclus", "Maximum inclus"},
                values -> validLevel(values, edit ? selected : null),
                "Le nom et une plage numérique valide, sans chevauchement avec un autre niveau, sont obligatoires.",
                text(existing, "nom"), text(existing, "minimum"), text(existing, "maximum"));
        if (fields.isEmpty()) return;

        List<String> values = fields.get();
        db.saveLevel(evaluation, edit ? selected.id() : null, required(values.get(0), "Le nom"),
                decimal(values.get(1), false), decimal(values.get(2), false));
        main.refreshAll();
    }

    /** Vérifie les bornes inclusives et leur absence de chevauchement avec les autres niveaux. */
    private boolean validLevel(List<String> values, Row editedLevel) {
        if (!notBlank(values.get(0)) || !validDecimal(values.get(1), false) || !validDecimal(values.get(2), false)) {
            return false;
        }
        double minimum = decimal(values.get(1), false);
        double maximum = decimal(values.get(2), false);
        if (minimum > maximum) return false;
        return levels.getItems().stream()
                .filter(level -> editedLevel == null || level.id() != editedLevel.id())
                .noneMatch(level -> ((Number) level.data().get("minimum")).doubleValue() <= maximum
                        && ((Number) level.data().get("maximum")).doubleValue() >= minimum);
    }

    /** Ajoute les blocs saisis, avec un bloc par ligne dans le champ de chaque niveau. */
    private void editBlocks() throws Exception {
        long criterion = id(criteria.getSelectionModel().getSelectedItem(), "Sélectionnez un critère.");
        List<Row> selectedLevels = levels.getItems();
        if (selectedLevels.isEmpty()) {
            info("Ajoutez d'abord un niveau.");
            return;
        }
        List<String> labels = selectedLevels.stream()
                .map(level -> "Texte descriptif — " + level.label()).toList();
        Optional<List<String>> fields = form("Ajouter les blocs du critère", labels.toArray(String[]::new),
                values -> values.stream().anyMatch(GridController::notBlank),
                "Entrez un bloc par ligne ; les lignes vides seront ignorées.");
        if (fields.isEmpty()) return;

        db.beginTransaction();
        try {
            for (int index = 0; index < selectedLevels.size(); index++) {
                Row level = selectedLevels.get(index);
                for (String description : fields.get().get(index).lines()
                        .map(String::trim).filter(GridController::notBlank).toList()) {
                    db.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                            criterion, level.id(), description);
                }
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
        loadBlocks();
        main.refreshGrading();
    }

    /** Modifie le bloc sélectionné sans dépendre de la sélection du niveau. */
    private void editBlock() throws Exception {
        Row selected = blocks.getSelectionModel().getSelectedItem();
        id(selected, "Sélectionnez un bloc.");
        Optional<List<String>> fields = form("Modifier le bloc",
                new String[]{"Texte descriptif"}, values -> notBlank(values.get(0)),
                "Le texte descriptif est obligatoire.", text(selected.data(), "texte"));
        if (fields.isEmpty()) return;

        String description = required(fields.get().get(0), "Le texte");
        db.execute("UPDATE bloc SET texte=? WHERE id=?", description, selected.id());
        loadBlocks();
        main.refreshGrading();
    }

    /** Supprime les blocs et les données de correction qui leur sont rattachées. */
    private void deleteBlocks() throws Exception {
        long criterion = id(criteria.getSelectionModel().getSelectedItem(), "Sélectionnez un critère.");
        if (db.query("SELECT id FROM bloc WHERE critere_id=?", criterion).isEmpty()) return;
        if (!confirm("Réinitialiser les blocs",
                "Tous les blocs de ce critère et leurs sélections seront supprimés. Les commentaires du critère seront conservés. Continuer ?")) {
            return;
        }

        transaction(() -> deleteBlocksAndDependents("SELECT id FROM bloc WHERE critere_id=?", criterion));
        loadBlocks();
        main.refreshGrading();
        main.refreshSummary();
    }

    /** Supprime le critère sélectionné et les données de correction qui lui sont rattachées. */
    private void removeCriterion() throws Exception {
        Row selected = criteria.getSelectionModel().getSelectedItem();
        long criterion = id(selected, "Sélectionnez un critère.");
        long evaluation = main.evaluationId();
        String region = text(selected.data(), "region");
        if (!confirm("Supprimer le critère",
                "Le critère et ses blocs, commentaires, sélections et notes associées seront supprimés. Continuer ?")) {
            return;
        }

        transaction(() -> {
            db.execute("DELETE FROM choix WHERE critere_id=?", criterion);
            db.execute("DELETE FROM commentaire_choisi WHERE commentaire_id IN "
                    + "(SELECT id FROM commentaire WHERE critere_id=?)", criterion);
            db.execute("DELETE FROM commentaire WHERE critere_id=?", criterion);
            deleteBlocksAndDependents("SELECT id FROM bloc WHERE critere_id=?", criterion);
            db.execute("DELETE FROM note WHERE cible=? AND copie_id IN "
                    + "(SELECT id FROM copie WHERE evaluation_id=?)", "C:" + criterion, evaluation);
            db.execute("DELETE FROM critere WHERE id=? AND evaluation_id=?", criterion, evaluation);
            if (!region.isBlank() && db.query(
                    "SELECT id FROM critere WHERE evaluation_id=? AND region=?", evaluation, region).isEmpty()) {
                db.execute("DELETE FROM note WHERE cible=? AND copie_id IN "
                        + "(SELECT id FROM copie WHERE evaluation_id=?)", "R:" + region, evaluation);
            }
        });
        main.refreshAll();
    }

    /** Supprime le niveau sélectionné avec ses blocs et les données associées. */
    private void removeLevel() throws Exception {
        Row selected = levels.getSelectionModel().getSelectedItem();
        long level = id(selected, "Sélectionnez un niveau.");
        long evaluation = main.evaluationId();
        if (!confirm("Supprimer le niveau",
                "Le niveau, ses blocs et les sélections associées seront supprimés. Les commentaires de leurs critères seront conservés. Continuer ?")) {
            return;
        }

        transaction(() -> {
            deleteBlocksAndDependents("SELECT id FROM bloc WHERE niveau_id=?", level);
            db.execute("DELETE FROM niveau WHERE id=? AND evaluation_id=?", level, evaluation);
        });
        main.refreshAll();
    }

    /** Met à jour et applique le verrouillage persistant de l'évaluation courante. */
    private void toggleLock() throws Exception {
        long evaluation = main.evaluationId();
        boolean locked = !gridLocked.get();
        db.execute("INSERT INTO grille_lock(evaluation_id,locked) VALUES(?,?) "
                        + "ON CONFLICT(evaluation_id) DO UPDATE SET locked=excluded.locked",
                evaluation, locked ? 1 : 0);
        gridLocked.set(locked);
    }

    /** Supprime les blocs identifiés et les choix associés, sans modifier les commentaires du critère. */
    private void deleteBlocksAndDependents(String blockIdsQuery, Object... args) throws Exception {
        String blockIds = "(" + blockIdsQuery + ")";
        db.execute("DELETE FROM choix WHERE bloc_id IN " + blockIds, args);
        db.execute("DELETE FROM bloc WHERE id IN " + blockIds, args);
    }

    /** Encapsule une modification de grille dans une transaction avec annulation sur erreur. */
    private void transaction(Action action) throws Exception {
        db.beginTransaction();
        try {
            action.run();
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
}
