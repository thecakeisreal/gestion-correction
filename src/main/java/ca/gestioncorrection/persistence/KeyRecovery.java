package ca.gestioncorrection.persistence;

import java.io.Console;
import java.util.Arrays;

/**
 * Permet une sauvegarde et une restauration manuelles depuis un terminal privé.
 *
 * @author AI
 */
public final class KeyRecovery {
    /** Empêche l'instanciation de cette classe utilitaire. */
    private KeyRecovery() {}

    /**
     * Lit la clé à restaurer sans écho ou affiche la clé après confirmation.
     * @param args opération « backup » ou « restore »
     * @throws Exception si le coffre, la base ou le terminal est inaccessible
     */
    public static void main(String[] args) throws Exception {
        Console console = System.console();
        if (console == null || args.length != 1
                || !("backup".equals(args[0]) || "restore".equals(args[0]))) {
            throw new IllegalArgumentException("Utilisez un terminal interactif avec backup ou restore.");
        }
        InstalledKey installed = InstalledKey.forCurrentUser();
        if ("backup".equals(args[0])) {
            console.printf("La clé sera visible dans ce terminal. Conservez-la dans un coffre sécurisé séparé.%n");
            if (!"oui".equalsIgnoreCase(console.readLine("Afficher la clé ? Tapez oui : "))) return;
            console.printf("%s%n", installed.read());
            console.printf("Effacez l'historique visible du terminal après la sauvegarde.%n");
        } else {
            char[] key = console.readPassword("Clé à restaurer (saisie masquée) : ");
            if (key == null) throw new IllegalArgumentException("Aucune clé n'a été saisie.");
            try {
                installed.restore(new String(key));
            } finally {
                Arrays.fill(key, '\0');
            }
            console.printf("La clé a été restaurée dans le coffre du compte courant.%n");
        }
    }
}
