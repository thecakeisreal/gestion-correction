package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import ca.gestioncorrection.service.DocxExporter;
import ca.gestioncorrection.service.GridDocxImporter;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.math.BigDecimal;
import java.math.MathContext;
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
    /** Liste des critères de la grille. */
    @FXML private ListView<Row> criteria;
    /** Liste des indicateurs du critère sélectionné. */
    @FXML private ListView<Row> indicators;
    /** Liste des séries de l'indicateur sélectionné. */
    @FXML private ListView<Row> blockSeries;
    /** Liste des niveaux de performance. */
    @FXML private ListView<Row> levels;
    /** Liste des blocs de la série sélectionnée. */
    @FXML private ListView<Row> blocks;
    /** Sélecteur du mode de saisie des points. */
    @FXML private ComboBox<String> pointsMode;
    /** Affichage de la pondération totale de la grille. */
    @FXML private Label totalPoints;
    /** Commande d'ajout d'un critère. */
    @FXML private Button addCriterionButton;
    /** Commande d'ajout d'un critère lié. */
    @FXML private Button addLinkedCriterionButton;
    /** Commande de modification d'un critère. */
    @FXML private Button modifyCriterionButton;
    /** Commande de suppression d'un critère. */
    @FXML private Button deleteCriterionButton;
    /** Commande d'ajout d'un indicateur. */
    @FXML private Button addIndicatorButton;
    /** Commande de modification d'un indicateur. */
    @FXML private Button modifyIndicatorButton;
    /** Commande de suppression d'un indicateur. */
    @FXML private Button deleteIndicatorButton;
    /** Commande d'ajout d'une série. */
    @FXML private Button addSeriesButton;
    /** Commande de modification d'une série. */
    @FXML private Button modifySeriesButton;
    /** Commande de suppression d'une série. */
    @FXML private Button deleteSeriesButton;
    /** Commande d'ajout d'un niveau. */
    @FXML private Button addLevelButton;
    /** Commande de modification d'un niveau. */
    @FXML private Button modifyLevelButton;
    /** Commande de suppression d'un niveau. */
    @FXML private Button deleteLevelButton;
    /** Commande d'ajout de blocs. */
    @FXML private Button addBlockButton;
    /** Commande de modification d'un bloc. */
    @FXML private Button modifyBlockButton;
    /** Commande de suppression du bloc sélectionné. */
    @FXML private Button deleteBlockButton;
    /** Commande de suppression des blocs. */
    @FXML private Button resetBlocksButton;
    /** Commande de verrouillage de la grille. */
    @FXML private Button gridLockButton;
    /** Commande d'importation d'une grille. */
    @FXML private Button importGridButton;
    /** Commande d'exportation d'une grille vide. */
    @FXML private Button exportEmptyGridButton;
    /** Commande de suppression de la grille. */
    @FXML private Button resetGridButton;
    /** État de verrouillage de la grille utilisé par les liaisons des commandes. */
    private final SimpleBooleanProperty gridLocked = new SimpleBooleanProperty();
    /** Empêche l'enregistrement du mode de points pendant son chargement. */
    private boolean loadingPointsMode;

    /** Crée le contrôleur instancié par le chargeur FXML. */
    public GridController() {}

    /** Configure les dépendances et active les actions selon les sélections courantes. */
    @Override
    void configure(MainController main, Database db, Stage stage) {
        super.configure(main, db, stage);
        wrapRows(criteria);
        wrapRows(indicators);
        wrapRows(blockSeries);
        wrapRows(levels);
        wrapRows(blocks);
        pointsMode.getItems().setAll("Par critère", "Par indicateur");
        BooleanBinding noEvaluation = main.evaluationProperty().isNull();
        BooleanBinding noCriterion = criteria.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noIndicator = indicators.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noSeries = blockSeries.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noLevel = levels.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noBlock = blocks.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noGrid = Bindings.isEmpty(criteria.getItems()).and(Bindings.isEmpty(levels.getItems()));
        BooleanBinding gridReadOnly = noEvaluation.or(gridLocked);
        criteria.disableProperty().bind(noEvaluation);
        indicators.disableProperty().bind(noEvaluation.or(noCriterion));
        blockSeries.disableProperty().bind(noEvaluation.or(noIndicator));
        levels.disableProperty().bind(noEvaluation);
        pointsMode.disableProperty().bind(noEvaluation.or(gridLocked).or(noCriterion));
        addCriterionButton.disableProperty().bind(gridReadOnly);
        addLinkedCriterionButton.disableProperty().bind(gridReadOnly.or(noCriterion));
        addLevelButton.disableProperty().bind(gridReadOnly);
        modifyCriterionButton.disableProperty().bind(gridReadOnly.or(noCriterion));
        deleteCriterionButton.disableProperty().bind(gridReadOnly.or(noCriterion));
        addIndicatorButton.disableProperty().bind(gridReadOnly.or(noCriterion));
        modifyIndicatorButton.disableProperty().bind(gridReadOnly.or(noCriterion).or(noIndicator));
        deleteIndicatorButton.disableProperty().bind(gridReadOnly.or(noCriterion).or(noIndicator));
        addSeriesButton.disableProperty().bind(gridReadOnly.or(noIndicator));
        modifySeriesButton.disableProperty().bind(gridReadOnly.or(noSeries));
        deleteSeriesButton.disableProperty().bind(gridReadOnly.or(noSeries));
        modifyLevelButton.disableProperty().bind(gridReadOnly.or(noLevel));
        deleteLevelButton.disableProperty().bind(gridReadOnly.or(noLevel));
        blocks.disableProperty().bind(noEvaluation.or(noSeries));
        addBlockButton.disableProperty().bind(gridReadOnly.or(noSeries));
        modifyBlockButton.disableProperty().bind(gridReadOnly.or(noSeries).or(noBlock));
        deleteBlockButton.disableProperty().bind(gridReadOnly.or(noSeries).or(noBlock));
        resetBlocksButton.disableProperty().bind(gridReadOnly.or(noSeries).or(Bindings.isEmpty(blocks.getItems())));
        gridLockButton.disableProperty().bind(noEvaluation);
        importGridButton.disableProperty().bind(noEvaluation.or(gridLocked));
        exportEmptyGridButton.disableProperty().bind(noEvaluation);
        resetGridButton.disableProperty().bind(noEvaluation.or(gridLocked).or(noGrid));
        gridLockButton.textProperty().bind(Bindings.when(gridLocked)
                .then("Déverrouiller la grille").otherwise("Verrouiller la grille"));
        criteria.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading()) safe(this::loadIndicators);
        });
        indicators.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading()) safe(this::loadSeries);
        });
        blockSeries.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (!main.isLoading()) safe(this::loadBlocks);
        });
        pointsMode.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (!loadingPointsMode && !main.isLoading() && newValue != null) {
                safe(() -> changePointsMode(oldValue, newValue));
            }
        });
    }

    /**
     * Recharge les critères et les niveaux de l'évaluation tout en conservant la sélection.
     * @throws Exception si le chargement des données échoue
     */
    void refreshLists() throws Exception {
        if (main.currentEvaluation() == null) {
            gridLocked.set(false);
            totalPoints.setText("Total des points : 0");
            criteria.getItems().clear();
            indicators.getItems().clear();
            blockSeries.getItems().clear();
            levels.getItems().clear();
            blocks.getItems().clear();
            pointsMode.getSelectionModel().clearSelection();
            return;
        }
        long evaluation = main.evaluationId();
        List<Map<String, Object>> lock = db.query("SELECT locked FROM grille_lock WHERE evaluation_id=?", evaluation);
        gridLocked.set(!lock.isEmpty() && number(lock.get(0), "locked") != 0);
        double total = ((Number) db.query(
                "SELECT COALESCE(SUM(ponderation),0) total FROM critere WHERE evaluation_id=?", evaluation)
                .get(0).get("total")).doubleValue();
        totalPoints.setText("Total des points : " + formatNumber(total));
        setRows(criteria, rows("SELECT c.*,(SELECT COUNT(*) FROM indicateur i "
                        + "WHERE i.critere_id=COALESCE(c.rubrique_id,c.id)) "
                        + "indicator_count FROM critere c WHERE c.evaluation_id=? ORDER BY c.region,c.id",
                row -> (text(row, "region").isBlank() ? "" : text(row, "region") + " — ")
                        + text(row, "nom") + "\nIndicateurs : " + number(row, "indicator_count")
                        + (row.get("rubrique_id") == null ? "" : "\nGrille liée")
                        + "\nPondération : " + formatNumber(row.get("ponderation")), evaluation));
        setRows(levels, rows("SELECT * FROM niveau WHERE evaluation_id=? ORDER BY minimum,id",
                row -> row.get("minimum") == null || row.get("maximum") == null
                        ? text(row, "nom")
                        : text(row, "nom") + " — " + formatNumber(row.get("minimum")) + " – "
                                + formatNumber(row.get("maximum")), evaluation));
        loadIndicators();
    }

    /**
     * Charge les indicateurs du critère sélectionné et le mode de saisie des points.
     * @throws Exception si le chargement des données échoue
     */
    private void loadIndicators() throws Exception {
        Row criterion = criteria.getSelectionModel().getSelectedItem();
        if (criterion == null) {
            indicators.getItems().clear();
            blockSeries.getItems().clear();
            blocks.getItems().clear();
            return;
        }
        boolean indicatorPoints = "INDICATEUR".equals(text(criterion.data(), "mode_points"));
        setRows(indicators, rows("SELECT * FROM indicateur WHERE critere_id=COALESCE(?,?) ORDER BY ordre,id",
                row -> text(row, "texte") + (indicatorPoints && row.get("ponderation") != null
                        ? "\nPoints maximum : " + formatNumber(row.get("ponderation")) : ""),
                rowRubricId(criterion), rowRubricId(criterion)));
        if (indicators.getSelectionModel().getSelectedItem() == null && !indicators.getItems().isEmpty()) {
            indicators.getSelectionModel().selectFirst();
        }
        loadingPointsMode = true;
        try {
            pointsMode.setValue("INDICATEUR".equals(text(criterion.data(), "mode_points"))
                    ? "Par indicateur" : "Par critère");
        } finally {
            loadingPointsMode = false;
        }
        loadSeries();
    }

    /**
     * Charge les séries définies pour l'indicateur sélectionné.
     * @throws Exception si le chargement des données échoue
     */
    private void loadSeries() throws Exception {
        Row indicator = indicators.getSelectionModel().getSelectedItem();
        if (indicator == null) {
            blockSeries.getItems().clear();
            blocks.getItems().clear();
            return;
        }
        setRows(blockSeries, rows("SELECT * FROM serie_bloc WHERE indicateur_id=? ORDER BY ordre,id",
                row -> text(row, "nom"), indicator.id()));
        if (blockSeries.getSelectionModel().getSelectedItem() == null && !blockSeries.getItems().isEmpty()) {
            blockSeries.getSelectionModel().selectFirst();
        }
        loadBlocks();
    }

    /**
     * Charge les blocs de la série sélectionnée et indique leur niveau.
     * @throws Exception si le chargement des données échoue
     */
    void loadBlocks() throws Exception {
        Row series = blockSeries.getSelectionModel().getSelectedItem();
        if (series == null) {
            blocks.getItems().clear();
            return;
        }
        setRows(blocks, rows("SELECT b.*,n.nom niveau,n.minimum FROM bloc b "
                        + "JOIN niveau n ON n.id=b.niveau_id WHERE b.serie_id=? ORDER BY n.minimum,n.id,b.id",
                row -> text(row, "niveau") + " — " + text(row, "texte"), series.id()));
    }

    /** Ouvre le formulaire de création d'un critère. */
    @FXML private void addCriterion() { safe(() -> editCriterion(false)); }
    /** Crée une occurrence de critère qui réutilise la grille sélectionnée. */
    @FXML private void addLinkedCriterion() { safe(this::createLinkedCriterion); }
    /** Ouvre le formulaire de modification du critère sélectionné. */
    @FXML private void modifyCriterion() { safe(() -> editCriterion(true)); }
    /** Supprime le critère sélectionné et ses données liées après confirmation. */
    @FXML private void deleteCriterion() { safe(this::removeCriterion); }
    /** Ouvre le formulaire de création d'un indicateur. */
    @FXML private void addIndicator() { safe(() -> editIndicator(false)); }
    /** Ouvre le formulaire de modification de l'indicateur sélectionné. */
    @FXML private void modifyIndicator() { safe(() -> editIndicator(true)); }
    /** Supprime l'indicateur sélectionné, ses séries et leurs blocs. */
    @FXML private void deleteIndicator() { safe(this::removeIndicator); }
    /** Crée une série de blocs pour l'indicateur sélectionné. */
    @FXML private void addSeries() { safe(() -> editSeries(false)); }
    /** Modifie le nom de la série sélectionnée. */
    @FXML private void modifySeries() { safe(() -> editSeries(true)); }
    /** Supprime la série sélectionnée et ses blocs. */
    @FXML private void deleteSeries() { safe(this::removeSeries); }
    /** Ouvre le formulaire de création d'un niveau. */
    @FXML private void addLevel() { safe(() -> editLevel(false)); }
    /** Ouvre le formulaire de modification du niveau sélectionné. */
    @FXML private void modifyLevel() { safe(() -> editLevel(true)); }
    /** Supprime le niveau sélectionné et ses blocs liés après confirmation. */
    @FXML private void deleteLevel() { safe(this::removeLevel); }
    /** Ouvre un formulaire unique pour saisir les descriptions de tous les niveaux de la série. */
    @FXML private void addBlock() { safe(this::editBlocks); }
    /** Ouvre le formulaire de modification du bloc sélectionné. */
    @FXML private void modifyBlock() { safe(this::editBlock); }
    /** Supprime le bloc sélectionné dans sa série et son niveau. */
    @FXML private void deleteBlock() { safe(this::removeBlock); }
    /** Supprime tous les blocs de la série sélectionnée après confirmation. */
    @FXML private void resetBlocks() { safe(this::deleteBlocks); }
    /** Verrouille ou déverrouille les modifications de la grille de l'évaluation courante. */
    @FXML private void toggleGridLock() { safe(this::toggleLock); }
    /** Importe une grille DOCX après validation et confirmation du remplacement si nécessaire. */
    @FXML private void importGrid() { safe(this::chooseAndImportGrid); }
    /** Exporte un modèle DOCX sans sélections ni notes propres à une copie. */
    @FXML private void exportEmptyGrid() { safe(this::chooseAndExportEmptyGrid); }
    /** Supprime la grille et ses données de correction après confirmation. */
    @FXML private void resetGrid() { safe(this::clearGrid); }

    /**
     * Confirme puis supprime les critères, niveaux et corrections de l'évaluation courante.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void clearGrid() throws Exception {
        long evaluation = main.evaluationId();
        if (gridLocked.get()) {
            throw new IllegalStateException("Déverrouillez la grille avant de la réinitialiser.");
        }
        if (!confirm("Réinitialiser la grille",
                "Tous les critères, niveaux, blocs, commentaires, sélections et notes associées seront supprimés. "
                        + "Les déductions resteront intactes. Continuer ?")) {
            return;
        }
        new GridDocxImporter().resetGrid(db, evaluation);
        main.refreshAll();
        info("Grille réinitialisée.");
    }

    /**
     * Configure les intervalles des niveaux puis remplace la grille de l'évaluation courante.
     * @throws Exception si la lecture ou l'importation de la grille échoue
     */
    private void chooseAndImportGrid() throws Exception {
        long evaluation = main.evaluationId();
        if (gridLocked.get()) {
            throw new IllegalStateException("Déverrouillez la grille avant d'en importer une autre.");
        }
        GridDocxImporter importer = new GridDocxImporter();
        Optional<GridDocxImporter.Grid> selection = new GridImportDialog(stage, importer).showAndWait();
        if (selection.isEmpty()) return;
        GridDocxImporter.Grid imported = selection.get();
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

    /**
     * Choisit la destination et écrit un modèle vierge au format DOCX des grilles.
     * @throws Exception si la lecture de la grille ou l'écriture du document échoue
     */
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
        infoExport("Grille vide exportée", result.toAbsolutePath().getParent(), result.getFileName());
    }

    /**
     * Crée un sélecteur de fichiers limité aux documents DOCX.
     * @param title titre du sélecteur
     * @return sélecteur configuré pour les documents DOCX
     */
    private static FileChooser docxChooser(String title) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Document Word (*.docx)", "*.docx"));
        return chooser;
    }

    /**
     * Ajoute l'extension DOCX lorsque le sélecteur de fichiers ne l'a pas fournie.
     * @param path chemin choisi
     * @return chemin muni de l'extension DOCX
     */
    private static Path withDocxExtension(Path path) {
        String filename = path.getFileName().toString();
        return filename.toLowerCase(Locale.ROOT).endsWith(".docx")
                ? path : path.resolveSibling(filename + ".docx");
    }

    /**
     * Crée ou modifie un critère et sélectionne le nouveau critère après son enregistrement.
     * @param edit indique si un élément existant est modifié plutôt que créé
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void editCriterion(boolean edit) throws Exception {
        long evaluation = main.evaluationId();
        Row selected = criteria.getSelectionModel().getSelectedItem();
        if (edit) id(selected, "Sélectionnez un critère.");
        Map<String, Object> existing = edit ? selected.data() : Map.of();
        long rubricId = edit ? rowRubricId(selected) : 0;
        String oldIndicator = edit ? db.query(
                "SELECT texte FROM indicateur WHERE critere_id=? ORDER BY ordre,id LIMIT 1", rubricId)
                .stream().findFirst().map(row -> text(row, "texte")).orElse(text(existing, "indicateur")) : "";
        Optional<List<String>> fields = form(edit ? "Modifier le critère" : "Ajouter un critère",
                new String[]{"Région (facultative)", "Critère d'évaluation", "Indicateur", "Pondération"},
                values -> notBlank(values.get(1)) && notBlank(values.get(2)) && validDecimal(values.get(3), true),
                "Le critère et l'indicateur sont obligatoires ; la pondération doit être un nombre positif ou nul.",
                text(existing, "region"), text(existing, "nom"), oldIndicator,
                edit ? text(existing, "ponderation") : "0");
        if (fields.isEmpty()) return;

        List<String> values = fields.get();
        String region = values.get(0).trim();
        String name = required(values.get(1), "Le critère");
        String indicator = String.join("\n", values.get(2).lines()
                .map(String::trim).filter(GridController::notBlank).toList());
        double weight = decimal(values.get(3), true);
        double oldWeight = edit ? ((Number) existing.get("ponderation")).doubleValue() : 0;
        if (edit && "INDICATEUR".equals(text(existing, "mode_points"))) {
            double indicatorWeight = ((Number) db.query(
                    "SELECT COALESCE(SUM(ponderation),0) total FROM indicateur WHERE critere_id=?",
                    rubricId).get(0).get("total")).doubleValue();
            double previousLimit = oldWeight > 0 ? oldWeight : weight;
            if (indicatorWeight > previousLimit) {
                throw new IllegalArgumentException("La pondération totale des indicateurs ne peut pas dépasser "
                        + "celle du critère.");
            }
        }
        long criterionId;
        if (edit) {
            if (!region.equals(text(existing, "region"))
                    && !db.query("SELECT n.copie_id FROM note n JOIN copie cp ON cp.id=n.copie_id WHERE cp.evaluation_id=?", evaluation).isEmpty()) {
                throw new IllegalArgumentException("La région ne peut pas être modifiée après la saisie de points pour cette évaluation.");
            }
            transaction(() -> {
                rescaleCriterionPoints(rubricId, oldWeight, weight, text(existing, "mode_points"));
                db.execute("UPDATE critere SET region=?,nom=? WHERE id=?", region, name, selected.id());
                db.execute("UPDATE critere SET indicateur=?,ponderation=? "
                            + "WHERE COALESCE(rubrique_id,id)=?",
                    indicator, weight, rubricId);
                db.execute("UPDATE indicateur SET texte=? WHERE id=(SELECT id FROM indicateur "
                            + "WHERE critere_id=? ORDER BY ordre,id LIMIT 1)",
                    indicator, rubricId);
            });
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

    /**
     * Crée un critère distinct qui réutilise la pondération et les définitions de la grille sélectionnée.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void createLinkedCriterion() throws Exception {
        Row selected = criteria.getSelectionModel().getSelectedItem();
        id(selected, "Sélectionnez le critère dont la grille sera réutilisée.");
        long evaluation = main.evaluationId();
        Optional<List<String>> fields = form("Ajouter un critère lié",
                new String[]{"Région (facultative)", "Critère d'évaluation"},
                values -> notBlank(values.get(1)), "Le critère est obligatoire.", "", "");
        if (fields.isEmpty()) return;
        long rubricId = rowRubricId(selected);
        long criterionId = db.insert("INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation,"
                        + "mode_points,rubrique_id) SELECT evaluation_id,?,?,indicateur,ponderation,"
                        + "mode_points,? FROM critere WHERE id=? AND evaluation_id=?",
                fields.get().get(0).trim(), required(fields.get().get(1), "Le critère"),
                rubricId, selected.id(), evaluation);
        main.refreshAll();
        selectRow(criteria, criterionId);
    }

    /**
     * Retourne le critère qui porte les définitions communes d'une grille.
     * @param criterion critère sélectionné
     * @return identifiant du critère portant les définitions partagées
     */
    private static long rowRubricId(Row criterion) {
        Object linkedId = criterion.data().get("rubrique_id");
        return linkedId instanceof Number number ? number.longValue() : criterion.id();
    }

    /**
     * Crée ou modifie un indicateur du critère sélectionné.
     * @param edit indique si un élément existant est modifié plutôt que créé
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void editIndicator(boolean edit) throws Exception {
        Row criterion = criteria.getSelectionModel().getSelectedItem();
        id(criterion, "Sélectionnez un critère.");
        long rubricId = rowRubricId(criterion);
        Row selected = indicators.getSelectionModel().getSelectedItem();
        if (edit) id(selected, "Sélectionnez un indicateur.");
        boolean indicatorPoints = "INDICATEUR".equals(text(criterion.data(), "mode_points"));
        double otherPoints = indicatorPoints ? ((Number) db.query(
                edit ? "SELECT COALESCE(SUM(ponderation),0) total FROM indicateur WHERE critere_id=? AND id<>?"
                        : "SELECT COALESCE(SUM(ponderation),0) total FROM indicateur WHERE critere_id=?",
                edit ? new Object[]{rubricId, selected.id()} : new Object[]{rubricId})
                .get(0).get("total")).doubleValue() : 0;
        BigDecimal criterionWeight = new BigDecimal(criterion.data().get("ponderation").toString());
        String oldPoints = edit && selected.data().get("ponderation") != null
                ? selected.data().get("ponderation").toString() : "";
        String[] labels = indicatorPoints
                ? new String[]{"Texte de l'indicateur", "Points maximum"}
                : new String[]{"Texte de l'indicateur"};
        String[] initialValues = indicatorPoints
                ? new String[]{edit ? text(selected.data(), "texte") : "", oldPoints}
                : new String[]{edit ? text(selected.data(), "texte") : ""};
        Optional<List<String>> fields = form(edit ? "Modifier l'indicateur" : "Ajouter un indicateur",
                labels, values -> {
                    if (!notBlank(values.get(0))) return false;
                    if (!indicatorPoints || values.get(1).isBlank()) return true;
                    return validDecimal(values.get(1), true)
                            && BigDecimal.valueOf(otherPoints)
                                    .add(BigDecimal.valueOf(decimal(values.get(1), true)))
                                    .compareTo(criterionWeight) <= 0;
                }, indicatorPoints
                        ? "Le texte est obligatoire. Les points maximum doivent être positifs ou nuls et leur somme "
                                + "ne peut pas dépasser la pondération du critère."
                        : "Le texte de l'indicateur est obligatoire.",
                initialValues);
        if (fields.isEmpty()) return;
        String indicatorText = required(fields.get().get(0), "Le texte");
        Double points = indicatorPoints && !fields.get().get(1).isBlank()
                ? decimal(fields.get().get(1), true) : null;
        long indicatorId;
        if (edit) {
            Double oldWeight = selected.data().get("ponderation") instanceof Number number
                    ? number.doubleValue() : null;
            transaction(() -> {
                if (indicatorPoints) {
                    rescaleIndicatorPoints(rubricId, selected.id(), oldWeight, points);
                    db.execute("UPDATE indicateur SET texte=?,ponderation=? WHERE id=? AND critere_id=?",
                            indicatorText, points, selected.id(), rubricId);
                } else {
                    db.execute("UPDATE indicateur SET texte=? WHERE id=? AND critere_id=?",
                            indicatorText, selected.id(), rubricId);
                }
                db.execute("UPDATE critere SET indicateur=? WHERE COALESCE(rubrique_id,id)=? AND EXISTS "
                                + "(SELECT 1 FROM indicateur WHERE id=? AND ordre=(SELECT MIN(ordre) "
                                + "FROM indicateur WHERE critere_id=?))",
                        indicatorText, rubricId, selected.id(), rubricId);
            });
            indicatorId = selected.id();
        } else {
            long order = db.query("SELECT COALESCE(MAX(ordre),0)+1 ordre FROM indicateur WHERE critere_id=?",
                    rubricId).stream().mapToLong(row -> number(row, "ordre")).findFirst().orElse(1);
            indicatorId = db.insert(
                    "INSERT INTO indicateur(critere_id,texte,ordre,ponderation) VALUES(?,?,?,?)",
                    rubricId, indicatorText, order, points);
        }
        main.refreshAll();
        selectRow(indicators, indicatorId);
    }

    /**
     * Préserve le ratio des notes lorsque la pondération du critère change.
     * @param rubricId identifiant du critère portant les définitions partagées
     * @param oldWeight pondération précédente
     * @param newWeight nouvelle pondération
     * @param pointsMode mode de saisie des points du critère
     * @throws Exception si la mise à jour des notes échoue
     */
    private void rescaleCriterionPoints(long rubricId, double oldWeight, double newWeight,
                                        String pointsMode) throws Exception {
        if (oldWeight <= 0 || Double.compare(oldWeight, newWeight) == 0) return;
        double ratio = BigDecimal.valueOf(newWeight)
                .divide(BigDecimal.valueOf(oldWeight), MathContext.DECIMAL128).doubleValue();
        if ("INDICATEUR".equals(pointsMode)) {
            db.execute("UPDATE note SET points=points * ? WHERE cible IN "
                            + "(SELECT 'I:'||c.id||':'||i.id FROM critere c "
                            + "JOIN indicateur i ON i.critere_id=? "
                            + "WHERE COALESCE(c.rubrique_id,c.id)=? "
                            + "AND i.ponderation IS NOT NULL AND i.ponderation<>0)",
                    ratio, rubricId, rubricId);
            db.execute("UPDATE indicateur SET ponderation=ponderation * ? "
                            + "WHERE critere_id=? AND ponderation IS NOT NULL AND ponderation<>0",
                    ratio, rubricId);
        } else {
            db.execute("UPDATE note SET points=points * ? WHERE cible IN "
                            + "(SELECT 'C:'||id FROM critere WHERE COALESCE(rubrique_id,id)=?)",
                    ratio, rubricId);
        }
    }

    /**
     * Préserve le ratio des notes de chaque occurrence liée lorsque le maximum d'un indicateur change.
     * @param rubricId identifiant du critère portant les définitions partagées
     * @param indicatorId identifiant de l'indicateur
     * @param oldWeight pondération précédente
     * @param newWeight nouvelle pondération
     * @throws Exception si la mise à jour des notes échoue
     */
    private void rescaleIndicatorPoints(long rubricId, long indicatorId,
                                        Double oldWeight, Double newWeight) throws Exception {
        if (oldWeight == null || newWeight == null || oldWeight <= 0
                || Double.compare(oldWeight, newWeight) == 0) {
            return;
        }
        double ratio = BigDecimal.valueOf(newWeight)
                .divide(BigDecimal.valueOf(oldWeight), MathContext.DECIMAL128).doubleValue();
        db.execute("UPDATE note SET points=points * ? WHERE cible IN "
                        + "(SELECT 'I:'||c.id||':'||? FROM critere c "
                        + "WHERE COALESCE(c.rubrique_id,c.id)=?)",
                ratio, indicatorId, rubricId);
    }

    /**
     * Modifie le nom d'une série ou en crée une nouvelle pour l'indicateur sélectionné.
     * @param edit indique si un élément existant est modifié plutôt que créé
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void editSeries(boolean edit) throws Exception {
        Row indicator = indicators.getSelectionModel().getSelectedItem();
        id(indicator, "Sélectionnez un indicateur.");
        Row selected = blockSeries.getSelectionModel().getSelectedItem();
        if (edit) id(selected, "Sélectionnez une série.");
        Optional<List<String>> fields = form(edit ? "Modifier la série de blocs" : "Ajouter une série de blocs",
                new String[]{"Nom de la série"}, values -> notBlank(values.get(0)),
                "Le nom de la série est obligatoire.", edit ? text(selected.data(), "nom") : "");
        if (fields.isEmpty()) return;
        String name = required(fields.get().get(0), "Le nom");
        long seriesId;
        if (edit) {
            db.execute("UPDATE serie_bloc SET nom=? WHERE id=? AND indicateur_id=?",
                    name, selected.id(), indicator.id());
            seriesId = selected.id();
        } else {
            long order = db.query("SELECT COALESCE(MAX(ordre),0)+1 ordre FROM serie_bloc WHERE indicateur_id=?",
                    indicator.id()).stream().mapToLong(row -> number(row, "ordre")).findFirst().orElse(1);
            seriesId = db.insert("INSERT INTO serie_bloc(indicateur_id,nom,ordre) VALUES(?,?,?)",
                    indicator.id(), name, order);
        }
        main.refreshAll();
        selectRow(blockSeries, seriesId);
    }

    /**
     * Empêche de basculer le mode de points après toute saisie associée au critère.
     * @param oldValue mode de points précédent
     * @param newValue nouveau mode demandé
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void changePointsMode(String oldValue, String newValue) throws Exception {
        Row criterion = criteria.getSelectionModel().getSelectedItem();
        if (criterion == null) return;
        long evaluation = main.evaluationId();
        long rubricId = rowRubricId(criterion);
        boolean hasPoints = !db.query("SELECT 1 FROM note n JOIN copie cp ON cp.id=n.copie_id "
                        + "WHERE cp.evaluation_id=? AND (n.cible IN "
                        + "(SELECT 'C:'||id FROM critere WHERE COALESCE(rubrique_id,id)=?) "
                        + "OR n.cible IN (SELECT 'I:'||c.id||':'||i.id FROM critere c "
                        + "JOIN indicateur i ON i.critere_id=? "
                        + "WHERE COALESCE(c.rubrique_id,c.id)=?)) LIMIT 1",
                evaluation, rubricId, rubricId, rubricId).isEmpty();
        if (hasPoints) {
            loadingPointsMode = true;
            try {
                pointsMode.setValue(oldValue);
            } finally {
                loadingPointsMode = false;
            }
            info("Le mode de saisie ne peut pas être modifié après la saisie de points pour ce critère.");
            return;
        }
        db.execute("UPDATE critere SET mode_points=? WHERE COALESCE(rubrique_id,id)=?",
                "Par indicateur".equals(newValue) ? "INDICATEUR" : "CRITERE", rubricId);
        if ("Par indicateur".equals(newValue)
                && number(db.query("SELECT COUNT(*) count FROM indicateur WHERE critere_id=?",
                        rubricId).get(0), "count") == 1) {
            db.execute("UPDATE indicateur SET ponderation=? WHERE critere_id=? AND ponderation IS NULL",
                    criterion.data().get("ponderation"), rubricId);
        }
        main.refreshAll();
    }

    /**
     * Supprime une série de blocs, ses blocs et les sélections correspondantes.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void removeSeries() throws Exception {
        Row selected = blockSeries.getSelectionModel().getSelectedItem();
        long series = id(selected, "Sélectionnez une série.");
        Row indicator = indicators.getSelectionModel().getSelectedItem();
        if (number(db.query("SELECT COUNT(*) count FROM serie_bloc WHERE indicateur_id=?",
                indicator.id()).get(0), "count") <= 1) {
            throw new IllegalArgumentException("Un indicateur doit conserver au moins une série de blocs.");
        }
        if (!confirm("Supprimer la série",
                "La série « " + text(selected.data(), "nom") + " », ses blocs et leurs sélections seront supprimés. Continuer ?")) {
            return;
        }
        transaction(() -> {
            deleteBlocksAndDependents("SELECT id FROM bloc WHERE serie_id=?", series);
            db.execute("DELETE FROM serie_bloc WHERE id=? AND indicateur_id=?", series, indicator.id());
        });
        main.refreshAll();
    }

    /**
     * Supprime un indicateur et ses séries sans retirer les commentaires du critère.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void removeIndicator() throws Exception {
        Row selected = indicators.getSelectionModel().getSelectedItem();
        long indicator = id(selected, "Sélectionnez un indicateur.");
        Row criterion = criteria.getSelectionModel().getSelectedItem();
        long rubricId = rowRubricId(criterion);
        if (number(db.query("SELECT COUNT(*) count FROM indicateur WHERE critere_id=?",
                rubricId).get(0), "count") <= 1) {
            throw new IllegalArgumentException("Un critère doit conserver au moins un indicateur.");
        }
        if (!confirm("Supprimer l'indicateur",
                "L'indicateur « " + text(selected.data(), "texte")
                        + " », ses séries, blocs et sélections seront supprimés. Continuer ?")) {
            return;
        }
        transaction(() -> {
            db.execute("DELETE FROM note WHERE cible IN (SELECT 'I:'||c.id||':'||? "
                            + "FROM critere c WHERE COALESCE(c.rubrique_id,c.id)=?) "
                            + "AND copie_id IN (SELECT id FROM copie WHERE evaluation_id=?)",
                    indicator, rubricId, main.evaluationId());
            for (Map<String, Object> series : db.query(
                    "SELECT id FROM serie_bloc WHERE indicateur_id=?", indicator)) {
                long seriesId = number(series, "id");
                deleteBlocksAndDependents("SELECT id FROM bloc WHERE serie_id=?", seriesId);
            }
            db.execute("DELETE FROM serie_bloc WHERE indicateur_id=?", indicator);
            db.execute("UPDATE commentaire SET indicateur_id=NULL WHERE indicateur_id=?", indicator);
            db.execute("DELETE FROM indicateur WHERE id=? AND critere_id=?", indicator, rubricId);
            String first = db.query("SELECT texte FROM indicateur WHERE critere_id=? ORDER BY ordre,id LIMIT 1",
                    rubricId).stream().findFirst().map(row -> text(row, "texte")).orElse("");
            db.execute("UPDATE critere SET indicateur=? WHERE COALESCE(rubrique_id,id)=?", first, rubricId);
        });
        main.refreshAll();
    }

    /**
     * Sélectionne une ligne rechargée à partir de son identifiant, si elle existe encore.
     * @param list liste dont la sélection doit être mise à jour
     * @param id identifiant de la ligne à sélectionner
     */
    private static void selectRow(ListView<Row> list, long id) {
        list.getItems().stream().filter(row -> row.id() == id).findFirst()
                .ifPresent(list.getSelectionModel()::select);
    }

    /**
     * Crée ou modifie un niveau avec une plage facultative.
     * @param edit indique si un élément existant est modifié plutôt que créé
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void editLevel(boolean edit) throws Exception {
        long evaluation = main.evaluationId();
        Row selected = levels.getSelectionModel().getSelectedItem();
        if (edit) id(selected, "Sélectionnez un niveau.");
        Map<String, Object> existing = edit ? selected.data() : Map.of();
        Optional<List<String>> fields = form(edit ? "Modifier le niveau" : "Ajouter un niveau",
                new String[]{"Nom", "Minimum inclus (facultatif)", "Maximum inclus (facultatif)"},
                values -> validLevel(values, edit ? selected : null),
                "Saisissez un nom et laissez les deux bornes vides, ou fournissez une plage numérique valide "
                        + "sans chevauchement.",
                text(existing, "nom"), text(existing, "minimum"), text(existing, "maximum"));
        if (fields.isEmpty()) return;

        List<String> values = fields.get();
        db.saveLevel(evaluation, edit ? selected.id() : null, required(values.get(0), "Le nom"),
                values.get(1).isBlank() ? null : decimal(values.get(1), false),
                values.get(2).isBlank() ? null : decimal(values.get(2), false));
        main.refreshAll();
    }

    /**
     * Vérifie les bornes inclusives et leur absence de chevauchement avec les autres niveaux.
     * @param values nom, minimum et maximum saisis
     * @param editedLevel niveau en cours de modification, ou {@code null} pour une création
     * @return {@code true} si les champs et les bornes sont valides
     */
    private boolean validLevel(List<String> values, Row editedLevel) {
        if (!notBlank(values.get(0))) {
            return false;
        }
        boolean minimumBlank = values.get(1).isBlank();
        boolean maximumBlank = values.get(2).isBlank();
        if (minimumBlank != maximumBlank) return false;
        if (minimumBlank) return true;
        if (!validDecimal(values.get(1), false) || !validDecimal(values.get(2), false)) return false;
        double minimum = decimal(values.get(1), false);
        double maximum = decimal(values.get(2), false);
        if (minimum > maximum) return false;
        return levels.getItems().stream()
                .filter(level -> editedLevel == null || level.id() != editedLevel.id())
                .noneMatch(level -> {
                    Object otherMinimum = level.data().get("minimum");
                    Object otherMaximum = level.data().get("maximum");
                    return otherMinimum instanceof Number min && otherMaximum instanceof Number max
                            && min.doubleValue() <= maximum && max.doubleValue() >= minimum;
                });
    }

    /**
     * Ajoute les blocs saisis, avec un bloc par ligne dans le champ de chaque niveau.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void editBlocks() throws Exception {
        Row selectedCriterion = criteria.getSelectionModel().getSelectedItem();
        id(selectedCriterion, "Sélectionnez un critère.");
        long criterion = rowRubricId(selectedCriterion);
        long series = id(blockSeries.getSelectionModel().getSelectedItem(), "Sélectionnez une série.");
        List<Row> selectedLevels = levels.getItems();
        if (selectedLevels.isEmpty()) {
            info("Ajoutez d'abord un niveau.");
            return;
        }
        List<String> labels = selectedLevels.stream()
                .map(level -> "Texte descriptif — " + level.label()).toList();
        Optional<List<String>> fields = form("Ajouter les blocs de la série", labels.toArray(String[]::new),
                values -> values.stream().anyMatch(GridController::notBlank),
                "Entrez un bloc par ligne ; les lignes vides seront ignorées.");
        if (fields.isEmpty()) return;

        db.beginTransaction();
        try {
            for (int index = 0; index < selectedLevels.size(); index++) {
                Row level = selectedLevels.get(index);
                for (String description : fields.get().get(index).lines()
                        .map(String::trim).filter(GridController::notBlank).toList()) {
                    db.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                            criterion, series, level.id(), description);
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

    /**
     * Modifie le bloc sélectionné sans dépendre de la sélection du niveau.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void editBlock() throws Exception {
        Row selected = blocks.getSelectionModel().getSelectedItem();
        id(selected, "Sélectionnez un bloc.");
        Optional<List<String>> fields = form("Modifier le bloc",
                new String[]{"Texte descriptif"}, values -> notBlank(values.get(0)),
                "Le texte descriptif est obligatoire.", text(selected.data(), "texte"));
        if (fields.isEmpty()) return;

        String description = required(fields.get().get(0), "Le texte");
        long series = id(blockSeries.getSelectionModel().getSelectedItem(), "Sélectionnez une série.");
        db.execute("UPDATE bloc SET texte=? WHERE id=? AND serie_id=?", description, selected.id(), series);
        loadBlocks();
        main.refreshGrading();
    }

    /**
     * Supprime uniquement le bloc sélectionné et les choix de copies qui le référencent.
     * @throws Exception si la suppression ou le rechargement des vues échoue
     */
    private void removeBlock() throws Exception {
        Row selected = blocks.getSelectionModel().getSelectedItem();
        long block = id(selected, "Sélectionnez un bloc.");
        long series = id(blockSeries.getSelectionModel().getSelectedItem(), "Sélectionnez une série.");
        if (db.query("SELECT id FROM bloc WHERE id=? AND serie_id=?", block, series).isEmpty()) {
            throw new IllegalArgumentException("Le bloc sélectionné ne correspond pas à la série courante.");
        }
        if (!confirm("Supprimer le bloc",
                "Le bloc « " + text(selected.data(), "texte") + " » du niveau « "
                        + text(selected.data(), "niveau") + " » et ses sélections seront supprimés. "
                        + "Les autres blocs de ce niveau seront conservés. Continuer ?")) {
            return;
        }

        transaction(() -> deleteBlocksAndDependents(
                "SELECT id FROM bloc WHERE id=? AND serie_id=?", block, series));
        loadBlocks();
        main.refreshGrading();
        main.refreshSummary();
    }

    /**
     * Supprime les blocs et les données de correction qui leur sont rattachées.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void deleteBlocks() throws Exception {
        long series = id(blockSeries.getSelectionModel().getSelectedItem(), "Sélectionnez une série.");
        if (db.query("SELECT id FROM bloc WHERE serie_id=?", series).isEmpty()) return;
        if (!confirm("Réinitialiser les blocs",
                "Tous les blocs de cette série et leurs sélections seront supprimés. Les commentaires du critère seront conservés. Continuer ?")) {
            return;
        }

        transaction(() -> deleteBlocksAndDependents("SELECT id FROM bloc WHERE serie_id=?", series));
        loadBlocks();
        main.refreshGrading();
        main.refreshSummary();
    }

    /**
     * Supprime le critère sélectionné et les données de correction qui lui sont rattachées.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void removeCriterion() throws Exception {
        Row selected = criteria.getSelectionModel().getSelectedItem();
        long criterion = id(selected, "Sélectionnez un critère.");
        long rubricId = rowRubricId(selected);
        long evaluation = main.evaluationId();
        String region = text(selected.data(), "region");
        if (!confirm("Supprimer le critère",
                "Les notes, commentaires et sélections propres à ce critère seront supprimés. "
                        + (criterion == rubricId
                                ? "La grille partagée sera conservée si d'autres critères liés existent."
                                : "La grille partagée sera conservée.")
                        + " Continuer ?")) {
            return;
        }

        transaction(() -> {
            db.execute("DELETE FROM choix WHERE critere_id=?", criterion);
            db.execute("DELETE FROM commentaire_choisi WHERE critere_id=?", criterion);
            db.execute("DELETE FROM note WHERE cible=? AND copie_id IN "
                    + "(SELECT id FROM copie WHERE evaluation_id=?)", "C:" + criterion, evaluation);
            db.execute("DELETE FROM note WHERE cible LIKE ? AND copie_id IN "
                    + "(SELECT id FROM copie WHERE evaluation_id=?)", "I:" + criterion + ":%", evaluation);
            long linkedCriteria = number(db.query(
                    "SELECT COUNT(*) count FROM critere WHERE rubrique_id=?", rubricId).get(0), "count");
            if (criterion == rubricId && linkedCriteria > 0) {
                long newRoot = number(db.query("SELECT id FROM critere WHERE rubrique_id=? ORDER BY id LIMIT 1",
                        rubricId).get(0), "id");
                db.execute("UPDATE indicateur SET critere_id=? WHERE critere_id=?", newRoot, rubricId);
                db.execute("UPDATE bloc SET critere_id=? WHERE critere_id=?", newRoot, rubricId);
                db.execute("UPDATE commentaire SET critere_id=? WHERE critere_id=?", newRoot, rubricId);
                db.execute("UPDATE critere SET rubrique_id=NULL WHERE id=?", newRoot);
                db.execute("UPDATE critere SET rubrique_id=? WHERE rubrique_id=? AND id<>?",
                        newRoot, rubricId, criterion);
            } else if (linkedCriteria == 0) {
                deleteBlocksAndDependents("SELECT id FROM bloc WHERE critere_id=?", rubricId);
                db.execute("DELETE FROM commentaire WHERE critere_id=?", rubricId);
                db.execute("DELETE FROM serie_bloc WHERE indicateur_id IN "
                        + "(SELECT id FROM indicateur WHERE critere_id=?)", rubricId);
                db.execute("DELETE FROM indicateur WHERE critere_id=?", rubricId);
            }
            db.execute("DELETE FROM critere WHERE id=? AND evaluation_id=?", criterion, evaluation);
            if (!region.isBlank() && db.query(
                    "SELECT id FROM critere WHERE evaluation_id=? AND region=?", evaluation, region).isEmpty()) {
                db.execute("DELETE FROM note WHERE cible=? AND copie_id IN "
                        + "(SELECT id FROM copie WHERE evaluation_id=?)", "R:" + region, evaluation);
            }
        });
        main.refreshAll();
    }

    /**
     * Supprime le niveau sélectionné avec ses blocs et les données associées.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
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

    /**
     * Met à jour et applique le verrouillage persistant de l'évaluation courante.
     * @throws Exception si la modification ou le rechargement des données échoue
     */
    private void toggleLock() throws Exception {
        long evaluation = main.evaluationId();
        boolean locked = !gridLocked.get();
        db.execute("INSERT INTO grille_lock(evaluation_id,locked) VALUES(?,?) "
                        + "ON CONFLICT(evaluation_id) DO UPDATE SET locked=excluded.locked",
                evaluation, locked ? 1 : 0);
        gridLocked.set(locked);
    }

    /**
     * Supprime les blocs identifiés et les choix associés, sans modifier les commentaires du critère.
     * @param blockIdsQuery requête SQL sélectionnant les identifiants des blocs
     * @param args paramètres de la requête SQL
     * @throws Exception si la suppression des blocs ou des choix échoue
     */
    private void deleteBlocksAndDependents(String blockIdsQuery, Object... args) throws Exception {
        String blockIds = "(" + blockIdsQuery + ")";
        db.execute("DELETE FROM choix WHERE bloc_id IN " + blockIds, args);
        db.execute("DELETE FROM bloc WHERE id IN " + blockIds, args);
    }

    /**
     * Encapsule une modification de grille dans une transaction avec annulation sur erreur.
     * @param action modification à exécuter dans la transaction
     * @throws Exception si l'action ou une opération de transaction échoue
     */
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
