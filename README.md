# Gestion de correction

<<<<<<< HEAD
![Version 0.0.4](https://img.shields.io/badge/version-0.0.4-blue)
=======
![Version 0.0.1](https://img.shields.io/badge/version-0.0.1-blue)
>>>>>>> b96dad2020c00af16afc0985e34d4ea161605ea1
[![Tests](https://github.com/thecakeisreal/gestion-correction/actions/workflows/tests.yml/badge.svg?branch=main)](https://github.com/thecakeisreal/gestion-correction/actions/workflows/tests.yml)
[![AI Generated](https://www.aihonestybadge.com/badges/ai-generated-small.svg)](https://www.aihonestybadge.com)

Application de correction en français pour organiser les évaluations, anonymiser les copies, utiliser des grilles de correction et exporter les résultats en DOCX.

## Installation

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

Pour créer et lancer le JAR avec ses dépendances, utilisez :

```powershell
.\gradlew.bat jar
Set-Location .\build\libs\gestion-correction-0.0.3
java -jar .\gestion-correction-0.0.3.jar
```

Le JAR, son dossier `lib` de dépendances, un modèle `.env` et une copie chiffrée `correction-encrypted.db` de la base locale sont placés dans `build\libs\gestion-correction-0.0.3`. Remplissez `DB_KEY` dans `.env` avec la clé correspondante avant d'utiliser la copie. Cette base exportée est une sauvegarde; l'application continue d'utiliser la base sous `~/.gestion-correction`.

La base est chiffrée, mais `.env` contient la clé en clair : protégez ce fichier et sauvegardez la clé séparément. Les copies et exports ne sont pas chiffrés. Une ancienne base est conservée **en clair** comme sauvegarde lors du premier lancement ; protégez-la également. Si l'initialisation est interrompue, vérifiez les bases et les sauvegardes avant de supprimer le fichier `correction-encrypted.migration` dans `~/.gestion-correction` pour réessayer.

## Copies

Une copie vide peut être ajoutée même si le dossier des copies n'est pas configuré. Dans ce cas, l'application enregistre la copie sans créer de dossier sur le disque; le dossier des copies peut être configuré ultérieurement dans « Dossiers ». Lors de l'importation des sous-dossiers, choisissez le format des noms parmi « Prénom Nom (DA) », « Nom, Prénom (DA) », « Prénom Nom » et « Nom, Prénom ». Les mots supplémentaires sont ajoutés au nom de famille. Un dossier qui ne correspond pas au format choisi est quand même importé, mais sans association de nom, prénom ou DA. Après anonymisation, l'interface n'affiche ni le nom, ni le prénom, ni le numéro de DA et ne permet pas de consulter ou modifier l'association avant la désanonymisation.

## Plagiat

Dans l'onglet de correction, cochez « Copie plagiée » pour attribuer zéro à la copie. Le document exporté ne contient alors que la mention de plagiat et la note zéro. Les notes, commentaires et autres données de correction restent enregistrés; décochez la case pour les réutiliser et retrouver la note calculée.

## Importer et exporter une grille

Dans l'onglet « Grille », « Exporter une grille vide » crée un document DOCX contenant les niveaux, critères, pondérations, blocs et modèles de commentaires, sans notes ni sélections de copie. « Importer une grille » accepte ce format ainsi que les grilles DOCX exportées pour une copie; dans ce dernier cas, seuls les commentaires présents dans le document sont importés. La colonne « Commentaire » est facultative. Les grilles qualitatives sans titre peuvent aussi être importées : les en-têtes de niveau peuvent être des noms seuls et la colonne « Points » peut contenir directement la pondération. La fenêtre d'importation demande les intervalles de chaque niveau et permet d'inverser leur ordre avec les blocs associés. Si l'évaluation contient déjà une grille, l'import demande confirmation et remplace les critères, niveaux, blocs, commentaires, sélections et notes associées. Le bouton « Réinitialiser la grille » supprime ces mêmes données après confirmation; dans les deux cas, les déductions de l'évaluation sont conservées. L'import et la réinitialisation sont indisponibles lorsque la grille est verrouillée.

Un critère peut contenir plusieurs indicateurs et chaque indicateur une ou plusieurs séries de blocs. Une série peut ne pas avoir de bloc pour certains niveaux; une cellule vide, « — » ou un tiret simple « - » dans le DOCX indique cette absence. À l'import, plusieurs séries peuvent aussi être inscrites dans une même colonne de niveau, séparées par une ligne vide (double saut de ligne). Pendant la correction, les listes d'indicateurs et de séries gardent au moins trois éléments visibles; les boutons « Reculer » et « Avancer » parcourent les séries, puis passent à l'indicateur précédent ou suivant sans changer de critère. Un bloc peut être retenu par série. Le mode de saisie des points se règle pour chaque critère : directement sur le critère ou séparément sur chacun de ses indicateurs. En mode indicateur, le bouton de modification de l'indicateur permet de définir son maximum; la somme de ces maxima et des notes saisies ne peut pas dépasser la pondération du critère. Les maxima inscrits dans la colonne « Points » d'une grille importée sont associés à leurs indicateurs et additionnés pour établir la pondération du critère. Si la pondération d'un critère ou le maximum d'un indicateur est modifié après une correction, les maxima et les notes correspondantes sont redimensionnés au prorata afin de conserver le même pourcentage; les notes propres aux critères liés sont recalculées séparément. Le mode ne peut plus être changé après la saisie de points. À l'export, chaque série de blocs occupe une ligne, le texte de l'indicateur est fusionné sur ses séries et les cellules communes du critère sont fusionnées verticalement; les colonnes de toutes les lignes sont normalisées. Les noms de série et le mode de points ne sont pas affichés; à la réimportation, les séries sont recréées avec des noms génériques. Les anciennes grilles restent acceptées comme un indicateur et une série par défaut.

Dans l'onglet « Grille », « Lier à un critère » crée une nouvelle occurrence qui réutilise la même grille, les commentaires, le mode de saisie, les maxima d'indicateur et la pondération. Les modifications de ces éléments sont partagées, tandis que les blocs choisis, les points et les sélections ou pertes personnalisées de commentaires sont propres à chaque occurrence. La suppression d'un critère lié ne supprime que ses corrections; si le critère propriétaire de la grille est supprimé, une autre occurrence en devient propriétaire.

## Signaler un problème

Utilisez les [issues GitHub](https://github.com/thecakeisreal/gestion-correction/issues) pour signaler un bogue ou demander une fonctionnalité. N'y publiez ni clé, ni données d'étudiants, ni autre information sensible.
