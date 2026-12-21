package ca.gestioncorrection.service;

import ca.gestioncorrection.persistence.Database;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTVMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lit les grilles DOCX et valide leurs définitions.
 *
 * @author AI
 */
public final class GridDocxImporter {
    /** En-tête de niveau contenant un nom et une plage numérique. */
    private static final Pattern LEVEL_HEADER =
            Pattern.compile("^(.+?)\\s*\\[\\s*(-?\\d+(?:[.,]\\d+)?)\\s*[-–—]\\s*(-?\\d+(?:[.,]\\d+)?)\\s*]$");
    /** Début d'un commentaire précédé de sa perte entre parenthèses. */
    private static final Pattern COMMENT =
            Pattern.compile("^\\((-?\\d+(?:[.,]\\d+)?)\\)\\s*(.*)$");

    /**
     * Niveau de correction avec une plage de points facultative dans le document source.
     * @param name nom du niveau
     * @param minimum borne minimale, ou {@code null} si absente
     * @param maximum borne maximale, ou {@code null} si absente
     * @author AI
     */
    public record Level(String name, Double minimum, Double maximum) {}

    /**
     * Commentaire associé à un critère et sa perte de points.
     * @param text texte du commentaire
     * @param loss points retirés
     * @author AI
     */
    public record Comment(String text, double loss) {}

    /**
     * Série de blocs avec ses descriptions indexées par niveau.
     * @param name nom de la série
     * @param blocksByLevel descriptions regroupées dans l'ordre des niveaux
     * @author AI
     */
    public record Series(String name, List<List<String>> blocksByLevel) {
        /** Copie les descriptions afin de conserver une série immuable. */
        public Series {
            blocksByLevel = blocksByLevel.stream().map(List::copyOf).toList();
        }
    }

    /**
     * Indicateur, pondération facultative et séries de blocs qui lui sont associées.
     * @param text description de l'indicateur
     * @param weight pondération maximale, ou {@code null} si absente
     * @param series séries de blocs associées
     * @author AI
     */
    public record Indicator(String text, Double weight, List<Series> series) {
        /** Copie les séries afin de conserver un indicateur immuable. */
        public Indicator {
            series = List.copyOf(series);
        }

        /**
         * Crée un indicateur sans pondération propre.
         * @param text description de l'indicateur
         * @param series séries de blocs associées
         */
        public Indicator(String text, List<Series> series) {
            this(text, null, series);
        }
    }

    /**
     * Critère, indicateurs, mode de points, pondération et commentaires.
     * @param region région du critère
     * @param name nom du critère
     * @param indicator description de l'indicateur historique
     * @param weight pondération du critère
     * @param blocksByLevel descriptions historiques regroupées par niveau
     * @param comments commentaires associés
     * @param pointsMode mode de saisie des points
     * @param indicators indicateurs et séries associés
     * @author AI
     */
    public record Criterion(String region, String name, String indicator, double weight,
                            List<List<String>> blocksByLevel, List<Comment> comments,
                            String pointsMode, List<Indicator> indicators) {
        /** Copie les collections afin que la grille importée reste immuable. */
        public Criterion {
            blocksByLevel = blocksByLevel.stream().map(List::copyOf).toList();
            comments = List.copyOf(comments);
            indicators = List.copyOf(indicators);
        }

        /**
         * Crée une ancienne grille mono-indicateur dans son mode historique.
         * @param region région du critère
         * @param name nom du critère
         * @param indicator description de l'indicateur
         * @param weight pondération du critère
         * @param blocksByLevel descriptions regroupées par niveau
         * @param comments commentaires associés
         */
        public Criterion(String region, String name, String indicator, double weight,
                         List<List<String>> blocksByLevel, List<Comment> comments) {
            this(region, name, indicator, weight, blocksByLevel, comments, "CRITERE",
                    List.of(new Indicator(indicator,
                            List.of(new Series("Série 1", blocksByLevel)))));
        }
    }

    /**
     * Grille complète prête à être enregistrée dans une évaluation.
     * @param levels niveaux de performance
     * @param criteria critères de la grille
     * @author AI
     */
    public record Grid(List<Level> levels, List<Criterion> criteria) {
        /** Copie les collections afin que la grille importée reste immuable. */
        public Grid {
            levels = List.copyOf(levels);
            criteria = List.copyOf(criteria);
        }
    }

    /** Crée l'importeur de grilles DOCX. */
    public GridDocxImporter() {}

    /**
     * Lit une grille DOCX et ignore les sélections ou notes propres à une copie.
     * @param source document DOCX à importer
     * @return définitions des niveaux, critères, blocs et commentaires
     * @throws Exception si le fichier n'est pas une grille reconnue ou contient des données invalides
     */
    public Grid read(Path source) throws Exception {
        try (InputStream input = Files.newInputStream(source);
             XWPFDocument document = new XWPFDocument(input)) {
            if (document.getTables().isEmpty()) {
                throw invalid("Tableau de grille manquant : le document doit contenir un tableau avec les colonnes "
                        + "« Critère », « Indicateur », « Points » et au moins un niveau.");
            }
            return parseTable(document.getTables().get(0));
        }
    }

