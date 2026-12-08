# NoteIT

NoteIT est une application Android de prise de notes personnelles inspirée de Samsung Notes. Elle fonctionne hors ligne et enregistre automatiquement les notes dans l’espace privé de l’application sur le téléphone.

## Prendre des notes

- Écrivez un titre, ajoutez des paragraphes en gras ou en italique et cochez des éléments de liste.
- Classez vos notes dans des dossiers, épinglez-les ou retrouvez-les par leur titre et leur contenu.
- Consultez le nombre de notes et de mots sur l’accueil. L’éditeur affiche aussi le nombre de mots de la note ouverte.
- Maintenez une note appuyée, puis touchez les autres pour les sélectionner. **Tout sélectionner** inclut toutes les notes du dossier ou de la recherche en cours.
- Vous pouvez épingler, déplacer ou mettre à la corbeille toute la sélection. Dans la corbeille, vous pouvez restaurer plusieurs notes ou confirmer leur suppression définitive. Les notes y restent jusqu’à votre intervention.

## Liens et confidentialité

Collez un lien web ou YouTube dans une note, puis passez en mode **Lecture**. Touchez le lien pour l’ouvrir dans une application externe, comme le navigateur ou YouTube. NoteIT ne demande pas la permission Internet et ne télécharge pas de miniatures.

Les compteurs sont calculés sur l’appareil. L’application fonctionne sans compte, sans service d’analyse d’usage et sans synchronisation. Les notes sont exclues des sauvegardes Android. Il n’y a ni import ni export de notes. Désinstaller NoteIT ou effacer ses données supprime le contenu local.

## Compiler

Le projet utilise Java 17 et le SDK Android 36. L’application fonctionne à partir d’Android 8.0. Installez le JDK 17, la plateforme Android 36 et les Build Tools 35.0.0. Configurez le chemin du SDK dans Android Studio ou avec `ANDROID_HOME`.

Pour compiler un APK de développement et l’installer sur un appareil connecté en USB avec le débogage activé, lancez cette commande depuis la racine du projet sous Windows.

```powershell
.\gradlew.bat :app:installDebug
```

Sous macOS ou Linux, la commande équivalente est `./gradlew :app:installDebug`.

Sous Windows, `.\build-local.ps1` produit le fichier signé `NoteIT.apk` à la racine. Au premier lancement, le script crée une clé personnelle dans le dossier `.android/NoteIT` du profil Windows et protège son mot de passe avec DPAPI. Conservez cette identité de signature pour que les versions suivantes puissent mettre à jour l’application déjà installée.

Pour installer cet APK ou mettre à jour une version signée avec la même clé, connectez le téléphone en USB et lancez la commande suivante avec les outils Android Platform Tools.

```sh
adb install -r NoteIT.apk
```
