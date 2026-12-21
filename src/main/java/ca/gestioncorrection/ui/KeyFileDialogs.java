package ca.gestioncorrection.ui;

import ca.gestioncorrection.persistence.InstalledKey;
import ca.gestioncorrection.persistence.SourceKey;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Gère les sauvegardes volontaires de clé et leur restauration.
 *
 * @author AI
 */
public final class KeyFileDialogs {
    /** Empêche l'instanciation de cette classe utilitaire. */
    private KeyFileDialogs() {}

    /**
     * Demande confirmation avant d'enregistrer un fichier contenant la clé en clair.
     * @param owner fenêtre propriétaire, ou {@code null} au démarrage
     */
    public static void exportKey(Window owner) {
        Alert warning = alert(owner, Alert.AlertType.WARNING, "Sauvegarder la clé",
                "Le fichier contiendra la clé en clair. Toute personne qui y accède pourra ouvrir la base. "
                        + "Enregistrez-le dans un emplacement protégé, séparément de la base. "
                        + "Choisissez un nouveau fichier : aucun fichier existant ne sera remplacé.",
                ButtonType.OK, ButtonType.CANCEL);
        if (warning.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        FileChooser chooser = chooser("Exporter la clé");
        chooser.setInitialFileName("cle-gestion-correction.txt");
        File destination = chooser.showSaveDialog(owner);
        if (destination == null) return;
        try {
            if (Boolean.getBoolean("gestioncorrection.installed")) {
                InstalledKey.forCurrentUser().exportTo(destination.toPath());
            } else {
                sourceKey().exportTo(destination.toPath());
            }
            alert(owner, Alert.AlertType.INFORMATION, "Clé exportée",
                    "La sauvegarde a été créée. Protégez ce fichier : il contient la clé en clair.",
                    ButtonType.OK).showAndWait();
        } catch (IOException | IllegalArgumentException exception) {
            error(owner, exception);
        }
    }

    /**
     * Restaure une clé absente à partir d'un fichier choisi par l'utilisateur.
     * @param owner fenêtre propriétaire, ou {@code null} au démarrage
     * @return {@code true} si la restauration a réussi
     */
    public static boolean restoreKey(Window owner) {
        File source = chooser("Restaurer la clé").showOpenDialog(owner);
        if (source == null) return false;
        try {
            boolean installed = Boolean.getBoolean("gestioncorrection.installed");
            if (installed) {
                InstalledKey.forCurrentUser().restoreFrom(source.toPath());
            } else {
                sourceKey().restoreFrom(source.toPath());
            }
            alert(owner, Alert.AlertType.INFORMATION, "Clé restaurée",
                    installed ? "La clé a été restaurée dans le coffre du compte courant."
                            : "La clé a été restaurée dans le fichier .env.", ButtonType.OK).showAndWait();
            return true;
        } catch (IOException | IllegalArgumentException exception) {
            error(owner, exception);
            return false;
        }
    }

    /**
     * Désigne la configuration et la base utilisées au lancement depuis les sources.
     * @return gestionnaire de clé associé au fichier et au dossier locaux
     */
    private static SourceKey sourceKey() {
        return new SourceKey(Path.of(".env"), Path.of(System.getProperty("user.home"), ".gestion-correction"));
    }

    /**
     * Limite le sélecteur aux fichiers texte, sans interdire les autres extensions.
     * @param title titre du sélecteur
     * @return sélecteur configuré
     */
    private static FileChooser chooser(String title) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Fichiers texte (*.txt)", "*.txt"),
                new FileChooser.ExtensionFilter("Tous les fichiers", "*.*"));
        return chooser;
    }

    /**
     * Affiche une erreur sans inclure le contenu du fichier ni la clé.
     * @param owner fenêtre propriétaire, ou {@code null}
     * @param exception erreur dont le message sera affiché s'il existe
     */
    private static void error(Window owner, Exception exception) {
        alert(owner, Alert.AlertType.ERROR, "Opération impossible",
                exception.getMessage() == null ? "L'opération a échoué." : exception.getMessage(),
                ButtonType.OK).showAndWait();
    }

    /**
     * Construit un dialogue cohérent avec le thème de l'application.
     * @param owner fenêtre propriétaire, ou {@code null}
     * @param type type d'alerte
     * @param title titre et en-tête du dialogue
     * @param text texte de l'alerte
     * @param buttons boutons proposés
     * @return alerte configurée, non encore affichée
     */
    private static Alert alert(Window owner, Alert.AlertType type, String title, String text, ButtonType... buttons) {
        Alert alert = new Alert(type, text, buttons);
        UiStyles.apply(alert);
        if (owner != null) alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(title);
        return alert;
    }
}
