package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.Database;
import ca.gestioncorrection.service.CopyFileService;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Coordonne la sélection session-cours-évaluation et synchronise les trois onglets.
 *
 * @author AI
 */
public class MainController extends ViewSupport {
    /**
     * Représente un bloc ou un commentaire à rechercher dans les copies de l'évaluation.
     * @param type type d'élément affiché
     * @param id identifiant du bloc ou du commentaire
     * @param criterionId identifiant du critère
     * @param criterion nom du critère
     * @param level libellé du niveau de performance
     * @param text texte du bloc ou du commentaire
     */
    private record AssignedItem(String type, long id, long criterionId, String criterion, String level, String text) {
        /**
         * Retourne le libellé complet de l'élément, notamment pour la recherche textuelle.
         * @return libellé contenant le type, le critère, le niveau éventuel et le texte
         */
        private String label() {
            return type + " — " + criterion + (level.isBlank() ? "" : " / " + level) + " : " + text;
        }

        /** Retourne le libellé complet affiché dans le sélecteur. */
        @Override
        public String toString() {
            return label();
        }
    }

    /** Sélecteur de session. */
    @FXML private ComboBox<Row> sessions;
    /** Sélecteur de cours. */
    @FXML private ComboBox<Row> courses;
    /** Sélecteur d'évaluation. */
    @FXML private ComboBox<Row> evaluations;
    /** Indicateur d'état de l'application. */
    @FXML private Label status;
    /** Barre des menus principaux. */
    @FXML private MenuBar mainMenuBar;
    /** Menu des opérations sur les copies. */
    @FXML private Menu copiesMenu;
    /** Commande d'ajout d'une session. */
    @FXML private MenuItem addSessionButton;
    /** Commande d'ajout d'un cours. */
    @FXML private MenuItem addCourseButton;
    /** Commande d'ajout d'une évaluation. */
    @FXML private MenuItem addEvaluationButton;
    /** Commande de modification de la session. */
    @FXML private MenuItem editSessionButton;
    /** Commande de modification du cours. */
    @FXML private MenuItem editCourseButton;
    /** Commande de modification de l'évaluation. */
    @FXML private MenuItem editEvaluationButton;
    /** Commande de configuration des dossiers. */
    @FXML private MenuItem editPathsButton;
    /** Commande de recherche des copies associées à un élément de grille. */
    @FXML private MenuItem assignedCopiesButton;
    /** Contrôleur de l'onglet de grille. */
    @FXML private GridController gridViewController;
    /** Contrôleur de l'onglet des copies. */
    @FXML private CopiesController copiesViewController;
    /** Contrôleur de l'onglet de correction. */
    @FXML private GradingController gradingViewController;
    /** Contrôleur de l'onglet de synthèse. */
    @FXML private SummaryController summaryViewController;
    /** Contrôleur de l'onglet de statistiques. */
    @FXML private StatisticsController statisticsViewController;
    /** Onglets principaux et onglet de correction utilisé par l'ouverture directe d'une copie. */
    @FXML private TabPane mainTabs;
    /** Onglet de correction. */
    @FXML private Tab gradingTab;
    /** Onglet des statistiques. */
    @FXML private Tab statisticsTab;

    /** Suspend les réactions aux sélections transitoires pendant le chargement. */
    private boolean loading;

    /** Crée le contrôleur instancié par le chargeur FXML. */
    public MainController() {}

