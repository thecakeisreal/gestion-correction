package ca.gestioncorrection.service;

import ca.gestioncorrection.persistence.Database;

import org.apache.poi.xwpf.usermodel.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STPageOrientation;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Exporte les données de correction enregistrées en DOCX sans recalculer les points.
 *
 * @author AI
 */
public final class DocxExporter {
    private final Database db;
    /**
     * Initialise l'exporteur avec la base contenant les grilles et corrections.
     * @param db base de données locale
     */
    public DocxExporter(Database db) { this.db = db; }

    /**
     * Produit le nom du document à partir du nom et du prénom de l'étudiant.
     * @param nom nom de famille
     * @param prenom prénom
     * @return nom de fichier DOCX compatible avec les restrictions appliquées sous Windows
     * @throws IllegalArgumentException si un nom est vide ou contient un caractère interdit
     */
    public static String filename(String nom, String prenom) {
        if (nom.isBlank() || prenom.isBlank()) throw new IllegalArgumentException("Le nom et le prénom sont requis pour exporter.");
        String base = nom.trim() + ", " + prenom.trim();
        return filename(base);
    }

    /**
     * Produit le nom du document à partir de l'identité, ou du dossier si elle est incomplète.
     * @param copy ligne SQLite de la copie
     * @return nom de fichier DOCX compatible avec les restrictions appliquées sous Windows
     * @throws IllegalArgumentException si le nom retenu est vide ou contient un caractère interdit
     */
    public static String filename(Map<String, Object> copy) {
        String nom = Objects.toString(copy.get("nom"), "").trim();
        String prenom = Objects.toString(copy.get("prenom"), "").trim();
        return nom.isBlank() || prenom.isBlank()
                ? filename(Objects.toString(copy.get("dossier"), "").trim())
                : filename(nom, prenom);
    }

    private static String filename(String base) {
        if (base.isBlank()) throw new IllegalArgumentException("Le nom de la copie ou de son dossier est requis pour exporter.");
        if (base.matches(".*[<>:\"/\\\\|?*\\p{Cntrl}].*") || base.endsWith(".") || base.endsWith(" "))
            throw new IllegalArgumentException("Le nom ou le dossier contient un caractère interdit dans un nom de fichier Windows.");
        return base + ".docx";
    }

