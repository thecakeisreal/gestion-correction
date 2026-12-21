package ca.gestioncorrection;

import ca.gestioncorrection.persistence.InstalledKey;

import javax.swing.JOptionPane;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.util.Arrays;

/**
 * Distingue l'initialisation de l'installation du lancement JavaFX normal.
 *
 * @author AI
 */
public final class Launcher {
    /** Empêche l'instanciation de cette classe utilitaire. */
    private Launcher() {}

    /**
     * Initialise le coffre uniquement à la demande de l'installateur.
     * @param args arguments du lanceur
     */
    public static void main(String[] args) {
        if (Arrays.equals(args, new String[]{"--initialize-installed-key"})) {
            if (!Boolean.getBoolean("gestioncorrection.installed")) {
                throw new IllegalStateException("L'initialisation nécessite le lanceur installé.");
            }
            try {
                InstalledKey.forCurrentUser().initialize();
            } catch (IOException | IllegalArgumentException exception) {
                String message = "L'initialisation du coffre a échoué : " + exception.getMessage();
                System.err.println(message);
                if (!GraphicsEnvironment.isHeadless()) {
                    JOptionPane.showMessageDialog(null, message, "Installation impossible", JOptionPane.ERROR_MESSAGE);
                }
                System.exit(1);
            }
            return;
        }
        Main.main(args);
    }
}