    /**
     * Injecte les dépendances, lie les états des commandes et charge les sessions.
     * @param database base locale partagée par les contrôleurs
     * @param window fenêtre propriétaire des dialogues
     * @throws Exception si la lecture initiale des données échoue
     */
    public void configure(Database database, Stage window) throws Exception {
        super.configure(this, database, window);
        courses.disableProperty().bind(sessions.valueProperty().isNull());
        addCourseButton.disableProperty().bind(sessions.valueProperty().isNull());
        editSessionButton.disableProperty().bind(sessions.valueProperty().isNull());
        evaluations.disableProperty().bind(courses.valueProperty().isNull());
        addEvaluationButton.disableProperty().bind(courses.valueProperty().isNull());
        editCourseButton.disableProperty().bind(courses.valueProperty().isNull());
        editEvaluationButton.disableProperty().bind(evaluations.valueProperty().isNull());
        editPathsButton.disableProperty().bind(evaluations.valueProperty().isNull());
        assignedCopiesButton.disableProperty().bind(evaluations.valueProperty().isNull());
        gridViewController.configure(this, database, window);
        copiesViewController.configure(this, database, window);
        copiesViewController.addMenuItemsTo(copiesMenu);
        gradingViewController.configure(this, database, window);
        summaryViewController.configure(this, database, window);
        statisticsViewController.configure(this, database, window);
        statisticsTab.selectedProperty().addListener((observable, oldValue, selected) -> {
            if (selected) safe(statisticsViewController::refresh);
        });

        sessions.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (!loading) safe(this::loadCourses);
        });
        courses.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (!loading) safe(this::loadEvaluations);
        });
        evaluations.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (!loading) safe(() -> {
                if (newValue != null) {
                    db.execute("INSERT INTO application_state(id,last_evaluation_id) VALUES(1,?) "
                                    + "ON CONFLICT(id) DO UPDATE SET last_evaluation_id=excluded.last_evaluation_id",
                            newValue.id());
                }
                refreshAll();
            });
        });
        loadSessions();
        restoreLastEvaluation();
    }

    /** Exporte volontairement la clé de la base courante dans un nouveau fichier. */
    @FXML private void exportKey() { KeyFileDialogs.exportKey(stage); }

    /** Propose de restaurer une clé absente sans écraser la clé configurée. */
    @FXML private void restoreKey() { KeyFileDialogs.restoreKey(stage); }

    /**
     * Indique si un rafraîchissement doit ignorer les événements de sélection intermédiaires.
     * @return {@code true} pendant un chargement
     */
    boolean isLoading() {
        return loading;
    }

    /**
     * Retourne l'évaluation sélectionnée.
     * @return évaluation courante, ou {@code null} si aucune n'est sélectionnée
     */
    Row currentEvaluation() {
        return evaluations.getValue();
    }

    /**
     * Expose la sélection d'évaluation pour les liaisons d'état des onglets.
     * @return propriété de la sélection d'évaluation
     */
    ReadOnlyObjectProperty<Row> evaluationProperty() {
        return evaluations.valueProperty();
    }

    /**
     * Exige une évaluation sélectionnée et retourne son identifiant.
     * @return identifiant de l'évaluation courante
     * @throws IllegalArgumentException si aucune évaluation n'est sélectionnée
     */
    long evaluationId() {
        return id(currentEvaluation(), "Sélectionnez une évaluation.");
    }

    /**
     * Retourne la copie sélectionnée dans l'onglet Copies.
     * @return copie sélectionnée, ou {@code null}
     */
    Row selectedCopy() {
        return copiesViewController.selectedCopy();
    }

    /**
     * Retourne un instantané des copies de l'évaluation courante.
     * @return liste des copies affichées
     */
    List<Row> copies() {
        return copiesViewController.copies();
    }

    /**
     * Répercute la sélection d'une copie dans l'onglet Copies.
     * @param copy copie à sélectionner, ou {@code null} pour vider la sélection
     */
    void selectCopy(Row copy) {
        copiesViewController.selectCopy(copy);
    }

    /**
     * Sélectionne une copie et ouvre directement son onglet de correction.
     * @param copy copie à corriger
     */
    void openCopy(Row copy) {
        id(copy, "Sélectionnez une copie.");
        selectCopy(copy);
        mainTabs.getSelectionModel().select(gradingTab);
    }

    /**
     * Synchronise la copie et les données de correction après un changement de sélection.
     * @throws Exception si le chargement de la correction échoue
     */
    void copyChanged() throws Exception {
        summaryViewController.selectCopy(selectedCopy());
        gradingViewController.selectCopy(selectedCopy());
        gradingViewController.refreshAfterCopyChange();
        updateStatus();
    }

    /**
     * Recharge la correction après une modification de la grille.
     * @throws Exception si le chargement de la correction échoue
     */
    void refreshGrading() throws Exception {
        gradingViewController.refresh();
    }

    /**
     * Met à jour l'indicateur de correction sans interrompre la saisie en cours.
     * @throws Exception si le chargement des copies ou de la synthèse échoue
     */
    void refreshCopyStatus() throws Exception {
        loading = true;
        try {
            copiesViewController.refreshList();
            gradingViewController.refreshCopies();
            updateStatus();
        } finally {
            loading = false;
        }
        summaryViewController.refresh();
    }

    /**
     * Recharge les onglets en évitant les réactions aux sélections transitoires.
     * @throws Exception si le chargement des données d'un onglet échoue
     */
    void refreshAll() throws Exception {
        loading = true;
        try {
            gridViewController.refreshLists();
            copiesViewController.refreshList();
            gradingViewController.refreshCopies();
            updateStatus();
        } finally {
            loading = false;
        }
        gridViewController.loadBlocks();
        gradingViewController.refresh();
        summaryViewController.refresh();
        if (statisticsTab.isSelected()) statisticsViewController.refresh();
    }

    /**
     * Recharge la synthèse après une modification locale de note ou de déduction.
     * @throws Exception si le chargement de la synthèse échoue
     */
    void refreshSummary() throws Exception {
        summaryViewController.refresh();
    }

    /** Affiche le cours, l'évaluation et le dossier de la copie sélectionnée. */
    private void updateStatus() {
        Row course = courses.getValue();
        Row evaluation = currentEvaluation();
        Row copy = selectedCopy();
        if (course == null) {
            status.setText("Sélectionnez ou créez une évaluation.");
        } else {
            status.setText("Cours : " + course.label() + " | Évaluation : "
                    + (evaluation == null ? "aucune" : evaluation.label()) + " | Copie sélectionnée : "
                    + (copy == null ? "aucune" : text(copy.data(), "dossier")));
        }
    }

    /**
     * Recharge les sessions et leur sélection, puis actualise les cours dépendants.
     * @throws Exception si le chargement des sessions ou des données dépendantes échoue
     */
    private void loadSessions() throws Exception {
        loading = true;
        try {
            Row selected = sessions.getValue();
            sessions.getItems().setAll(rows("SELECT * FROM session ORDER BY nom,id", row -> text(row, "nom")));
            restoreSelection(sessions, selected);
        } finally {
            loading = false;
        }
        loadCourses();
    }

    /**
     * Recharge les cours de la session et actualise les évaluations dépendantes.
     * @throws Exception si le chargement des cours ou des données dépendantes échoue
     */
    private void loadCourses() throws Exception {
        loading = true;
        try {
            Row selected = courses.getValue();
            courses.getItems().clear();
            if (sessions.getValue() != null) {
                courses.getItems().setAll(rows("SELECT * FROM cours WHERE session_id=? ORDER BY nom,id",
                        row -> text(row, "nom"), sessions.getValue().id()));
            }
            restoreSelection(courses, selected);
        } finally {
            loading = false;
        }
        loadEvaluations();
    }

    /**
     * Recharge les évaluations du cours puis actualise les onglets.
     * @throws Exception si le chargement des évaluations ou des onglets échoue
     */
    private void loadEvaluations() throws Exception {
        loading = true;
        try {
            Row selected = evaluations.getValue();
            evaluations.getItems().clear();
            if (courses.getValue() != null) {
                evaluations.getItems().setAll(rows("SELECT * FROM evaluation WHERE cours_id=? ORDER BY nom,id",
                        row -> text(row, "nom"), courses.getValue().id()));
            }
            restoreSelection(evaluations, selected);
        } finally {
            loading = false;
        }
        refreshAll();
    }

    /**
     * Restaure l'évaluation mémorisée avec sa session et son cours au démarrage.
     * @throws Exception si le chargement de la sélection mémorisée échoue
     */
    private void restoreLastEvaluation() throws Exception {
        List<Map<String, Object>> saved = db.query(
                "SELECT s.id session_id,c.id course_id,e.id evaluation_id FROM application_state a "
                        + "JOIN evaluation e ON e.id=a.last_evaluation_id "
                        + "JOIN cours c ON c.id=e.cours_id JOIN session s ON s.id=c.session_id WHERE a.id=1");
        if (saved.isEmpty()) return;

        Map<String, Object> selection = saved.get(0);
        long sessionId = number(selection, "session_id");
        long courseId = number(selection, "course_id");
        long evaluationId = number(selection, "evaluation_id");
        loading = true;
        try {
            selectById(sessions, sessionId);
            courses.getItems().setAll(rows("SELECT * FROM cours WHERE session_id=? ORDER BY nom,id",
                    row -> text(row, "nom"), sessionId));
            selectById(courses, courseId);
            evaluations.getItems().setAll(rows("SELECT * FROM evaluation WHERE cours_id=? ORDER BY nom,id",
                    row -> text(row, "nom"), courseId));
            selectById(evaluations, evaluationId);
        } finally {
            loading = false;
        }
        refreshAll();
    }

    /**
     * Rétablit une sélection précédente si elle existe encore dans la liste.
     * @param combo liste déroulante dont la sélection doit être mise à jour
     * @param selected ligne précédemment sélectionnée
     */
    private void restoreSelection(ComboBox<Row> combo, Row selected) {
        if (selected != null) selectById(combo, selected.id());
    }

    /**
     * Sélectionne la ligne correspondant à un identifiant dans une liste déroulante.
     * @param combo liste déroulante dont la sélection doit être mise à jour
     * @param id identifiant de la ligne à sélectionner
     */
    private void selectById(ComboBox<Row> combo, long id) {
        combo.getItems().stream().filter(row -> row.id() == id).findFirst().ifPresent(combo::setValue);
    }

    /** Déclenche la création d'une session avec affichage des erreurs. */
    @FXML private void addSession() { safe(this::createSession); }
    /** Déclenche la modification du nom de la session sélectionnée. */
    @FXML private void editSession() { safe(this::renameSession); }
    /** Déclenche la création d'un cours avec affichage des erreurs. */
    @FXML private void addCourse() { safe(this::createCourse); }
    /** Déclenche la modification du nom du cours sélectionné. */
    @FXML private void editCourse() { safe(this::renameCourse); }
    /** Déclenche la création d'une évaluation avec affichage des erreurs. */
    @FXML private void addEvaluation() { safe(this::createEvaluation); }
    /** Déclenche la modification du nom de l'évaluation sélectionnée. */
    @FXML private void editEvaluation() { safe(this::renameEvaluation); }
    /** Ouvre la configuration des dossiers avec affichage des erreurs. */
    @FXML private void editPaths() { safe(this::configurePaths); }
    /** Ouvre la recherche des copies ayant reçu un bloc ou un commentaire précis. */
    @FXML private void showAssignedCopies() { safe(this::displayAssignedCopies); }

    /**
     * Présente un sélecteur de blocs et commentaires avec les copies ayant reçu l'élément choisi.
     * @throws Exception si le chargement des éléments de la grille échoue
     */
    private void displayAssignedCopies() throws Exception {
        long evaluation = evaluationId();
        List<AssignedItem> items = db.query(
                "SELECT 'Bloc' kind,b.id,cr.id criterion_id,cr.nom critere,n.nom niveau,b.texte texte "
                        + "FROM bloc b JOIN critere cr ON COALESCE(cr.rubrique_id,cr.id)=b.critere_id "
                        + "JOIN niveau n ON n.id=b.niveau_id WHERE cr.evaluation_id=? "
                        + "UNION ALL "
                        + "SELECT 'Commentaire' kind,cm.id,cr.id criterion_id,cr.nom critere,'' niveau,cm.texte texte "
                        + "FROM commentaire cm JOIN critere cr ON COALESCE(cr.rubrique_id,cr.id)=cm.critere_id "
                        + "WHERE cr.evaluation_id=? "
                        + "ORDER BY 1,4,5,6,2", evaluation, evaluation).stream()
                        .map(row -> new AssignedItem(text(row, "kind"), number(row, "id"),
                                number(row, "criterion_id"), text(row, "critere"),
                                text(row, "niveau"), text(row, "texte"))).toList();
        if (items.isEmpty()) {
            info("Cette évaluation ne contient aucun bloc ni commentaire.");
            return;
        }

        Dialog<Void> dialog = new Dialog<>();
        UiStyles.apply(dialog.getDialogPane());
        dialog.initOwner(stage);
        dialog.setTitle("Rechercher les copies par bloc ou commentaire");
        dialog.setHeaderText("Évaluation : " + currentEvaluation().label());
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.getDialogPane().setPrefSize(1000, 640);

        ComboBox<String> typeFilter = new ComboBox<>(FXCollections.observableArrayList(
                "Tous", "Blocs", "Commentaires"));
        typeFilter.setId("assignedTypeFilter");
        typeFilter.setValue("Tous");
        typeFilter.setMaxWidth(Double.MAX_VALUE);
        TextField searchField = new TextField();
        searchField.setId("assignedSearchField");
        searchField.setPromptText("Rechercher par critère, niveau ou texte");
        HBox.setHgrow(searchField, Priority.ALWAYS);
        HBox searchControls = new HBox(8, typeFilter, searchField);

        Label itemCount = new Label();
        ListView<AssignedItem> itemSelector = new ListView<>();
        itemSelector.setId("assignedItemSelector");
        FilteredList<AssignedItem> filteredItems = new FilteredList<>(
                FXCollections.observableArrayList(items), item -> true);
        itemSelector.setItems(filteredItems);
        itemSelector.setMinWidth(330);
        itemSelector.setPlaceholder(new Label("Aucun élément ne correspond à la recherche."));
        VBox.setVgrow(itemSelector, Priority.ALWAYS);
        itemSelector.setCellFactory(view -> new ListCell<>() {
            private final Label heading = new Label();
            private final Label context = new Label();
            private final Label preview = new Label();
            private final VBox cellContent = new VBox(2, heading, context, preview);

            {
                heading.getStyleClass().add("section-title");
                heading.setWrapText(true);
                heading.setMaxWidth(Double.MAX_VALUE);
                heading.prefWidthProperty().bind(widthProperty().subtract(24));
                context.setWrapText(true);
                context.setMaxWidth(Double.MAX_VALUE);
                context.prefWidthProperty().bind(widthProperty().subtract(24));
                context.getStyleClass().add("validation-hint");
                preview.setWrapText(true);
                preview.setMaxWidth(Double.MAX_VALUE);
                preview.prefWidthProperty().bind(widthProperty().subtract(24));
                cellContent.setMaxWidth(Double.MAX_VALUE);
                setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            }

            @Override
            protected void updateItem(AssignedItem item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    heading.setText(item.type());
                    context.setText(item.criterion() + (item.level().isBlank() ? "" : " / " + item.level()));
                    String text = item.text().replaceAll("\\s+", " ").trim();
                    preview.setText(text.length() > 100 ? text.substring(0, 97) + "..." : text);
                    setGraphic(cellContent);
                }
            }
        });

        Label selectedItemTitle = new Label("Sélectionnez un élément");
        selectedItemTitle.getStyleClass().add("section-title");
        Label selectedItemContext = new Label();
        TextArea selectedItemText = new TextArea();
        selectedItemText.setId("assignedItemText");
        selectedItemText.setEditable(false);
        selectedItemText.setWrapText(true);
        selectedItemText.setPrefRowCount(3);
        selectedItemText.setMaxHeight(110);
        selectedItemText.setFocusTraversable(false);
        VBox itemDetails = new VBox(6, selectedItemTitle, selectedItemContext, selectedItemText);
        itemDetails.getStyleClass().add("content-card");

        Label copyCount = new Label("Copies trouvées : 0");
        ListView<Row> copyList = new ListView<>();
        copyList.setId("assignedCopiesList");
        copyList.setPlaceholder(new Label("Aucune copie n'a reçu cet élément."));
        wrapRows(copyList);
        VBox.setVgrow(copyList, Priority.ALWAYS);
        VBox itemPane = new VBox(8, new Label("Éléments de la grille"), searchControls, itemCount, itemSelector);
        itemPane.getStyleClass().add("content-card");
        VBox copiesPane = new VBox(8, itemDetails,
                new Label("Copies ayant reçu l'élément sélectionné :"), copyCount, copyList);
        VBox.setVgrow(copiesPane, Priority.ALWAYS);
        SplitPane resultsPane = new SplitPane(itemPane, copiesPane);
        resultsPane.setDividerPositions(0.43);
        VBox content = new VBox(resultsPane);
        VBox.setVgrow(resultsPane, Priority.ALWAYS);
        dialog.getDialogPane().setContent(content);
        Runnable filterItems = () -> {
            String selectedType = typeFilter.getValue();
            String query = searchField.getText().strip().toLowerCase(Locale.ROOT);
            filteredItems.setPredicate(item ->
                    ("Tous".equals(selectedType)
                            || ("Blocs".equals(selectedType) && "Bloc".equals(item.type()))
                            || ("Commentaires".equals(selectedType) && "Commentaire".equals(item.type())))
                            && item.label().replaceAll("\\s+", " ")
                                    .toLowerCase(Locale.ROOT).contains(query));
            itemCount.setText(filteredItems.size() + " élément(s)");
            if (itemSelector.getSelectionModel().getSelectedItem() == null && !filteredItems.isEmpty()) {
                itemSelector.getSelectionModel().selectFirst();
            }
        };
        typeFilter.valueProperty().addListener((observable, oldValue, value) -> filterItems.run());
        searchField.textProperty().addListener((observable, oldValue, value) -> filterItems.run());
        itemSelector.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, selected) -> {
            if (selected == null) {
                selectedItemTitle.setText("Sélectionnez un élément");
                selectedItemContext.setText("");
                selectedItemText.clear();
            } else {
                selectedItemTitle.setText(selected.type());
                selectedItemContext.setText("Critère : " + selected.criterion()
                        + (selected.level().isBlank() ? "" : " / Niveau : " + selected.level()));
                selectedItemText.setText(selected.text());
            }
            safe(() -> loadAssignedCopies(evaluation, selected, copyList, copyCount));
        });
        filterItems.run();
        itemSelector.getSelectionModel().selectFirst();
        dialog.showAndWait();
    }

    /**
     * Actualise la liste des copies ayant reçu l'élément sélectionné.
     * @param evaluation identifiant de l'évaluation
     * @param item élément de grille dont les copies sont recherchées
     * @param copyList liste des copies à actualiser
     * @param copyCount libellé du nombre de copies à actualiser
     * @throws Exception si la recherche des copies en base échoue
     */
    private void loadAssignedCopies(long evaluation, AssignedItem item, ListView<Row> copyList,
                                    Label copyCount) throws Exception {
        if (item == null) {
            copyList.getItems().clear();
            copyCount.setText("Copies trouvées : 0");
            return;
        }
        String sql = "Bloc".equals(item.type())
                ? "SELECT cp.id FROM copie cp WHERE cp.evaluation_id=? AND EXISTS "
                        + "(SELECT 1 FROM choix ch JOIN bloc b ON b.id=ch.bloc_id "
                        + "JOIN critere cr ON cr.id=b.critere_id WHERE ch.copie_id=cp.id "
                        + "AND b.id=? AND ch.critere_id=? AND cr.evaluation_id=cp.evaluation_id)"
                : "SELECT cp.id FROM copie cp WHERE cp.evaluation_id=? AND EXISTS "
                        + "(SELECT 1 FROM commentaire_choisi cc JOIN commentaire cm ON cm.id=cc.commentaire_id "
                        + "JOIN critere cr ON cr.id=cm.critere_id WHERE cc.copie_id=cp.id "
                        + "AND cm.id=? AND cc.critere_id=? AND cr.evaluation_id=cp.evaluation_id)";
        Set<Long> assignedCopyIds = new HashSet<>();
        for (Map<String, Object> row : db.query(sql, evaluation, item.id(), item.criterionId())) {
            assignedCopyIds.add(number(row, "id"));
        }
        List<Row> assignedCopies = copiesViewController.copies().stream()
                .filter(copy -> assignedCopyIds.contains(copy.id())).toList();
        copyList.getItems().setAll(assignedCopies);
        copyCount.setText("Copies trouvées : " + assignedCopies.size());
    }
    /**
     * Demande un nom de session, l'enregistre et sélectionne la session créée.
     * @throws Exception si l'enregistrement ou le rechargement des sessions échoue
     */
    private void createSession() throws Exception {
        Optional<List<String>> fields = form("Nouvelle session", new String[]{"Nom"},
                values -> notBlank(values.get(0)), "Le nom est obligatoire.");
        if (fields.isEmpty()) return;
        long id = db.insert("INSERT INTO session(nom) VALUES(?)", required(fields.get().get(0), "Le nom"));
        loadSessions();
        selectById(sessions, id);
    }

    /**
     * Modifie le nom de la session tout en conservant la sélection courante.
     * @throws Exception si l'enregistrement ou le rechargement des sessions échoue
     */
    private void renameSession() throws Exception {
        Row session = sessions.getValue();
        id(session, "Sélectionnez une session.");
        Optional<List<String>> fields = form("Modifier la session", new String[]{"Nom"},
                values -> notBlank(values.get(0)), "Le nom est obligatoire.", text(session.data(), "nom"));
        if (fields.isEmpty()) return;
        db.execute("UPDATE session SET nom=? WHERE id=?",
                required(fields.get().get(0), "Le nom"), session.id());
        loadSessions();
        selectById(sessions, session.id());
    }

    /**
     * Crée et sélectionne un cours dans la session courante.
     * @throws Exception si l'enregistrement ou le rechargement des cours échoue
     */
    private void createCourse() throws Exception {
        long session = id(sessions.getValue(), "Sélectionnez une session.");
        Optional<List<String>> fields = form("Nouveau cours", new String[]{"Nom"},
                values -> notBlank(values.get(0)), "Le nom est obligatoire.");
        if (fields.isEmpty()) return;
        long id = db.insert("INSERT INTO cours(session_id,nom) VALUES(?,?)",
                session, required(fields.get().get(0), "Le nom"));
        loadCourses();
        selectById(courses, id);
    }

    /**
     * Modifie le nom du cours tout en conservant la sélection courante.
     * @throws Exception si l'enregistrement ou le rechargement des cours échoue
     */
    private void renameCourse() throws Exception {
        Row course = courses.getValue();
        id(course, "Sélectionnez un cours.");
        Optional<List<String>> fields = form("Modifier le cours", new String[]{"Nom"},
                values -> notBlank(values.get(0)), "Le nom est obligatoire.", text(course.data(), "nom"));
        if (fields.isEmpty()) return;
        db.execute("UPDATE cours SET nom=? WHERE id=? AND session_id=?",
                required(fields.get().get(0), "Le nom"), course.id(), id(sessions.getValue(), "Sélectionnez une session."));
        loadCourses();
        selectById(courses, course.id());
    }

    /**
     * Crée et sélectionne une évaluation dans le cours courant.
     * @throws Exception si l'enregistrement ou le rechargement des évaluations échoue
     */
    private void createEvaluation() throws Exception {
        long course = id(courses.getValue(), "Sélectionnez un cours.");
        Optional<List<String>> fields = form("Nouvelle évaluation", new String[]{"Nom"},
                values -> notBlank(values.get(0)), "Le nom est obligatoire.");
        if (fields.isEmpty()) return;
        long id = db.insert("INSERT INTO evaluation(cours_id,nom) VALUES(?,?)",
                course, required(fields.get().get(0), "Le nom"));
        loadEvaluations();
        selectById(evaluations, id);
    }

    /**
     * Modifie le nom de l'évaluation tout en conservant la sélection courante.
     * @throws Exception si l'enregistrement ou le rechargement des évaluations échoue
     */
    private void renameEvaluation() throws Exception {
        Row evaluation = currentEvaluation();
        id(evaluation, "Sélectionnez une évaluation.");
        Optional<List<String>> fields = form("Modifier l'évaluation", new String[]{"Nom"},
                values -> notBlank(values.get(0)), "Le nom est obligatoire.", text(evaluation.data(), "nom"));
        if (fields.isEmpty()) return;
        db.execute("UPDATE evaluation SET nom=? WHERE id=? AND cours_id=?",
                required(fields.get().get(0), "Le nom"), evaluation.id(), id(courses.getValue(), "Sélectionnez un cours."));
        loadEvaluations();
        selectById(evaluations, evaluation.id());
    }

    /**
     * Enregistre les dossiers valides en préservant la racine des copies déjà importées.
     * @throws Exception si le dialogue ne peut pas être chargé, si les dossiers sont invalides
     *                   ou si la lecture ou l'enregistrement des données échoue
     */
    private void configurePaths() throws Exception {
        long evaluationId = evaluationId();
        Map<String, Object> evaluation = currentEvaluation().data();
        String configuredCopiesPath = text(evaluation, "copies");
        boolean copiesLocked = !configuredCopiesPath.isBlank()
                && !db.query("SELECT id FROM copie WHERE evaluation_id=?", evaluationId).isEmpty();
        Optional<DirectoryDialog.Paths> paths = DirectoryDialog.show(stage, configuredCopiesPath,
                text(evaluation, "exports"), copiesLocked);
        if (paths.isEmpty()) return;
        String copiesPath = paths.get().copies();
        String exportPath = paths.get().exports();
        if (!copiesLocked && !copiesPath.isEmpty()) CopyFileService.directory(copiesPath);
        if (!exportPath.isEmpty()) CopyFileService.directory(exportPath);
        if (!copiesPath.equals(text(evaluation, "copies")) && copiesLocked) {
            throw new IllegalArgumentException("Le dossier des copies ne peut pas être modifié après leur importation.");
        }
        db.execute("UPDATE evaluation SET copies=?,exports=? WHERE id=?", copiesPath, exportPath, evaluationId);
        loadEvaluations();
    }

}
