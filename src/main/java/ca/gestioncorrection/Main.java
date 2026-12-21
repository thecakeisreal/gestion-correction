package ca.gestioncorrection;

import ca.gestioncorrection.persistence.Database;
import ca.gestioncorrection.persistence.EncryptedDatabase;
import ca.gestioncorrection.persistence.InstalledKey;
import ca.gestioncorrection.ui.MainController;
import ca.gestioncorrection.ui.KeyFileDialogs;
import ca.gestioncorrection.ui.UiStyles;
import ca.gestioncorrection.ui.WindowTitleBar;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.image.Image;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.io.IOException;

/**
 * Démarre l'application JavaFX, ouvre la base locale et charge la vue principale.
 *
 * @author AI
 */
public class Main extends Application {
    /** Base ouverte pour le cycle de vie de l'application. */
    private Database database;

    /** Crée l'application instanciée par JavaFX. */
    public Main() {}

    /**
     * Lance le cycle de vie JavaFX avec les arguments de la commande.
     * @param args arguments transmis à JavaFX
     */
    public static void main(String[] args) {
        launch(args);
    }

    /**
     * Initialise les dépendances et affiche la fenêtre principale.
     * @param stage fenêtre principale fournie par JavaFX
     * @throws Exception si la configuration de l'interface échoue
     */
    @Override
    public void start(Stage stage) throws Exception {
        if (Boolean.getBoolean("gestioncorrection.installed")) {
            while (database == null) {
                try {
                    database = InstalledKey.forCurrentUser().openDatabase();
                } catch (Exception exception) {
                    // Ne divulgue pas la clé si une erreur du pilote inclut une requête chiffrée.
                    String detail = exception instanceof IOException || exception instanceof IllegalArgumentException
                            ? exception.getMessage() : "La base chiffrée n'a pas pu être ouverte.";
                    System.err.println("Démarrage impossible : " + detail);
                    ButtonType restore = new ButtonType("Restaurer la clé", ButtonBar.ButtonData.OTHER);
                    Alert error = new Alert(Alert.AlertType.ERROR, detail, restore, ButtonType.CLOSE);
                    UiStyles.apply(error);
                    error.setTitle("Démarrage impossible");
                    error.setHeaderText("La base installée est inaccessible");
                    if (error.showAndWait().orElse(ButtonType.CLOSE) != restore) {
                        Platform.exit();
                        return;
                    }
                    KeyFileDialogs.restoreKey(null);
                }
            }
        } else {
            while (database == null) {
                try {
                    database = EncryptedDatabase.open(Path.of(System.getProperty("user.home"), ".gestion-correction"),
                            Path.of(".env"));
                } catch (Exception exception) {
                    String detail = exception instanceof IOException || exception instanceof IllegalArgumentException
                            ? exception.getMessage() : "La base chiffrée n'a pas pu être ouverte.";
                    System.err.println("Démarrage impossible : " + detail);
                    ButtonType restore = new ButtonType("Restaurer la clé", ButtonBar.ButtonData.OTHER);
                    Alert error = new Alert(Alert.AlertType.ERROR, detail, restore, ButtonType.CLOSE);
                    UiStyles.apply(error);
                    error.setTitle("Démarrage impossible");
                    error.setHeaderText("La base locale est inaccessible");
                    if (error.showAndWait().orElse(ButtonType.CLOSE) != restore) {
                        Platform.exit();
                        return;
                    }
                    KeyFileDialogs.restoreKey(null);
                }
            }
        }
        FXMLLoader loader = new FXMLLoader(Main.class.getResource("/ca/gestioncorrection/ui/main-view.fxml"));
        Parent root = loader.load();
        MainController controller = loader.getController();
        controller.configure(database, stage);

        stage.setTitle("Gestion de correction");
        stage.getIcons().add(new Image(Main.class.getResource(
                "/ca/gestioncorrection/ui/gestion-correction-icon.png").toExternalForm()));
        stage.setScene(new Scene(root, 1400, 800));
        stage.setMinWidth(1000);
        stage.setMinHeight(650);
        stage.setMaximized(true);
        stage.show();
        WindowTitleBar.apply(stage);
    }

    /**
     * Ferme la connexion SQLite lorsque l'application s'arrête.
     * @throws Exception si la fermeture de la base échoue
     */
    @Override
    public void stop() throws Exception {
        if (database != null) database.close();
    }
}