    /**
     * Applique les plages saisies dans l'ordre du document et, au besoin, inverse aussi les blocs associés.
     * @param grid grille lue depuis le document
     * @param configuredLevels niveaux et plages saisis dans l'ordre source
     * @param reverseOrder indique si l'ordre des niveaux doit être inversé
     * @return grille configurée prête à être enregistrée
     */
    public Grid withLevelIntervals(Grid grid, List<Level> configuredLevels, boolean reverseOrder) {
        if (configuredLevels.size() != grid.levels().size()) {
            throw invalid("Saisissez une plage pour chacun des niveaux de la grille.");
        }
        for (int index = 0; index < configuredLevels.size(); index++) {
            Level source = grid.levels().get(index);
            Level configured = configuredLevels.get(index);
            if (!Objects.equals(source.name(), configured.name())) {
                throw invalid("Le niveau « " + source.name() + " » ne correspond pas à la configuration reçue.");
            }
            if (configured.minimum() == null || configured.maximum() == null) {
                throw invalid("Saisissez les bornes minimale et maximale du niveau « " + source.name() + " ».");
            }
        }
        validateLevels(configuredLevels);

        List<Level> orderedLevels = new ArrayList<>(configuredLevels);
        if (reverseOrder) Collections.reverse(orderedLevels);
        List<Criterion> orderedCriteria = new ArrayList<>();
        for (Criterion criterion : grid.criteria()) {
            List<Indicator> orderedIndicators = new ArrayList<>();
            for (Indicator indicator : criterion.indicators()) {
                List<Series> orderedSeries = new ArrayList<>();
                for (Series series : indicator.series()) {
                    orderedSeries.add(new Series(series.name(), reorderLevels(series.blocksByLevel(), reverseOrder)));
                }
                orderedIndicators.add(new Indicator(indicator.text(), indicator.weight(), orderedSeries));
            }
            orderedCriteria.add(new Criterion(criterion.region(), criterion.name(), criterion.indicator(),
                    criterion.weight(), reorderLevels(criterion.blocksByLevel(), reverseOrder),
                    criterion.comments(), criterion.pointsMode(), orderedIndicators));
        }
        return new Grid(orderedLevels, orderedCriteria);
    }

