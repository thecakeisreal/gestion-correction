package ca.gestioncorrection.ui;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import javafx.stage.Stage;

import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Applique la couleur du thème à la barre native des fenêtres Windows compatibles.
 *
 * @author AI
 */
public final class WindowTitleBar {
    /** Journal des erreurs d'intégration native. */
    private static final Logger LOGGER = Logger.getLogger(WindowTitleBar.class.getName());
    /** Identifiant DWM de l'attribut de couleur de la barre. */
    private static final int CAPTION_COLOR = 35;
    /** Identifiant DWM de l'attribut de couleur du texte. */
    private static final int TEXT_COLOR = 36;
    /** Valeur DWM demandant le rétablissement de la couleur par défaut. */
    private static final int DEFAULT_COLOR = 0xffffffff;
    /** Couleur indigo au format COLORREF de Windows. */
    private static final int INDIGO = 0x00703d30;
    /** Couleur blanche au format COLORREF de Windows. */
    private static final int WHITE = 0x00ffffff;

    /** Fonctions User32 utilisées pour identifier la fenêtre. */
    interface User32 extends StdCallLibrary {
        /**
         * Recherche une fenêtre de premier niveau par classe et titre.
         * @param className classe de fenêtre, ou {@code null} pour toutes les classes
         * @param title titre recherché
         * @return handle de fenêtre, ou {@code null} si aucune ne correspond
         */
        Pointer FindWindowW(WString className, WString title);
        /**
         * Obtient le thread et le processus propriétaires d'une fenêtre.
         * @param window handle de la fenêtre
         * @param processId emplacement recevant l'identifiant du processus
         * @return identifiant du thread, ou zéro en cas d'échec
         */
        int GetWindowThreadProcessId(Pointer window, IntByReference processId);
    }

    /** Fonction DWM utilisée pour définir les couleurs de fenêtre. */
    interface DwmApi extends StdCallLibrary {
        /**
         * Définit un attribut de fenêtre auprès de DWM.
         * @param window handle de la fenêtre
         * @param attribute identifiant de l'attribut
         * @param value pointeur vers la valeur de l'attribut
         * @param size taille en octets de la valeur
         * @return code HRESULT, zéro en cas de succès
         */
        int DwmSetWindowAttribute(Pointer window, int attribute, IntByReference value, int size);
    }

    /** Empêche l'instanciation de cette classe utilitaire. */
    private WindowTitleBar() {}

    /**
     * Colore la barre après l'affichage, sans modifier la décoration native de la fenêtre.
     * @param stage fenêtre déjà affichée
     * @return {@code true} si les couleurs ont été appliquées
     * @throws IllegalStateException si la fenêtre n'est pas affichée sous Windows
     */
    public static boolean apply(Stage stage) {
        if (!System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows")) return false;
        if (!stage.isShowing()) throw new IllegalStateException("La fenêtre doit être affichée.");
        String title = stage.getTitle();
        try {
            User32 user = Native.load("user32", User32.class);
            DwmApi dwm = Native.load("dwmapi", DwmApi.class);
            String temporaryTitle = "gestion-correction-" + UUID.randomUUID();
            stage.setTitle(temporaryTitle);
            Pointer window = user.FindWindowW(null, new WString(temporaryTitle));
            IntByReference processId = new IntByReference();
            if (window == null || user.GetWindowThreadProcessId(window, processId) == 0
                    || Integer.toUnsignedLong(processId.getValue()) != ProcessHandle.current().pid()) {
                LOGGER.warning("Impossible d'identifier la fenêtre pour colorer sa barre de titre.");
                return false;
            }
            int textResult = dwm.DwmSetWindowAttribute(window, TEXT_COLOR, new IntByReference(WHITE), 4);
            if (textResult != 0) {
                LOGGER.warning("La couleur du titre n'est pas prise en charge : " + textResult);
                return false;
            }
            int captionResult = dwm.DwmSetWindowAttribute(window, CAPTION_COLOR, new IntByReference(INDIGO), 4);
            if (captionResult != 0) {
                int resetResult = dwm.DwmSetWindowAttribute(window, TEXT_COLOR, new IntByReference(DEFAULT_COLOR), 4);
                LOGGER.warning("La couleur de la barre de titre n'est pas prise en charge : " + captionResult
                        + (resetResult == 0 ? "" : " ; réinitialisation du texte : " + resetResult));
                return false;
            }
            return true;
        } catch (LinkageError exception) {
            LOGGER.log(Level.WARNING, "Impossible de charger l'intégration de la barre de titre Windows.", exception);
            return false;
        } finally {
            stage.setTitle(title);
        }
    }
}
