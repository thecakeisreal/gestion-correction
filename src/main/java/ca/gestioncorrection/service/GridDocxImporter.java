package ca.gestioncorrection.service;

import ca.gestioncorrection.persistence.Database;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lit les grilles DOCX produites par l'exporteur et valide leurs définitions.
 *
 * @author AI
 */
public final class GridDocxImporter {
    private static final Pattern LEVEL_HEADER =
            Pattern.compile("^(.+?)\\s*\\[\\s*(-?\\d+(?:[.,]\\d+)?)\\s*[-–—]\\s*(-?\\d+(?:[.,]\\d+)?)\\s*]$");
    private static final Pattern COMMENT =
            Pattern.compile("^\\((-?\\d+(?:[.,]\\d+)?)\\)\\s*(.*)$");

    /** Niveau de correction avec sa plage de points. */
    public record Level(String name, double minimum, double maximum) {}

    /** Commentaire associé à un critère et sa perte de points. */
    public record Comment(String text, double loss) {}

    /** Critère, indicateur, pondération, blocs associés à chaque niveau et commentaires. */
    public record Criterion(String region, String name, String indicator, double weight,
                            List<List<String>> blocksByLevel, List<Comment> comments) {
        /** Copie les collections afin que la grille importée reste immuable. */
        public Criterion {
            blocksByLevel = blocksByLevel.stream().map(List::copyOf).toList();
            comments = List.copyOf(comments);
        }
    }

