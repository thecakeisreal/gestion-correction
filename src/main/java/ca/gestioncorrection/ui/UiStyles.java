package ca.gestioncorrection.ui;

import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.scene.control.Alert;
import javafx.scene.control.Control;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.util.Duration;

/**
 * Applique la feuille de style commune aux dialogues créés hors de la scène principale.
 *
 * @author AI
 */
public final class UiStyles {
    /** Largeur préférée du texte des alertes. */
    private static final double TEXT_WIDTH = 460;
    /** Hauteur maximale du texte des alertes avant défilement. */
    private static final double MAX_TEXT_HEIGHT = 320;
    /** Largeur maximale des panneaux de dialogue. */
    private static final double MAX_DIALOG_WIDTH = 640;

    /** Empêche l'instanciation de cette classe utilitaire. */
    private UiStyles() {}

    /**
     * Ajoute la feuille de style de l'application au panneau du dialogue.
     * @param pane panneau à mettre en forme
     */
    public static void apply(DialogPane pane) {
        pane.getStylesheets().add(UiStyles.class.getResource("application.css").toExternalForm());
    }

    /**
     * Fait passer à la ligne les longs en-têtes au lieu d'élargir la fenêtre de dialogue.
     * @param pane panneau dont la largeur doit être limitée
     */
    static void limitWidth(DialogPane pane) {
        pane.setMaxWidth(MAX_DIALOG_WIDTH);
    }

    /**
     * Applique la feuille de style et affiche le texte de l'alerte dans une zone qui s'enveloppe.
     * Le contrôle d'origine calcule la hauteur du texte avant son retour à la ligne et le tronque.
     * Le texte reste défilable lorsqu'il dépasse la hauteur raisonnable d'une fenêtre.
     * @param alert alerte dont le texte doit être affiché
     */
    public static void apply(Alert alert) {
        DialogPane pane = alert.getDialogPane();
        apply(pane);
        limitWidth(pane);
        String text = alert.getContentText();
        if (text == null || text.isBlank() || pane.getContent() != null) return;
        Label label = new Label(text);
        label.setWrapText(true);
        label.setPadding(new Insets(0, 10, 0, 10));
        label.setPrefWidth(TEXT_WIDTH);
        label.setMinHeight(Region.USE_PREF_SIZE);
        ScrollPane scroll = new ScrollPane(label) {
            @Override
            protected double computePrefHeight(double width) {
                return Math.min(super.computePrefHeight(width), MAX_TEXT_HEIGHT);
            }
        };
        scroll.getStyleClass().add("dialog-text");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        pane.setContent(scroll);
        pane.setMinHeight(Region.USE_PREF_SIZE);
    }

    /**
     * Rend une infobulle accessible sur le contrôle, y compris au clavier avec F1.
     * @param control contrôle auquel associer l'aide
     * @param text texte de l'infobulle et de l'aide accessible
     */
    static void tooltip(Control control, String text) {
        Tooltip tooltip = new Tooltip(text);
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(360);
        tooltip.setShowDelay(Duration.millis(350));
        control.setTooltip(tooltip);
        control.setAccessibleHelp(text + " Appuyez sur F1 pour afficher l'aide.");
        control.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.F1) return;
            if (tooltip.isShowing()) {
                tooltip.hide();
            } else {
                Point2D location = control.localToScreen(0, control.getHeight());
                if (location != null) tooltip.show(control, location.getX(), location.getY());
            }
            event.consume();
        });
        control.focusedProperty().addListener((observable, oldValue, focused) -> {
            if (!focused) tooltip.hide();
        });
    }
}