    /**
     * Écrit la grille complète ou, en cas de plagiat, uniquement le signalement et la note zéro,
     * en remplaçant le document de destination s'il existe déjà.
     * @param evaluation ligne SQLite de l'évaluation, incluant son dossier d'export
     * @param copy ligne SQLite de la copie, incluant son nom et son prénom
     * @return chemin du document créé
     * @throws Exception si les données, le dossier ou l'écriture du document sont invalides
     */
    public Path export(Map<String, Object> evaluation, Map<String, Object> copy) throws Exception {
        Path targetDir = CopyFileService.directory(evaluation.get("exports").toString());
        Path target = targetDir.resolve(filename(copy));
        long evalId = ((Number) evaluation.get("id")).longValue();
        long copyId = ((Number) copy.get("id")).longValue();
        List<Map<String, Object>> savedCopies = db.query(
                "SELECT plagiat FROM copie WHERE id=? AND evaluation_id=?", copyId, evalId);
        if (savedCopies.isEmpty()) throw new IllegalArgumentException("La copie de cette évaluation est introuvable.");
        boolean plagiarism = ((Number) savedCopies.get(0).get("plagiat")).intValue() != 0;
        Path temp = Files.createTempFile(targetDir, ".grille-", ".tmp");
        try {
            try (XWPFDocument doc = new XWPFDocument()) {
                setLandscape(doc);
                if (plagiarism) {
                    line(doc, "Plagiat", true);
                    line(doc, "Note totale : 0 points", true);
                } else {
                    writeGradedDocument(doc, evaluation, evalId, copyId);
                }
                try (OutputStream out = Files.newOutputStream(temp)) { doc.write(out); }
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            return target;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * Exporte les définitions de la grille sans notes, choix ni déductions de copie.
     * @param evaluation ligne SQLite de l'évaluation
     * @param destination fichier DOCX de destination
     * @return chemin du document créé
     * @throws Exception si la destination ou la grille est invalide
     */
    public Path exportEmptyGrid(Map<String, Object> evaluation, Path destination) throws Exception {
        Path target = destination.toAbsolutePath().normalize();
        Path targetDir = target.getParent();
        if (targetDir == null || !Files.isDirectory(targetDir)) {
            throw new IllegalArgumentException("Le dossier de destination doit exister.");
        }
        Path temp = Files.createTempFile(targetDir, ".grille-vide-", ".tmp");
        try {
            try (XWPFDocument doc = new XWPFDocument()) {
                setLandscape(doc);
                writeEmptyGridDocument(doc, evaluation, ((Number) evaluation.get("id")).longValue());
                try (OutputStream out = Files.newOutputStream(temp)) { doc.write(out); }
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            return target;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Écrit la grille et la note calculée d'une copie sans signalement de plagiat. */
    private void writeGradedDocument(XWPFDocument doc, Map<String, Object> evaluation,
                                     long evalId, long copyId) throws Exception {
        line(doc, "Grille de correction — " + evaluation.get("nom"), true);
        List<Map<String, Object>> courses = db.query(
                "SELECT nom FROM cours WHERE id=?", evaluation.get("cours_id"));
        if (courses.isEmpty()) {
            throw new IllegalArgumentException("Le cours associé à cette évaluation est introuvable.");
        }
        line(doc, "Cours : " + text(courses.get(0), "nom"), false);
        List<Map<String, Object>> criteria = db.query("SELECT * FROM critere WHERE evaluation_id=? ORDER BY region, id", evalId);
        List<Map<String, Object>> levels = db.query(
                "SELECT * FROM niveau WHERE evaluation_id=? ORDER BY minimum, id", evalId);
        if (criteria.isEmpty()) line(doc, "Aucun critère défini.", false);
        writeTable(doc, criteria, levels, copyId, false);
        Map<String, Object> criterionTotal = db.query(
                "SELECT COALESCE(SUM(CASE WHEN c.mode_points='INDICATEUR' THEN "
                        + "COALESCE((SELECT SUM(n.points) FROM note n JOIN indicateur i "
                        + "ON n.cible='I:'||c.id||':'||i.id WHERE n.copie_id=? "
                        + "AND i.critere_id=COALESCE(c.rubrique_id,c.id)),0) "
                        + "ELSE COALESCE((SELECT n.points FROM note n WHERE n.copie_id=? "
                        + "AND n.cible='C:'||c.id),0) END),0) total "
                        + "FROM critere c WHERE c.evaluation_id=?",
                copyId, copyId, evalId).get(0);
        BigDecimal total = new BigDecimal(criterionTotal.get("total").toString());
        List<String> deductions = new ArrayList<>();
        for (Map<String, Object> deduction : db.query(
                "SELECT d.texte,d.perte,dc.perte_override FROM deduction_choisie dc "
                        + "JOIN deduction d ON d.id=dc.deduction_id "
                        + "WHERE dc.copie_id=? ORDER BY d.id", copyId)) {
            Object loss = deduction.get("perte_override") == null
                    ? deduction.get("perte") : deduction.get("perte_override");
            BigDecimal amount = new BigDecimal(loss.toString());
            total = total.subtract(amount);
            deductions.add(formatLoss(amount) + " " + text(deduction, "texte"));
        }
        line(doc, "Déductions : " + (deductions.isEmpty() ? "0" : String.join("; ", deductions)), false);
        line(doc, "Note totale : " + formatNumber(total) + " points", true);
    }

    /** Écrit le modèle de grille sans données propres à une copie. */
    private void writeEmptyGridDocument(XWPFDocument doc, Map<String, Object> evaluation,
                                        long evalId) throws Exception {
        line(doc, "Grille de correction — " + evaluation.get("nom"), true);
        List<Map<String, Object>> courses = db.query(
                "SELECT nom FROM cours WHERE id=?", evaluation.get("cours_id"));
        if (courses.isEmpty()) {
            throw new IllegalArgumentException("Le cours associé à cette évaluation est introuvable.");
        }
        line(doc, "Cours : " + text(courses.get(0), "nom"), false);
        List<Map<String, Object>> criteria = db.query(
                "SELECT * FROM critere WHERE evaluation_id=? ORDER BY region,id", evalId);
        List<Map<String, Object>> levels = db.query(
                "SELECT * FROM niveau WHERE evaluation_id=? ORDER BY minimum,id", evalId);
        if (criteria.isEmpty()) line(doc, "Aucun critère défini.", false);
        writeTable(doc, criteria, levels, 0, true);
    }

    /** Écrit une ligne par critère, avec une colonne pour chaque niveau et une pour les commentaires. */
    private void writeTable(XWPFDocument doc, List<Map<String, Object>> criteria,
                            List<Map<String, Object>> levels, long copyId, boolean emptyGrid) throws Exception {
        List<String> headers = new ArrayList<>(List.of("Critère", "Indicateur", "Points\n(obtenus / pondération)"));
        for (Map<String, Object> level : levels) {
            String range = level.get("minimum") == null || level.get("maximum") == null ? ""
                    : "\n[" + formatNumber(level.get("minimum")) + " – "
                            + formatNumber(level.get("maximum")) + "]";
            headers.add(Objects.toString(level.get("nom"), "") + range);
        }
        headers.add("Commentaire");

        XWPFTable table = doc.createTable(1, headers.size());
        table.setWidth("100%");
        table.setTableAlignment(TableRowAlign.CENTER);
        ensureCellCount(table.getRow(0), headers.size());
        setColumnWidths(table, levels.size());
        for (int column = 0; column < headers.size(); column++) {
            XWPFTableCell cell = table.getRow(0).getCell(column);
            cell.setColor("D9EAF7");
            setCellText(cell, headers.get(column), true);
        }

        String lastRegion = null;
        for (Map<String, Object> criterion : criteria) {
            long criterionId = ((Number) criterion.get("id")).longValue();
            List<Map<String, Object>> indicators = db.query(
                    "SELECT * FROM indicateur WHERE critere_id=? ORDER BY ordre,id",
                    rubricId(criterion));
            if (indicators.isEmpty()) {
                throw new IllegalStateException("Le critère ne contient aucun indicateur.");
            }
            String region = Objects.toString(criterion.get("region"), "");
            String criterionLabel = text(criterion, "nom");
            if (!region.isBlank()) {
                criterionLabel = region + " — " + criterionLabel;
                if (!emptyGrid && !region.equals(lastRegion)) {
                    criterionLabel = "Points de la région : " + score(copyId, "R:" + region)
                            + "\n" + criterionLabel;
                }
            }
            lastRegion = region;
            Set<Long> selected = new HashSet<>();
            if (!emptyGrid) {
                for (Map<String, Object> choice : db.query(
                        "SELECT bloc_id FROM choix WHERE copie_id=? AND critere_id=?", copyId, criterionId)) {
                    selected.add(((Number) choice.get("bloc_id")).longValue());
                }
            }
            List<String> comments = new ArrayList<>();
            if (emptyGrid) {
                for (Map<String, Object> comment : db.query(
                        "SELECT texte,perte FROM commentaire WHERE critere_id=? ORDER BY id",
                        rubricId(criterion))) {
                    comments.add(formatLoss(comment.get("perte")) + " " + text(comment, "texte"));
                }
            } else {
                for (Map<String, Object> comment : db.query(
                        "SELECT c.texte,c.perte,cc.perte_override FROM commentaire_choisi cc "
                                + "JOIN commentaire c ON c.id=cc.commentaire_id "
                                + "WHERE cc.copie_id=? AND cc.critere_id=? AND c.critere_id=? ORDER BY c.id",
                        copyId, criterionId, rubricId(criterion))) {
                    Object override = comment.get("perte_override");
                    Object loss = override == null ? comment.get("perte") : override;
                    comments.add(formatLoss(loss) + " " + text(comment, "texte"));
                }
            }
            List<XWPFTableRow> criterionRows = new ArrayList<>();
            boolean indicatorPoints = "INDICATEUR".equals(text(criterion, "mode_points"))
                    && indicators.stream().anyMatch(indicator -> indicator.get("ponderation") != null);
            for (int indicatorIndex = 0; indicatorIndex < indicators.size(); indicatorIndex++) {
                Map<String, Object> indicator = indicators.get(indicatorIndex);
                List<Map<String, Object>> series = db.query(
                        "SELECT * FROM serie_bloc WHERE indicateur_id=? ORDER BY ordre,id",
                        indicator.get("id"));
                if (series.isEmpty()) {
                    throw new IllegalStateException("Un indicateur doit contenir au moins une série de blocs.");
                }
                for (int seriesIndex = 0; seriesIndex < series.size(); seriesIndex++) {
                    Map<String, Object> seriesDefinition = series.get(seriesIndex);
                    XWPFTableRow row = table.createRow();
                    ensureCellCount(row, headers.size());
                    boolean firstCriterionRow = criterionRows.isEmpty();
                    setCellText(row.getCell(0), firstCriterionRow ? criterionLabel : "", false);
                    setIndicatorCell(row.getCell(1), indicator, seriesIndex == 0);
                    setVerticalMerge(row.getCell(1), seriesIndex == 0);
                    String points = indicatorPoints
                            ? seriesIndex == 0
                                    ? indicatorPoints(copyId, criterionId, criterion, indicator,
                                            indicatorIndex, emptyGrid)
                                    : ""
                            : firstCriterionRow
                                    ? emptyGrid ? "— / " + formatNumber(criterion.get("ponderation"))
                                            : criterionPoints(copyId, criterionId, criterion)
                                    : "";
                    setCellText(row.getCell(2), points, false);
                    if (indicatorPoints) setVerticalMerge(row.getCell(2), seriesIndex == 0);
                    Map<Long, List<Map<String, Object>>> blocksByLevel = new HashMap<>();
                    for (Map<String, Object> block : db.query(
                            "SELECT b.*,n.minimum FROM bloc b JOIN niveau n ON n.id=b.niveau_id "
                                    + "WHERE b.serie_id=? ORDER BY n.minimum,b.id",
                            seriesDefinition.get("id"))) {
                        long levelId = ((Number) block.get("niveau_id")).longValue();
                        blocksByLevel.computeIfAbsent(levelId, key -> new ArrayList<>()).add(block);
                    }
                    for (int index = 0; index < levels.size(); index++) {
                        long levelId = ((Number) levels.get(index).get("id")).longValue();
                        setSeriesLevelCell(row.getCell(index + 3),
                                blocksByLevel.getOrDefault(levelId, List.of()), selected);
                    }
                    setCellText(row.getCell(headers.size() - 1),
                            firstCriterionRow ? String.join("\n", comments) : "", false);
                    setColumnWidths(row, levels.size());
                    criterionRows.add(row);
                }
            }
            if (criterionRows.size() > 1) {
                int[] mergedColumns = indicatorPoints
                        ? new int[]{0, headers.size() - 1}
                        : new int[]{0, 2, headers.size() - 1};
                for (int column : mergedColumns) {
                    for (int rowIndex = 0; rowIndex < criterionRows.size(); rowIndex++) {
                        XWPFTableCell cell = criterionRows.get(rowIndex).getCell(column);
                        setVerticalMerge(cell, rowIndex == 0);
                    }
                }
            }
        }
    }

    /** Applique une largeur proportionnelle à chaque colonne de la grille. */
    private static void setColumnWidths(XWPFTable table, int levelCount) {
        int[] weights = columnWeights(levelCount);
        int total = 0;
        for (int weight : weights) total += weight;
        for (XWPFTableRow row : table.getRows()) {
            ensureCellCount(row, weights.length);
            setColumnWidths(row, weights, total);
        }
    }

    private static void setColumnWidths(XWPFTableRow row, int levelCount) {
        int[] weights = columnWeights(levelCount);
        int total = 0;
        for (int weight : weights) total += weight;
        setColumnWidths(row, weights, total);
    }

    private static int[] columnWeights(int levelCount) {
        int[] weights = new int[levelCount + 4];
        weights[0] = 3;
        weights[1] = 3;
        weights[2] = 2;
        for (int index = 0; index < levelCount; index++) weights[index + 3] = 3;
        weights[weights.length - 1] = 4;
        return weights;
    }

    private static void setColumnWidths(XWPFTableRow row, int[] weights, int total) {
        for (int column = 0; column < weights.length; column++) {
            row.getCell(column).setWidth(String.format(Locale.ROOT, "%.2f%%", weights[column] * 100.0 / total));
        }
    }

    /** Aligne chaque ligne exportée sur le nombre de colonnes défini par l'en-tête. */
    private static void ensureCellCount(XWPFTableRow row, int columnCount) {
        while (row.getTableCells().size() < columnCount) row.addNewTableCell();
        while (row.getTableCells().size() > columnCount) row.removeCell(row.getTableCells().size() - 1);
    }

    /** Remplace le contenu d'une cellule et conserve les retours à la ligne. */
    private static void setCellText(XWPFTableCell cell, String text, boolean bold) {
        clearCell(cell);
        addCellParagraph(cell, text, bold, false);
    }

    private static void setIndicatorCell(XWPFTableCell cell, Map<String, Object> indicator,
                                         boolean firstSeries) {
        clearCell(cell);
        if (firstSeries) addCellParagraph(cell, text(indicator, "texte"), false, false);
    }

    /** Marque une cellule comme départ ou continuation d'une fusion verticale Word. */
    private static void setVerticalMerge(XWPFTableCell cell, boolean first) {
        CTTcPr properties = cell.getCTTc().isSetTcPr()
                ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
        properties.addNewVMerge().setVal(first ? STMerge.RESTART : STMerge.CONTINUE);
    }

    /** Ajoute les seuls textes des blocs d'une série et met en évidence les choix enregistrés. */
    private static void setSeriesLevelCell(XWPFTableCell cell, List<Map<String, Object>> blocks,
                                           Set<Long> selected) {
        clearCell(cell);
        if (blocks.isEmpty()) {
            addCellParagraph(cell, "—", false, false);
            return;
        }
        boolean hasSelection = false;
        for (Map<String, Object> block : blocks) {
            boolean chosen = selected.contains(((Number) block.get("id")).longValue());
            hasSelection |= chosen;
            addCellParagraph(cell, text(block, "texte"), chosen, chosen);
        }
        if (hasSelection) cell.setColor("FFF2CC");
    }

    private static void clearCell(XWPFTableCell cell) {
        for (int index = cell.getParagraphs().size() - 1; index >= 0; index--) {
            cell.removeParagraph(index);
        }
    }

    private static void addCellParagraph(XWPFTableCell cell, String text, boolean bold, boolean highlight) {
        XWPFRun run = cell.addParagraph().createRun();
        run.setBold(bold);
        run.setFontSize(10);
        if (highlight) run.setTextHighlightColor("yellow");
        String[] lines = text.split("\\R", -1);
        for (int index = 0; index < lines.length; index++) {
            if (index > 0) run.addBreak();
            run.setText(lines[index]);
        }
    }

    private String criterionPoints(long copyId, long criterionId, Map<String, Object> criterion)
            throws Exception {
        long rubricId = rubricId(criterion);
        List<Map<String, Object>> points = db.query(
                "SELECT COALESCE(SUM(n.points),0) total,COUNT(n.cible) entered,COUNT(i.id) indicators "
                        + "FROM indicateur i LEFT JOIN note n ON n.copie_id=? "
                        + "AND n.cible='I:'||?||':'||i.id WHERE i.critere_id=?",
                copyId, criterionId, rubricId);
        String earned;
        if ("INDICATEUR".equals(text(criterion, "mode_points"))) {
            Map<String, Object> row = points.get(0);
            earned = ((Number) row.get("entered")).intValue() == 0
                    ? "—" : formatNumber(row.get("total"));
        } else {
            List<Map<String, Object>> criterionNote = db.query(
                    "SELECT points FROM note WHERE copie_id=? AND cible=?", copyId, "C:" + criterionId);
            earned = criterionNote.isEmpty() ? "—" : formatNumber(criterionNote.get(0).get("points"));
        }
        return earned + " / " + formatNumber(criterion.get("ponderation"));
    }

    /** Exporte la note et le maximum propres à un indicateur quand ils sont configurés. */
    private String indicatorPoints(long copyId, long criterionId, Map<String, Object> criterion,
                                   Map<String, Object> indicator, int indicatorIndex,
                                   boolean emptyGrid) throws Exception {
        Object maximum = indicator.get("ponderation");
        if (maximum == null) {
            if (indicatorIndex > 0) return "";
            return emptyGrid ? "— / " + formatNumber(criterion.get("ponderation"))
                    : criterionPoints(copyId, criterionId, criterion);
        }
        String earned = emptyGrid ? "—" : score(copyId,
                "I:" + criterionId + ":" + indicator.get("id"));
        return (earned.equals("non saisis") ? "—" : earned) + " / " + formatNumber(maximum);
    }

    /** Retourne le critère propriétaire des indicateurs, séries et commentaires partagés. */
    private static long rubricId(Map<String, Object> criterion) {
        Object linkedId = criterion.get("rubrique_id");
        return linkedId instanceof Number number
                ? number.longValue() : ((Number) criterion.get("id")).longValue();
    }

    /** Configure une page lettre en orientation paysage avec des marges adaptées au tableau. */
    private static void setLandscape(XWPFDocument doc) {
        CTSectPr section = doc.getDocument().getBody().isSetSectPr()
                ? doc.getDocument().getBody().getSectPr() : doc.getDocument().getBody().addNewSectPr();
        CTPageSz pageSize = section.isSetPgSz() ? section.getPgSz() : section.addNewPgSz();
        pageSize.setOrient(STPageOrientation.LANDSCAPE);
        pageSize.setW(BigInteger.valueOf(15840));
        pageSize.setH(BigInteger.valueOf(12240));
        CTPageMar margins = section.isSetPgMar() ? section.getPgMar() : section.addNewPgMar();
        margins.setTop(BigInteger.valueOf(540));
        margins.setBottom(BigInteger.valueOf(540));
        margins.setLeft(BigInteger.valueOf(540));
        margins.setRight(BigInteger.valueOf(540));
    }

    private static String text(Map<String, Object> row, String key) {
        return Objects.toString(row.get(key), "");
    }

    private static String formatLoss(Object loss) {
        return "(" + new BigDecimal(loss.toString()).abs().negate().stripTrailingZeros().toPlainString() + ")";
    }

    private static String formatNumber(Object value) {
        DecimalFormat format = new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(new BigDecimal(value.toString()));
    }

    /** Retourne la note enregistrée pour une région ou un critère, ou indique qu'elle manque. */
    private String score(long copy, String key) throws Exception {
        List<Map<String, Object>> rows = db.query("SELECT points FROM note WHERE copie_id=? AND cible=?", copy, key);
        return rows.isEmpty() ? "non saisis" : formatNumber(rows.get(0).get("points"));
    }

    /** Ajoute un paragraphe au document en conservant les retours à la ligne du texte. */
    private static void line(XWPFDocument doc, String text, boolean bold) {
        XWPFParagraph p = doc.createParagraph();
        XWPFRun run = p.createRun();
        run.setBold(bold);
        run.setFontSize(10);
        String[] lines = text.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) run.addBreak();
            run.setText(lines[i]);
        }
    }
}
