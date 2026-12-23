# Gestion de correction

![Version 0.1.1](https://img.shields.io/badge/version-0.0.4-blue)
[![Tests](https://github.com/thecakeisreal/gestion-correction/actions/workflows/tests.yml/badge.svg?branch=main)](https://github.com/thecakeisreal/gestion-correction/actions/workflows/tests.yml)
[![AI Generated](https://www.aihonestybadge.com/badges/ai-generated-small.svg)](https://www.aihonestybadge.com)

Application de correction en français pour organiser les évaluations, anonymiser les copies, utiliser des grilles de correction et exporter les résultats en DOCX.

## Installation

Les installateurs contiennent Java et ne nécessitent pas de JDK. Sous Windows, lancez le fichier `.exe` avec le compte qui utilisera l'application, sans « Exécuter en tant qu'administrateur ». Sous macOS, ouvrez le fichier `.pkg` depuis la session de la personne qui utilisera l'application et autorisez l'accès au trousseau si demandé.

L'installation crée une clé aléatoire dans le Gestionnaire d'identifiants Windows ou le trousseau macOS du compte connecté. La base installée se trouve dans `~/.gestion-correction-installed` : elle est distincte de `~/.gestion-correction` et ne modifie pas l'ancienne base ni son `.env`. Chaque installation initialise uniquement le compte qui l'effectue ; un autre compte doit effectuer sa propre installation. Une réinstallation conserve la clé. Si la clé est absente alors qu'une base ou un marqueur existe, aucune nouvelle clé n'est générée.

**Sauvegardez la clé avant d'utiliser l'application.** Dans la version installée, ouvrez le menu « Gestion » puis choisissez « Exporter la clé » pour créer un nouveau fichier texte. Ce fichier contient la clé **en clair** : placez-le dans un emplacement protégé, séparément de la base, et ne le partagez pas. L'élément « Restaurer la clé » du même menu permet de choisir ce fichier ; si la base ne démarre pas, le dialogue d'erreur propose aussi la restauration. Une clé présente dans le coffre n'est jamais remplacée et, si une base existe, la clé sauvegardée est vérifiée avant sa restauration.

Il est aussi possible d'afficher volontairement la clé dans un terminal privé pour la conserver dans un gestionnaire de mots de passe :

```powershell
# Windows PowerShell : adaptez le dossier si l'application n'est pas à son emplacement par défaut.
$app = Join-Path $env:LOCALAPPDATA 'gestion-correction'
& "$app\runtime\bin\java.exe" --enable-native-access=ALL-UNNAMED -cp "$app\app\*" ca.gestioncorrection.persistence.KeyRecovery backup
```

```sh
# macOS
app="/Applications/gestion-correction.app/Contents"
"$app/runtime/Contents/Home/bin/java" --enable-native-access=ALL-UNNAMED -cp "$app/app/*" ca.gestioncorrection.persistence.KeyRecovery backup
```

La commande demande confirmation avant d'afficher la clé : ne partagez pas le terminal, ne redirigez pas sa sortie et effacez son contenu visible ensuite. Pour restaurer une clé absente du coffre, lancez la même commande avec `restore` au lieu de `backup` et saisissez la clé sans écho. Une clé déjà présente n'est jamais remplacée. Si une base existe, la restauration vérifie d'abord que la clé peut l'ouvrir. Sur un nouvel ordinateur, avant de créer une base, supprimez uniquement l'identifiant **nouvellement généré** `ca.gestioncorrection.database` du Gestionnaire d'identifiants ou du Trousseau, restaurez la clé sauvegardée, puis copiez la base sauvegardée lorsque l'application est fermée. Ne supprimez jamais une clé dont vous pourriez encore avoir besoin.

Sauvegardez aussi régulièrement le dossier de données lorsque l'application est fermée. Sans la clé correspondante, la base chiffrée est irrécupérable. Le coffre protège la clé au repos, mais ne la protège pas contre un programme malveillant exécuté dans le même compte, un administrateur ou l'accès à la mémoire de l'application. Les copies et exports restent non chiffrés.

### Construire les installateurs

Pour construire les installateurs, utilisez un JDK 25. Sur Windows, installez WiX et ses extensions Util et UI, puis exécutez `.\gradlew.bat jpackage`. Sur macOS, exécutez `bash gradlew jpackage` sur un Mac. Les fichiers sont produits dans `build/jpackage`. La signature Windows et la signature/notarisation Apple exigent des certificats distincts et ne sont pas configurées ; les systèmes peuvent avertir ou bloquer les paquets non signés. Vérifiez le paquet macOS sur les versions et architectures cibles avant distribution.

L'action GitHub **Installateur Windows** construit aussi l'installateur à chaque mise à jour de `main` et peut être lancée manuellement depuis l'onglet Actions. Téléchargez l'artefact `installateur-windows` dans les résultats de l'exécution. Cet installateur n'est pas signé; le paquet macOS doit être construit séparément.

### Exécution depuis le code source

1. Installez un JDK 17 à 25 et définissez `JAVA_HOME`. Une connexion Internet est nécessaire au premier démarrage.
2. À la racine du projet, copiez `.env.example` vers `.env` s'il n'existe pas. Définissez `DB_KEY` avec une clé aléatoire de 64 caractères hexadécimaux. Sous Windows PowerShell, utilisez **une seule fois** :

   ```powershell
   if (-not (Test-Path .env)) { Copy-Item .env.example .env }
   $lines = @(Get-Content -LiteralPath .env)
   if (@($lines | Where-Object { $_ -match '^\s*DB_KEY\s*[:=]\s*\S' }).Count -gt 0) { throw "DB_KEY existe déjà ; ne la remplacez pas." }
   if (@($lines | Where-Object { $_ -match '^\s*DB_KEY\s*[:=]' }).Count -ne 1) { throw "Le fichier .env doit contenir exactement une entrée DB_KEY vide." }
   $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
   try { $bytes = New-Object byte[] 32; $rng.GetBytes($bytes) } finally { $rng.Dispose() }
   $key = -join ($bytes | ForEach-Object { $_.ToString('x2') })
   $lines | ForEach-Object { if ($_ -match '^\s*DB_KEY\s*[:=]') { "DB_KEY=$key" } else { $_ } } | Set-Content -LiteralPath .env -Encoding UTF8
   ```

   Sur les autres systèmes, `openssl rand -hex 32` génère une clé à inscrire dans `.env`. Ne remplacez jamais une clé existante : elle est indispensable pour ouvrir la base.
3. Fermez les anciennes instances, puis lancez l'application depuis la racine du projet :

   ```powershell
   .\gradlew.bat run
   ```

   Sous Linux ou macOS, utilisez `bash gradlew run`.

Dans cette version aussi, le menu « Gestion » permet d'exporter la clé dans un nouveau fichier ou de restaurer une clé absente du `.env`. La restauration vérifie la clé par rapport à la base existante et ne remplace jamais une clé configurée. Si la clé manque au démarrage, le dialogue d'erreur propose sa restauration.

Pour créer et lancer le JAR avec ses dépendances, utilisez :

```powershell
.\gradlew.bat jar
Set-Location .\build\libs\gestion-correction-0.0.3
java -jar .\gestion-correction-0.0.3.jar
```

Le JAR, son dossier `lib` de dépendances, un modèle `.env` et une copie chiffrée `correction-encrypted.db` de la base locale sont placés dans `build\libs\gestion-correction-0.0.3`. Remplissez `DB_KEY` dans `.env` avec la clé correspondante avant d'utiliser la copie. Cette base exportée est une sauvegarde; l'application continue d'utiliser la base sous `~/.gestion-correction`.

La base est chiffrée, mais `.env` contient la clé en clair : protégez ce fichier et sauvegardez la clé séparément. Les copies et exports ne sont pas chiffrés. Une ancienne base est conservée **en clair** comme sauvegarde lors du premier lancement ; protégez-la également. Si l'initialisation est interrompue, vérifiez les bases et les sauvegardes avant de supprimer le fichier `correction-encrypted.migration` dans `~/.gestion-correction` pour réessayer.

## Copies

Une copie vide peut être ajoutée même si le dossier des copies n'est pas configuré. Dans ce cas, l'application enregistre la copie sans créer de dossier sur le disque; le dossier des copies peut être configuré ultérieurement dans « Dossiers ». À l'ajout d'une copie vide comme à la modification de son association, choisissez une personne (nom, prénom et numéro de DA facultatif) ou une équipe (un seul nom); les exports d'équipe utilisent ce nom. Lors de l'importation des sous-dossiers, choisissez le format des noms parmi « Prénom Nom (DA) », « Nom, Prénom (DA) », « Prénom Nom » et « Nom, Prénom ». Les mots supplémentaires sont ajoutés au nom de famille. Un dossier qui ne correspond pas au format choisi est quand même importé, mais sans association de nom, prénom ou DA. Après anonymisation, l'interface n'affiche ni le nom, ni le prénom, ni le numéro de DA et ne permet pas de consulter ou modifier l'association avant la désanonymisation.

Dans l'onglet « Copies », « Ajouter des élèves en série » permet de saisir plusieurs personnes sans rouvrir le menu. Chaque ajout est enregistré immédiatement, avec son numéro de DA facultatif; un dossier vide est créé si le dossier des copies est configuré. Fermer la fenêtre conserve les élèves déjà ajoutés.

Le tableau de l'onglet « Copies » présente le résumé des notes et les dossiers. Sélectionnez une ligne pour utiliser les actions sur cette copie ou la corriger.

Les infobulles des commandes et des listes sont accessibles au survol ou avec F1 lorsque le contrôle est sélectionné. Dans la correction, Entrée ou Espace permet de retenir ou retirer le bloc sélectionné.

Dans l'onglet « Correction », « Transférer la correction » copie les points, blocs, commentaires et déductions sélectionnés, y compris les pertes personnalisées, vers une autre copie de la même évaluation. Une correction existante sur la copie destinataire est remplacée après confirmation. L'option de réinitialisation de la copie courante est cochée par défaut; décochez-la pour conserver sa correction. Le signalement de plagiat ne change sur aucune des deux copies.

Sous Windows 11, la barre de titre native reprend la couleur du thème. Sur les autres systèmes ou versions de Windows, elle conserve la couleur système.

## Plagiat

Dans l'onglet de correction, cochez « Copie plagiée » pour attribuer zéro à la copie. Le document exporté ne contient alors que la mention de plagiat et la note zéro. Les notes, commentaires et autres données de correction restent enregistrés; décochez la case pour les réutiliser et retrouver la note calculée.

## Statistiques

L'onglet « Statistiques » présente les données de l'évaluation sélectionnée. Les moyennes portent sur les notes saisies pour chaque critère ou indicateur ; les notes absentes et les copies signalées pour plagiat en sont exclues. Le nombre de notes utilisées est indiqué. Les commentaires affichés concernent strictement plus de 20 % de toutes les copies, y compris les copies signalées pour plagiat ; un même texte est regroupé par critère et une copie n'est comptée qu'une fois par texte.

## Importer et exporter une grille

Dans l'onglet « Grille », « Exporter une grille vide » crée un document DOCX contenant les niveaux, critères, pondérations, blocs et modèles de commentaires, sans notes ni sélections de copie. « Importer une grille » accepte ce format ainsi que les grilles DOCX exportées pour une copie; dans ce dernier cas, seuls les commentaires présents dans le document sont importés. La colonne « Commentaire » est facultative. Les grilles qualitatives sans titre peuvent aussi être importées : les en-têtes de niveau peuvent être des noms seuls et la colonne « Points » peut contenir directement la pondération. La fenêtre d'importation demande les intervalles de chaque niveau et permet d'inverser leur ordre avec les blocs associés. Si l'évaluation contient déjà une grille, l'import demande confirmation et remplace les critères, niveaux, blocs, commentaires, sélections et notes associées. Le bouton « Réinitialiser la grille » supprime ces mêmes données après confirmation; dans les deux cas, les déductions de l'évaluation sont conservées. L'import et la réinitialisation sont indisponibles lorsque la grille est verrouillée.

Un critère peut contenir plusieurs indicateurs et chaque indicateur une ou plusieurs séries de blocs. Une série peut ne pas avoir de bloc pour certains niveaux; une cellule vide, « — » ou un tiret simple « - » dans le DOCX indique cette absence. À l'import, plusieurs séries peuvent aussi être inscrites dans une même colonne de niveau, séparées par une ligne vide (double saut de ligne). Pendant la correction, les listes d'indicateurs et de séries gardent au moins trois éléments visibles; les boutons « Reculer » et « Avancer » parcourent les séries, puis passent à l'indicateur précédent ou suivant sans changer de critère. Un bloc peut être retenu par série. Le mode de saisie des points se règle pour chaque critère : directement sur le critère ou séparément sur chacun de ses indicateurs. En mode indicateur, le bouton de modification de l'indicateur permet de définir son maximum; la somme de ces maxima et des notes saisies ne peut pas dépasser la pondération du critère. Les maxima inscrits dans la colonne « Points » d'une grille importée sont associés à leurs indicateurs et additionnés pour établir la pondération du critère. Si la pondération d'un critère ou le maximum d'un indicateur est modifié après une correction, les maxima et les notes correspondantes sont redimensionnés au prorata afin de conserver le même pourcentage; les notes propres aux critères liés sont recalculées séparément. Le mode ne peut plus être changé après la saisie de points. À l'export, chaque série de blocs occupe une ligne, le texte de l'indicateur est fusionné sur ses séries et les cellules communes du critère sont fusionnées verticalement; les colonnes de toutes les lignes sont normalisées. Les noms de série et le mode de points ne sont pas affichés; à la réimportation, les séries sont recréées avec des noms génériques. Les anciennes grilles restent acceptées comme un indicateur et une série par défaut.

Dans l'onglet « Grille », « Lier à un critère » crée une nouvelle occurrence qui réutilise la même grille, les commentaires, le mode de saisie, les maxima d'indicateur et la pondération. Les modifications de ces éléments sont partagées, tandis que les blocs choisis, les points et les sélections ou pertes personnalisées de commentaires sont propres à chaque occurrence. La suppression d'un critère lié ne supprime que ses corrections; si le critère propriétaire de la grille est supprimé, une autre occurrence en devient propriétaire.

## Signaler un problème

Utilisez les [issues GitHub](https://github.com/thecakeisreal/gestion-correction/issues) pour signaler un bogue ou demander une fonctionnalité. N'y publiez ni clé, ni données d'étudiants, ni autre information sensible.