    /**
     * Enregistre une grille et, si confirmé, remplace les définitions et corrections existantes.
     * @param db base contenant l'évaluation de destination
     * @param evaluationId identifiant de l'évaluation de destination
     * @param grid définitions validées à importer
     * @param replaceExisting indique si le remplacement d'une grille existante a été confirmé
     * @throws Exception si la grille est verrouillée ou si l'enregistrement échoue
     */
    public void importInto(Database db, long evaluationId, Grid grid, boolean replaceExisting) throws Exception {
        validateLevels(grid.levels());
        if (db.query("SELECT id FROM evaluation WHERE id=?", evaluationId).isEmpty()) {
            throw invalid("L'évaluation de destination est introuvable.");
        }
        if (!db.query("SELECT evaluation_id FROM grille_lock WHERE evaluation_id=? AND locked=1",
                evaluationId).isEmpty()) {
            throw invalid("Déverrouillez la grille avant d'en importer une autre.");
        }
        boolean hasExistingGrid = !db.query(
                "SELECT 1 FROM critere WHERE evaluation_id=? UNION ALL "
                        + "SELECT 1 FROM niveau WHERE evaluation_id=? LIMIT 1",
                evaluationId, evaluationId).isEmpty();
        if (hasExistingGrid && !replaceExisting) {
            throw invalid("Une grille existe déjà dans cette évaluation; confirmez son remplacement.");
        }

        db.beginTransaction();
        try {
            if (replaceExisting) clearExistingGrid(db, evaluationId);
            List<Long> levelIds = new ArrayList<>();
            for (Level level : grid.levels()) {
                levelIds.add(db.insert("INSERT INTO niveau(evaluation_id,nom,minimum,maximum) VALUES(?,?,?,?)",
                        evaluationId, level.name(), level.minimum(), level.maximum()));
            }
            for (Criterion criterion : grid.criteria()) {
                validateHierarchy(criterion, levelIds.size());
                String firstIndicator = criterion.indicators().get(0).text();
                long criterionId = db.insert(
                        "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation,mode_points) "
                                + "VALUES(?,?,?,?,?,?)",
                        evaluationId, criterion.region(), criterion.name(),
                        firstIndicator, criterion.weight(), criterion.pointsMode());
                List<Map<String, Object>> defaultIndicators = db.query(
                        "SELECT id FROM indicateur WHERE critere_id=? ORDER BY ordre,id", criterionId);
                for (int indicatorIndex = 0; indicatorIndex < criterion.indicators().size(); indicatorIndex++) {
                    Indicator indicator = criterion.indicators().get(indicatorIndex);
                    long indicatorId;
                    if (indicatorIndex == 0) {
                        indicatorId = ((Number) defaultIndicators.get(0).get("id")).longValue();
                        db.execute("UPDATE indicateur SET texte=?,ponderation=? WHERE id=?",
                                indicator.text(), indicator.weight(), indicatorId);
                    } else {
                        indicatorId = db.insert(
                                "INSERT INTO indicateur(critere_id,texte,ordre,ponderation) VALUES(?,?,?,?)",
                                criterionId, indicator.text(), indicatorIndex + 1, indicator.weight());
                    }
                    List<Map<String, Object>> defaultSeries = db.query(
                            "SELECT id FROM serie_bloc WHERE indicateur_id=? ORDER BY ordre,id", indicatorId);
                    for (int seriesIndex = 0; seriesIndex < indicator.series().size(); seriesIndex++) {
                        Series series = indicator.series().get(seriesIndex);
                        long seriesId;
                        if (seriesIndex == 0) {
                            seriesId = ((Number) defaultSeries.get(0).get("id")).longValue();
                            db.execute("UPDATE serie_bloc SET nom=? WHERE id=?", series.name(), seriesId);
                        } else {
                            seriesId = db.insert("INSERT INTO serie_bloc(indicateur_id,nom,ordre) VALUES(?,?,?)",
                                    indicatorId, series.name(), seriesIndex + 1);
                        }
                        for (int levelIndex = 0; levelIndex < levelIds.size(); levelIndex++) {
                            for (String block : series.blocksByLevel().get(levelIndex)) {
                                db.insert("INSERT INTO bloc(critere_id,serie_id,niveau_id,texte) VALUES(?,?,?,?)",
                                        criterionId, seriesId, levelIds.get(levelIndex), block);
                            }
                        }
                    }
                }
                for (Comment comment : criterion.comments()) {
                    db.insert("INSERT INTO commentaire(critere_id,texte,perte) VALUES(?,?,?)",
                            criterionId, comment.text(), comment.loss());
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
    }

    /**
     * Supprime la grille et les corrections qui y sont rattachées, en conservant les déductions.
     * @param db base contenant l'évaluation
     * @param evaluationId identifiant de l'évaluation à réinitialiser
     * @throws Exception si la grille est verrouillée ou si la suppression échoue
     */
    public void resetGrid(Database db, long evaluationId) throws Exception {
        if (db.query("SELECT id FROM evaluation WHERE id=?", evaluationId).isEmpty()) {
            throw invalid("L'évaluation à réinitialiser est introuvable.");
        }
        if (!db.query("SELECT evaluation_id FROM grille_lock WHERE evaluation_id=? AND locked=1",
                evaluationId).isEmpty()) {
            throw invalid("Déverrouillez la grille avant de la réinitialiser.");
        }

        db.beginTransaction();
        try {
            clearExistingGrid(db, evaluationId);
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
     * Supprime les éléments de grille et les notes qui ne peuvent pas être conservés au remplacement.
     * @param db base de données utilisée
     * @param evaluationId identifiant de l'évaluation
     * @throws Exception si la suppression des données existantes échoue
     */
    private static void clearExistingGrid(Database db, long evaluationId) throws Exception {
        db.execute("DELETE FROM commentaire_choisi WHERE commentaire_id IN "
                + "(SELECT cm.id FROM commentaire cm JOIN critere cr ON cr.id=cm.critere_id "
                + "WHERE cr.evaluation_id=?)", evaluationId);
        db.execute("DELETE FROM commentaire WHERE critere_id IN "
                + "(SELECT id FROM critere WHERE evaluation_id=?)", evaluationId);
        db.execute("DELETE FROM choix WHERE critere_id IN "
                + "(SELECT id FROM critere WHERE evaluation_id=?)", evaluationId);
        db.execute("DELETE FROM note WHERE copie_id IN "
                + "(SELECT id FROM copie WHERE evaluation_id=?) "
                + "AND (cible LIKE 'C:%' OR cible LIKE 'I:%' OR cible LIKE 'R:%')", evaluationId);
        db.execute("DELETE FROM bloc WHERE critere_id IN "
                + "(SELECT id FROM critere WHERE evaluation_id=?)", evaluationId);
        db.execute("DELETE FROM serie_bloc WHERE indicateur_id IN "
                + "(SELECT id FROM indicateur WHERE critere_id IN "
                + "(SELECT id FROM critere WHERE evaluation_id=?))", evaluationId);
        db.execute("DELETE FROM indicateur WHERE critere_id IN "
                + "(SELECT id FROM critere WHERE evaluation_id=?)", evaluationId);
        db.execute("UPDATE critere SET rubrique_id=NULL WHERE evaluation_id=?", evaluationId);
        db.execute("DELETE FROM critere WHERE evaluation_id=?", evaluationId);
        db.execute("DELETE FROM niveau WHERE evaluation_id=?", evaluationId);
    }

    /**
     * Analyse les en-têtes et les lignes du tableau de grille.
     * @param table tableau Word contenant la grille
     * @return grille extraite du tableau
     */
    private Grid parseTable(XWPFTable table) {
        List<XWPFTableRow> rows = table.getRows();
        if (rows.isEmpty()) throw invalid("Le tableau de la grille est vide.");
        List<XWPFTableCell> headers = rows.get(0).getTableCells();
        boolean hasCommentColumn = !headers.isEmpty()
                && normalize(cellText(headers.get(headers.size() - 1))).equals("Commentaire");
        if (headers.size() < 4
                || !normalize(cellText(headers.get(0))).equals("Critère")
                || !normalize(cellText(headers.get(1))).equals("Indicateur")
                || !normalize(cellText(headers.get(2))).startsWith("Points")) {
            throw invalid("En-têtes de grille invalides : les trois premières colonnes doivent être « Critère », "
                    + "« Indicateur » et « Points », suivies d'au moins un niveau (un nom, avec ou sans plage "
                    + "« [minimum – maximum] ») et, facultativement, de « Commentaire ».");
        }

        List<Level> levels = new ArrayList<>();
        int levelColumnEnd = headers.size() - (hasCommentColumn ? 1 : 0);
        for (int column = 3; column < levelColumnEnd; column++) {
            levels.add(parseLevel(cellText(headers.get(column))));
        }
        validateLevels(levels);

        List<Criterion> criteria = new ArrayList<>();
        CriterionDraft currentCriterion = null;
        for (int index = 1; index < rows.size(); index++) {
            List<XWPFTableCell> cells = rows.get(index).getTableCells();
            if (cells.size() != headers.size()) {
                throw invalid("Ligne " + (index + 1) + " invalide : elle contient " + cells.size()
                        + " colonnes, mais l'en-tête en définit " + headers.size() + ".");
            }
            String indicatorCell = normalizeLines(cellText(cells.get(1)));
            boolean indicatorMergeStart = isVerticalMergeStart(cells.get(1));
            boolean indicatorMergeContinuation = isVerticalMergeContinuation(cells.get(1));
            if (indicatorCell.isBlank() && !indicatorMergeContinuation) {
                throw invalid("Ligne " + (index + 1) + " invalide : la colonne « Indicateur » est vide.");
            }
            if (!isVerticalMergeContinuation(cells.get(0))) {
                if (currentCriterion != null) criteria.add(currentCriterion.toCriterion());
                String[] identity = parseCriterion(cellText(cells.get(0)));
                double weight = parseNumber(weightCell(cellText(cells.get(2))), "pondération");
                if (identity[1].isBlank() || weight < 0) {
                    throw invalid("Ligne " + (index + 1) + " invalide : le critère doit avoir un nom et une "
                            + "pondération numérique positive ou nulle.");
                }
                currentCriterion = new CriterionDraft(identity[0], identity[1], weight);
            } else if (currentCriterion == null) {
                throw invalid("Ligne " + (index + 1)
                        + " invalide : la cellule « Critère » continue une fusion sans ligne initiale.");
            }
            List<XWPFTableCell> blockCells = new ArrayList<>();
            for (int column = 3; column < levelColumnEnd; column++) {
                blockCells.add(cells.get(column));
            }
            if (indicatorMergeContinuation) {
                if (!indicatorCell.isBlank()) {
                    throw invalid("Ligne " + (index + 1) + " invalide : une continuation d'indicateur fusionné "
                            + "ne doit pas répéter son texte.");
                }
                if (currentCriterion.indicators.isEmpty()) {
                    throw invalid("Ligne " + (index + 1)
                            + " invalide : la fusion de l'indicateur n'a pas de ligne initiale.");
                }
                int lastIndicator = currentCriterion.indicators.size() - 1;
                Indicator indicator = currentCriterion.indicators.get(lastIndicator);
                List<Series> series = new ArrayList<>(indicator.series());
                series.add(new Series("Série " + (series.size() + 1),
                        blockCells.stream().map(GridDocxImporter::parseSeriesBlocks).toList()));
                currentCriterion.indicators.set(lastIndicator,
                        new Indicator(indicator.text(), indicator.weight(), series));
            } else if (indicatorMergeStart) {
                String rowMode = pointsMode(indicatorCell);
                if (rowMode != null) currentCriterion.setPointsMode(rowMode);
                currentCriterion.indicators.add(new Indicator(indicatorText(indicatorCell),
                        optionalPoints(cellText(cells.get(2))),
                        List.of(new Series("Série 1",
                                blockCells.stream().map(GridDocxImporter::parseSeriesBlocks).toList()))));
            } else {
                List<String> blockText = blockCells.stream().map(GridDocxImporter::cellText).toList();
                String rowMode = pointsMode(indicatorCell);
                ParsedHierarchy hierarchy = parseHierarchy(withoutPointsMode(indicatorCell), blockText);
                String hierarchyMode = rowMode == null ? hierarchy.pointsMode() : rowMode;
                if (rowMode != null) currentCriterion.setPointsMode(rowMode);
                if (hierarchy.pointsMode().equals("INDICATEUR")) {
                    currentCriterion.setPointsMode(hierarchyMode);
                }
                if (hierarchy.indicators().size() == 1) {
                    Indicator indicator = hierarchy.indicators().get(0);
                    currentCriterion.indicators.add(new Indicator(indicator.text(),
                            optionalPoints(cellText(cells.get(2))), indicator.series()));
                } else {
                    currentCriterion.indicators.addAll(hierarchy.indicators());
                }
            }
            if (hasCommentColumn) {
                List<Comment> comments = parseComments(cellText(cells.get(cells.size() - 1)));
                for (Comment comment : comments) {
                    if (!currentCriterion.comments.contains(comment)) currentCriterion.comments.add(comment);
                }
            }
        }
        if (currentCriterion != null) criteria.add(currentCriterion.toCriterion());
        return new Grid(levels, criteria);
    }

    /**
     * Détecte une cellule marquée comme continuation d'une fusion verticale Word.
     * @param cell cellule du document Word
     * @return {@code true} si la cellule continue une fusion verticale
     */
    private static boolean isVerticalMergeContinuation(XWPFTableCell cell) {
        if (!cell.getCTTc().isSetTcPr()) return false;
        CTTcPr properties = cell.getCTTc().getTcPr();
        if (!properties.isSetVMerge()) return false;
        CTVMerge merge = properties.getVMerge();
        return !merge.isSetVal() || STMerge.CONTINUE.equals(merge.getVal());
    }

    /**
     * Détecte le début d'une fusion verticale Word.
     * @param cell cellule du document Word
     * @return {@code true} si la cellule commence une fusion verticale
     */
    private static boolean isVerticalMergeStart(XWPFTableCell cell) {
        if (!cell.getCTTc().isSetTcPr()) return false;
        CTTcPr properties = cell.getCTTc().getTcPr();
        return properties.isSetVMerge() && properties.getVMerge().isSetVal()
                && STMerge.RESTART.equals(properties.getVMerge().getVal());
    }

    /**
     * Analyse les cellules structurées des indicateurs et associe chaque bloc à sa série.
     * @param indicatorCell texte de la cellule des indicateurs
     * @param blockCells textes des cellules de blocs, un par niveau
     * @return mode de points et indicateurs avec leurs séries
     */
    private static ParsedHierarchy parseHierarchy(String indicatorCell, List<String> blockCells) {
        List<String> lines = List.of(indicatorCell.split("\\R", -1));
        boolean structured = lines.stream()
                .anyMatch(line -> line.matches("^Indicateur \\d+ :(?: ?.*)$"));
        if (!structured) {
            List<List<List<String>>> blocksBySeriesAndLevel = blockCells.stream()
                    .map(GridDocxImporter::parseBlockSeries).toList();
            int seriesCount = blocksBySeriesAndLevel.stream().mapToInt(List::size).max().orElse(1);
            List<Series> series = new ArrayList<>();
            for (int seriesIndex = 0; seriesIndex < seriesCount; seriesIndex++) {
                List<List<String>> blocksByLevel = new ArrayList<>();
                for (List<List<String>> blocksByLevelAndSeries : blocksBySeriesAndLevel) {
                    blocksByLevel.add(seriesIndex < blocksByLevelAndSeries.size()
                            ? blocksByLevelAndSeries.get(seriesIndex) : List.of());
                }
                series.add(new Series("Série " + (seriesIndex + 1), blocksByLevel));
            }
            return new ParsedHierarchy("CRITERE", List.of(new Indicator(indicatorCell, series)));
        }

        String pointsMode = "CRITERE";
        Map<Integer, IndicatorDraft> indicators = new LinkedHashMap<>();
        IndicatorDraft currentIndicator = null;
        SeriesDraft currentSeries = null;
        for (String line : lines) {
            Matcher mode = Pattern.compile("^Mode de points : (CRITERE|INDICATEUR)$").matcher(line.trim());
            if (mode.matches()) {
                pointsMode = mode.group(1);
                continue;
            }
            Matcher indicator = Pattern.compile("^Indicateur (\\d+) :(?: ?(.*))$").matcher(line);
            if (indicator.matches()) {
                currentIndicator = indicators.computeIfAbsent(Integer.parseInt(indicator.group(1)),
                        ignored -> new IndicatorDraft());
                currentIndicator.text.append(indicator.group(2));
                currentSeries = null;
                continue;
            }
            Matcher series = Pattern.compile("^\\s*Série (\\d+) :(?: ?(.*))$").matcher(line);
            if (series.matches()) {
                if (currentIndicator == null) throw invalid("Une série DOCX n'est pas associée à un indicateur.");
                int order = Integer.parseInt(series.group(1));
                currentSeries = currentIndicator.series.computeIfAbsent(order, ignored -> new SeriesDraft());
                currentSeries.name.append(series.group(2));
                continue;
            }
            if (currentSeries != null) {
                currentSeries.name.append('\n').append(line);
            } else if (currentIndicator != null) {
                currentIndicator.text.append('\n').append(line);
            }
        }
        if (indicators.isEmpty()) throw invalid("La grille structurée ne contient aucun indicateur.");
        List<Map<SeriesKey, List<String>>> blocksByCell = blockCells.stream()
                .map(GridDocxImporter::parseHierarchicalBlocks).toList();
        List<Indicator> result = new ArrayList<>();
        for (Map.Entry<Integer, IndicatorDraft> indicatorEntry : indicators.entrySet()) {
            IndicatorDraft indicator = indicatorEntry.getValue();
            if (indicator.text.toString().isBlank()) throw invalid("Un indicateur ne peut pas être vide.");
            if (indicator.series.isEmpty()) indicator.series.put(1, new SeriesDraft("Série 1"));
            List<Series> seriesList = new ArrayList<>();
            for (Map.Entry<Integer, SeriesDraft> seriesEntry : indicator.series.entrySet()) {
                List<List<String>> perLevel = new ArrayList<>();
                for (Map<SeriesKey, List<String>> levelBlocks : blocksByCell) {
                    perLevel.add(levelBlocks.getOrDefault(
                            new SeriesKey(indicatorEntry.getKey(), seriesEntry.getKey()), List.of()));
                }
                SeriesDraft series = seriesEntry.getValue();
                String name = series.name.toString().isBlank()
                        ? "Série " + seriesEntry.getKey() : series.name.toString();
                seriesList.add(new Series(name, perLevel));
            }
            result.add(new Indicator(indicator.text.toString(), seriesList));
        }
        return new ParsedHierarchy(pointsMode, result);
    }

    /**
     * Analyse les blocs marqués « Indicateur n / Série m : texte » en conservant les lignes longues.
     * @param value texte de la cellule de blocs
     * @return textes des blocs regroupés par indicateur et série
     */
    private static Map<SeriesKey, List<String>> parseHierarchicalBlocks(String value) {
        Map<SeriesKey, List<String>> blocks = new LinkedHashMap<>();
        StringBuilder current = null;
        SeriesKey key = null;
        for (String line : value.split("\\R", -1)) {
            Matcher marker = Pattern.compile("^Indicateur (\\d+) / Série (\\d+) :(?: ?(.*))$")
                    .matcher(line);
            if (marker.matches()) {
                if (current != null) blocks.computeIfAbsent(key, ignored -> new ArrayList<>()).add(current.toString());
                key = new SeriesKey(Integer.parseInt(marker.group(1)), Integer.parseInt(marker.group(2)));
                current = new StringBuilder(marker.group(3));
            } else if (current != null) {
                current.append('\n').append(line);
            } else if (!line.isBlank() && !line.trim().equals("—")) {
                throw invalid("Un bloc de grille structurée n'est pas associé à un indicateur et une série.");
            }
        }
        if (current != null) blocks.computeIfAbsent(key, ignored -> new ArrayList<>()).add(current.toString());
        return blocks;
    }

    /**
     * Valide que chaque série contient une liste correspondant à chaque niveau de la grille.
     * @param criterion critère dont la hiérarchie doit être vérifiée
     * @param levelCount nombre de niveaux de performance
     */
    private static void validateHierarchy(Criterion criterion, int levelCount) {
        if (!criterion.pointsMode().equals("CRITERE") && !criterion.pointsMode().equals("INDICATEUR")) {
            throw invalid("Le mode de saisie des points est invalide.");
        }
        if (criterion.indicators().isEmpty()) throw invalid("Un critère doit contenir au moins un indicateur.");
        for (Indicator indicator : criterion.indicators()) {
            if (indicator.text().isBlank() || indicator.series().isEmpty()) {
                throw invalid("Chaque indicateur doit avoir un texte et au moins une série de blocs.");
            }
            if (indicator.weight() != null
                    && (!Double.isFinite(indicator.weight()) || indicator.weight() < 0)) {
                throw invalid("La pondération d'un indicateur doit être un nombre positif ou nul.");
            }
            for (Series series : indicator.series()) {
                if (series.name().isBlank() || series.blocksByLevel().size() != levelCount) {
                    throw invalid("Chaque série doit avoir un nom et une entrée pour chaque niveau; "
                            + "une entrée peut être vide.");
                }
            }
        }
    }

    /**
     * Hiérarchie extraite des cellules d'un critère.
     * @param pointsMode mode de saisie des points, éventuellement absent
     * @param indicators indicateurs et séries analysés
     */
    private record ParsedHierarchy(String pointsMode, List<Indicator> indicators) {}
    /**
     * Repère une série dans les marqueurs du document.
     * @param indicator numéro d'indicateur
     * @param series numéro de série
     */
    private record SeriesKey(int indicator, int series) {}

    /** Rassemble les lignes d'un critère avant sa conversion. */
    private static final class CriterionDraft {
        /** Région du critère. */
        final String region;
        /** Nom du critère. */
        final String name;
        /** Pondération déclarée dans la colonne de points. */
        final double declaredWeight;
        /** Indicateurs recueillis pour le critère. */
        final List<Indicator> indicators = new ArrayList<>();
        /** Commentaires recueillis pour le critère. */
        final List<Comment> comments = new ArrayList<>();
        /** Mode de points explicite, ou {@code null} s'il est absent. */
        String pointsMode;

        /**
         * Initialise un critère provisoire.
         * @param region région du critère
         * @param name nom du critère
         * @param weight pondération déclarée
         */
        CriterionDraft(String region, String name, double weight) {
            this.region = region;
            this.name = name;
            this.declaredWeight = weight;
        }

        /**
         * Construit le critère en déduisant le mode et la pondération au besoin.
         * @return critère complet
         * @throws IllegalArgumentException si aucun indicateur n'a été recueilli
         */
        Criterion toCriterion() {
            if (indicators.isEmpty()) throw invalid("Un critère doit contenir au moins un indicateur.");
            List<List<String>> blocks = indicators.get(0).series().get(0).blocksByLevel();
            boolean allIndicatorsWeighted = indicators.stream().allMatch(indicator -> indicator.weight() != null);
            String resolvedMode = pointsMode == null
                    ? indicators.size() > 1 && allIndicatorsWeighted ? "INDICATEUR" : "CRITERE"
                    : pointsMode;
            double criterionWeight = resolvedMode.equals("INDICATEUR") && allIndicatorsWeighted
                    ? indicators.stream().mapToDouble(Indicator::weight).sum() : declaredWeight;
            return new Criterion(region, name, indicators.get(0).text(), criterionWeight, blocks,
                    comments, resolvedMode, indicators);
        }

        /**
         * Refuse les métadonnées qui attribuent des modes différents au même critère.
         * @param mode mode de saisie des points à vérifier
         */
        void setPointsMode(String mode) {
            if (pointsMode != null && !pointsMode.equals(mode)) {
                throw invalid("Le mode de saisie des points diffère des autres indicateurs du même critère.");
            }
            pointsMode = mode;
        }
    }

    /** Rassemble le texte et les séries d'un indicateur pendant l'analyse. */
    private static final class IndicatorDraft {
        /** Texte de l'indicateur en cours de construction. */
        final StringBuilder text = new StringBuilder();
        /** Séries indexées par leur numéro dans le document. */
        final Map<Integer, SeriesDraft> series = new LinkedHashMap<>();

        /** Initialise un indicateur provisoire vide. */
        private IndicatorDraft() {}
    }

    /** Rassemble le nom d'une série pendant l'analyse. */
    private static final class SeriesDraft {
        /** Nom de la série en cours de construction. */
        final StringBuilder name = new StringBuilder();

        /** Initialise une série provisoire sans nom. */
        SeriesDraft() {}

        /**
         * Initialise une série provisoire avec son nom.
         * @param name nom initial de la série
         */
        SeriesDraft(String name) { this.name.append(name); }
    }

    /**
     * Analyse un en-tête de niveau, avec une plage facultative pour les niveaux qualitatifs.
     * @param header texte de l'en-tête
     * @return niveau extrait et ses bornes éventuelles
     */
    private static Level parseLevel(String header) {
        String normalized = normalize(header);
        Matcher matcher = LEVEL_HEADER.matcher(normalized);
        if (matcher.matches() && !matcher.group(1).isBlank()) {
            double minimum = parseNumber(matcher.group(2), "minimum du niveau « " + normalized + " »");
            double maximum = parseNumber(matcher.group(3), "maximum du niveau « " + normalized + " »");
            if (minimum > maximum) {
                throw invalid("Plage invalide pour le niveau « " + matcher.group(1).trim()
                        + " » : le minimum doit être inférieur ou égal au maximum.");
            }
            return new Level(matcher.group(1).trim(), minimum, maximum);
        }
        if (!normalized.isBlank() && !normalized.contains("[") && !normalized.contains("]")) {
            return new Level(normalized, null, null);
        }
        throw invalid("En-tête de niveau invalide « " + normalized
                + " » : utiliser un nom seul, ou le format « nom [minimum – maximum] ».");
    }

    /**
     * Refuse les plages de niveaux qui se chevauchent.
     * @param levels niveaux de performance de la grille
     */
    private static void validateLevels(List<Level> levels) {
        if (levels.isEmpty()) {
            throw invalid("Aucun niveau défini : ajoutez au moins une colonne de niveau après « Points ».");
        }
        for (Level level : levels) {
            if (level.name().isBlank()) throw invalid("Chaque niveau doit avoir un nom.");
            if ((level.minimum() == null) != (level.maximum() == null)) {
                throw invalid("Un niveau doit avoir ses deux bornes, ou aucune borne.");
            }
            if (level.minimum() != null
                    && (!Double.isFinite(level.minimum()) || !Double.isFinite(level.maximum())
                            || level.minimum() > level.maximum())) {
                throw invalid("La plage du niveau « " + level.name()
                        + " » doit contenir deux nombres finis, avec un minimum inférieur ou égal au maximum.");
            }
        }
        for (int left = 0; left < levels.size(); left++) {
            for (int right = left + 1; right < levels.size(); right++) {
                Level first = levels.get(left);
                Level second = levels.get(right);
                if (first.minimum() != null && first.maximum() != null
                        && second.minimum() != null && second.maximum() != null
                        && first.minimum() <= second.maximum() && second.minimum() <= first.maximum()) {
                    throw invalid("Les niveaux « " + first.name() + " » et « " + second.name()
                            + " » ont des plages de points qui se chevauchent.");
                }
            }
        }
    }

    /**
     * Copie les listes de blocs en inversant éventuellement l'ordre des niveaux.
     * @param blocksByLevel blocs regroupés par niveau
     * @param reverseOrder indique si l'ordre des niveaux doit être inversé
     * @return listes de blocs dans l'ordre demandé
     */
    private static List<List<String>> reorderLevels(List<List<String>> blocksByLevel, boolean reverseOrder) {
        List<List<String>> ordered = new ArrayList<>(blocksByLevel);
        if (reverseOrder) Collections.reverse(ordered);
        return ordered;
    }

    /**
     * Sépare la région du nom du critère en ignorant une éventuelle ligne de note régionale.
     * @param value texte de la cellule du critère
     * @return tableau contenant la région, éventuellement vide, puis le nom du critère
     */
    private static String[] parseCriterion(String value) {
        String label = value.lines().map(String::trim)
                .filter(line -> !line.isEmpty() && !line.startsWith("Points de la région :"))
                .reduce((first, second) -> second)
                .orElse("");
        int separator = label.lastIndexOf(" — ");
        if (separator < 0) return new String[]{"", label};
        return new String[]{label.substring(0, separator).trim(), label.substring(separator + 3).trim()};
    }

    /**
     * Lit la pondération à droite de la barre dans la colonne de points.
     * @param value texte de la cellule de points
     * @return texte après la dernière barre, ou texte entier si elle est absente
     */
    private static String weightCell(String value) {
        int separator = value.lastIndexOf('/');
        if (separator < 0) return value.trim();
        return value.substring(separator + 1).trim();
    }

    /**
     * Lit une pondération d'indicateur facultative dans la colonne « Points ».
     * @param value texte de la cellule de points
     * @return pondération numérique, ou {@code null} si elle n'est pas renseignée
     */
    private static Double optionalPoints(String value) {
        String points = weightCell(value);
        if (points.isBlank() || points.equals("—") || points.equals("-")) return null;
        double result = parseNumber(points, "pondération d'un indicateur");
        if (result < 0) throw invalid("La pondération d'un indicateur doit être un nombre positif ou nul.");
        return result;
    }

    /**
     * Lit le mode conservé dans les documents DOCX exportés par l'application.
     * @param value texte contenant éventuellement le marqueur de mode
     * @return mode trouvé, ou {@code null} en l'absence de marqueur
     */
    private static String pointsMode(String value) {
        for (String line : value.split("\\R")) {
            Matcher mode = Pattern.compile("^Mode de points : (CRITERE|INDICATEUR)$").matcher(line.trim());
            if (mode.matches()) return mode.group(1);
        }
        return null;
    }

    /**
     * Supprime le marqueur de mode avant d'analyser les indicateurs structurés.
     * @param value texte pouvant contenir le marqueur
     * @return texte sans la ligne du marqueur
     */
    private static String withoutPointsMode(String value) {
        return value.lines().filter(line -> !line.trim().matches("^Mode de points : (CRITERE|INDICATEUR)$"))
                .reduce((first, second) -> first + "\n" + second).orElse("");
    }

    /**
     * Lit le texte visible d'un indicateur exporté avec ses métadonnées de grille.
     * @param value texte contenant l'indicateur et ses métadonnées
     * @return texte visible de l'indicateur
     */
    private static String indicatorText(String value) {
        StringBuilder text = new StringBuilder();
        for (String line : withoutPointsMode(value).split("\\R", -1)) {
            Matcher indicator = Pattern.compile("^Indicateur \\d+ :(?: ?(.*))$").matcher(line);
            text.append(text.length() == 0 ? "" : "\n")
                    .append(indicator.matches() ? indicator.group(1) : line);
        }
        return text.toString().trim();
    }

    /**
     * Lit les textes descriptifs d'une colonne de niveau en ignorant les cellules vides.
     * @param value texte de la cellule de niveau
     * @return textes des blocs non vides
     */
    private static List<String> parseBlocks(String value) {
        List<String> blocks = new ArrayList<>();
        for (String line : value.split("\\R")) {
            String block = line.trim();
            if (!block.isEmpty() && !block.equals("—") && !block.equals("-")) blocks.add(block);
        }
        return blocks;
    }

    /**
     * Découpe une cellule en séries séparées par une ligne vide, puis en blocs par ligne.
     * @param value texte de la cellule
     * @return listes de blocs regroupés par série
     */
    private static List<List<String>> parseBlockSeries(String value) {
        String content = value.trim();
        if (content.isEmpty()) return List.of(List.of());
        List<List<String>> series = new ArrayList<>();
        for (String group : content.split("(?:\\R[\\t ]*){2,}")) {
            if (!group.isBlank()) series.add(parseBlocks(group));
        }
        return series.isEmpty() ? List.of(List.of()) : series;
    }

    /**
     * Lit les textes descriptifs d'une cellule de série, en ignorant les marqueurs de cellule vide.
     * @param cell cellule du document Word
     * @return textes des blocs non vides
     */
    private static List<String> parseSeriesBlocks(XWPFTableCell cell) {
        List<String> blocks = new ArrayList<>();
        for (XWPFParagraph paragraph : cell.getParagraphs()) {
            String block = paragraph.getText().trim();
            if (!block.isEmpty() && !block.equals("—") && !block.equals("-")) blocks.add(block);
        }
        return blocks;
    }

    /**
     * Lit les commentaires exportés en associant leurs pertes à leurs textes, même sur plusieurs lignes.
     * @param value texte de la cellule des commentaires
     * @return commentaires extraits et leurs pertes
     */
    private static List<Comment> parseComments(String value) {
        List<Comment> comments = new ArrayList<>();
        StringBuilder text = null;
        double loss = 0;
        for (String line : value.split("\\R", -1)) {
            Matcher matcher = COMMENT.matcher(line.trim());
            if (matcher.matches()) {
                if (text != null) comments.add(new Comment(text.toString(), loss));
                loss = Math.abs(parseNumber(matcher.group(1), "perte d'un commentaire"));
                text = new StringBuilder(matcher.group(2));
            } else if (text != null) {
                text.append('\n').append(line);
            } else if (!line.isBlank() && !line.trim().equals("—")) {
                throw invalid("Commentaire invalide : chaque commentaire doit commencer par sa perte entre "
                        + "parenthèses, par exemple « (2) Justification manquante ».");
            }
        }
        if (text != null) comments.add(new Comment(text.toString(), loss));
        return comments;
    }

    /**
     * Convertit un nombre exporté avec un point ou une virgule décimale.
     * @param value texte numérique à convertir
     * @param field description du champ pour le message d'erreur
     * @return valeur numérique finie
     */
    private static double parseNumber(String value, String field) {
        try {
            double result = Double.parseDouble(value.trim().replace(',', '.'));
            if (Double.isFinite(result)) return result;
        } catch (NumberFormatException ignored) {
        }
        throw invalid("Valeur numérique invalide pour " + field + " : " + value);
    }

    /**
     * Normalise les retours de ligne et espaces pour analyser les libellés de colonnes.
     * @param value texte à normaliser
     * @return texte dont les espaces consécutifs sont regroupés
     */
    private static String normalize(String value) {
        return value.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    /**
     * Conserve les séparations entre paragraphes d'une cellule DOCX.
     * @param cell cellule du document Word
     * @return texte des paragraphes séparés par des retours de ligne
     */
    private static String cellText(XWPFTableCell cell) {
        return cell.getParagraphs().stream().map(XWPFParagraph::getText)
                .reduce((first, second) -> first + "\n" + second).orElse("");
    }

    /**
     * Conserve les retours de ligne des indicateurs en supprimant les lignes vides.
     * @param value texte à normaliser
     * @return lignes non vides élaguées et séparées par des retours de ligne
     */
    private static String normalizeLines(String value) {
        return value.lines().map(String::trim).filter(line -> !line.isEmpty())
                .reduce((first, second) -> first + "\n" + second).orElse("");
    }

    /**
     * Construit une erreur explicite pour tout document qui ne peut pas être importé.
     * @param message description du problème d'importation
     * @return exception portant le message fourni
     */
    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