    /** Grille complète prête à être enregistrée dans une évaluation. */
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
     * Lit une grille exportée et ignore les sélections ou notes propres à une copie.
     * @param source document DOCX à importer
     * @return définitions des niveaux, critères, blocs et commentaires
     * @throws Exception si le fichier n'est pas une grille reconnue ou contient des données invalides
     */
    public Grid read(Path source) throws Exception {
        try (InputStream input = Files.newInputStream(source);
             XWPFDocument document = new XWPFDocument(input)) {
            String title = document.getParagraphs().stream()
                    .map(paragraph -> paragraph.getText().trim())
                    .filter(text -> !text.isEmpty())
                    .findFirst().orElse("");
            if (!title.startsWith("Grille de correction — ")) {
                throw invalid("Le document ne contient pas une grille de correction exportée.");
            }
            if (document.getTables().isEmpty()) {
                throw invalid("La grille exportée ne contient pas son tableau de critères.");
            }
            return parseTable(document.getTables().get(0));
        }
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
                if (criterion.blocksByLevel().size() != levelIds.size()) {
                    throw invalid("La grille importée n'associe pas ses blocs à tous les niveaux.");
                }
                long criterionId = db.insert(
                        "INSERT INTO critere(evaluation_id,region,nom,indicateur,ponderation) VALUES(?,?,?,?,?)",
                        evaluationId, criterion.region(), criterion.name(),
                        criterion.indicator(), criterion.weight());
                for (int index = 0; index < levelIds.size(); index++) {
                    for (String block : criterion.blocksByLevel().get(index)) {
                        db.insert("INSERT INTO bloc(critere_id,niveau_id,texte) VALUES(?,?,?)",
                                criterionId, levelIds.get(index), block);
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

    /** Supprime les éléments de grille et les notes qui ne peuvent pas être conservés au remplacement. */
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
                + "AND (cible LIKE 'C:%' OR cible LIKE 'R:%')", evaluationId);
        db.execute("DELETE FROM bloc WHERE critere_id IN "
                + "(SELECT id FROM critere WHERE evaluation_id=?)", evaluationId);
        db.execute("DELETE FROM critere WHERE evaluation_id=?", evaluationId);
        db.execute("DELETE FROM niveau WHERE evaluation_id=?", evaluationId);
    }

    /** Analyse les en-têtes et les lignes du tableau de grille. */
    private Grid parseTable(XWPFTable table) {
        List<XWPFTableRow> rows = table.getRows();
        if (rows.isEmpty()) throw invalid("Le tableau de la grille est vide.");
        List<XWPFTableCell> headers = rows.get(0).getTableCells();
        if (headers.size() < 4
                || !normalize(cellText(headers.get(0))).equals("Critère")
                || !normalize(cellText(headers.get(1))).equals("Indicateur")
                || !normalize(cellText(headers.get(2))).startsWith("Points")
                || !normalize(cellText(headers.get(headers.size() - 1))).equals("Commentaire")) {
            throw invalid("Le tableau ne correspond pas au format d'exportation des grilles.");
        }

        List<Level> levels = new ArrayList<>();
        for (int column = 3; column < headers.size() - 1; column++) {
            levels.add(parseLevel(cellText(headers.get(column))));
        }
        validateLevels(levels);

        List<Criterion> criteria = new ArrayList<>();
        for (int index = 1; index < rows.size(); index++) {
            List<XWPFTableCell> cells = rows.get(index).getTableCells();
            if (cells.size() != headers.size()) {
                throw invalid("Une ligne de critère ne contient pas le nombre attendu de colonnes.");
            }
            String[] identity = parseCriterion(cellText(cells.get(0)));
            String indicator = normalizeLines(cellText(cells.get(1)));
            double weight = parseNumber(weightCell(cellText(cells.get(2))), "pondération");
            if (identity[1].isBlank() || indicator.isBlank() || weight < 0) {
                throw invalid("Un critère doit avoir un nom, un indicateur et une pondération valide.");
            }
            List<List<String>> blocks = new ArrayList<>();
            for (int column = 3; column < headers.size() - 1; column++) {
                blocks.add(parseBlocks(cellText(cells.get(column))));
            }
            List<Comment> comments = parseComments(cellText(cells.get(cells.size() - 1)));
            criteria.add(new Criterion(identity[0], identity[1], indicator, weight, blocks, comments));
        }
        return new Grid(levels, criteria);
    }

    /** Analyse un en-tête de niveau sous la forme « nom [minimum – maximum] ». */
    private static Level parseLevel(String header) {
        Matcher matcher = LEVEL_HEADER.matcher(normalize(header));
        if (!matcher.matches() || matcher.group(1).isBlank()) {
            throw invalid("Un niveau ne respecte pas le format « nom [minimum – maximum] ».");
        }
        double minimum = parseNumber(matcher.group(2), "minimum du niveau");
        double maximum = parseNumber(matcher.group(3), "maximum du niveau");
        if (minimum > maximum) throw invalid("La plage d'un niveau est inversée.");
        return new Level(matcher.group(1).trim(), minimum, maximum);
    }

    /** Refuse les plages de niveaux qui se chevauchent. */
    private static void validateLevels(List<Level> levels) {
        for (int left = 0; left < levels.size(); left++) {
            for (int right = left + 1; right < levels.size(); right++) {
                Level first = levels.get(left);
                Level second = levels.get(right);
                if (first.minimum() <= second.maximum() && second.minimum() <= first.maximum()) {
                    throw invalid("Les plages des niveaux importés se chevauchent.");
                }
            }
        }
    }

    /** Sépare la région du nom du critère en ignorant une éventuelle ligne de note régionale. */
    private static String[] parseCriterion(String value) {
        String label = value.lines().map(String::trim)
                .filter(line -> !line.isEmpty() && !line.startsWith("Points de la région :"))
                .reduce((first, second) -> second)
                .orElse("");
        int separator = label.lastIndexOf(" — ");
        if (separator < 0) return new String[]{"", label};
        return new String[]{label.substring(0, separator).trim(), label.substring(separator + 3).trim()};
    }

    /** Lit la pondération à droite de la barre dans la colonne de points. */
    private static String weightCell(String value) {
        int separator = value.lastIndexOf('/');
        if (separator < 0) throw invalid("La colonne de points ne contient pas la pondération du critère.");
        return value.substring(separator + 1).trim();
    }

    /** Lit les textes descriptifs d'une colonne de niveau en ignorant les cellules vides. */
    private static List<String> parseBlocks(String value) {
        List<String> blocks = new ArrayList<>();
        for (String line : value.split("\\R")) {
            String block = line.trim();
            if (!block.isEmpty() && !block.equals("—")) blocks.add(block);
        }
        return blocks;
    }

    /** Lit les commentaires exportés en associant leurs pertes à leurs textes, même sur plusieurs lignes. */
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
                throw invalid("Un commentaire ne contient pas sa perte au format exporté.");
            }
        }
        if (text != null) comments.add(new Comment(text.toString(), loss));
        return comments;
    }

    /** Convertit un nombre exporté avec un point ou une virgule décimale. */
    private static double parseNumber(String value, String field) {
        try {
            double result = Double.parseDouble(value.trim().replace(',', '.'));
            if (Double.isFinite(result)) return result;
        } catch (NumberFormatException ignored) {
        }
        throw invalid("Valeur numérique invalide pour " + field + " : " + value);
    }

    /** Normalise les retours de ligne et espaces pour analyser les libellés de colonnes. */
    private static String normalize(String value) {
        return value.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    /** Conserve les séparations entre paragraphes d'une cellule DOCX. */
    private static String cellText(XWPFTableCell cell) {
        return cell.getParagraphs().stream().map(XWPFParagraph::getText)
                .reduce((first, second) -> first + "\n" + second).orElse("");
    }

    /** Conserve les retours de ligne des indicateurs en supprimant les lignes vides. */
    private static String normalizeLines(String value) {
        return value.lines().map(String::trim).filter(line -> !line.isEmpty())
                .reduce((first, second) -> first + "\n" + second).orElse("");
    }

    /** Construit une erreur explicite pour tout document qui ne peut pas être importé. */
    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
