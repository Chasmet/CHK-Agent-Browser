# Lecteur GLB natif de CHK

## Utilisation

Dans **Fichiers**, ouvrir le dossier contenant un modèle puis toucher le fichier `.glb`.
Le lecteur 3D s'ouvre dans CHK. Glisser un doigt pour tourner autour du modèle,
pincer avec deux doigts pour zoomer et utiliser **Recentrer** pour retrouver la vue initiale.
Si le GLB contient des animations, choisir une animation puis utiliser **Lecture / Pause**.
Le bouton Retour ramène au dossier d'origine.

Un fournisseur Android qui partage un fichier avec le type `model/gltf-binary`
peut proposer **Lecteur 3D CHK** dans « Ouvrir avec ». Les URI `content://`
sont lues avec l'autorisation Android reçue. Une copie de travail temporaire privée est
supprimée à la fermeture ; le fichier source reste intact.
Pour les fournisseurs qui annoncent seulement `application/octet-stream`, la détection
Android dépend de la présence de l'extension dans l'URI. L'import dans **Fichiers**
reste disponible dans tous les cas.

## Compatibilité Meshopt

Les modèles GLB compressés par `EXT_meshopt_compression` peuvent référencer un
tampon de secours sans données physiques dans le fichier, à condition que les
vues correspondantes déclarent une source compressée valide. CHK vérifie les
plages de la source BIN, les dimensions, les modes et les filtres, puis délègue
la décompression à Filament. Le cumul des vues décompressées est limité à 256 Mio
et le GLB d’origine n’est pas modifié.

## Textures WebP et visibilité

Certaines versions de gltfio ignorent la texture d'une extension `EXT_texture_webp`.
Un matériau `MASK` peut alors devenir entièrement invisible. Pour les deux modes de
rendu, `GlbWebp` utilise le PNG ou JPEG de secours lorsqu'il existe. Sinon Android
décode la texture intégrée et produit un PNG avec transparence dans une copie en
mémoire. Les octets de géométrie, les offsets Meshopt, le squelette et les animations
restent en place. Le fichier sur disque ne change jamais. Les limites de conversion
sont de 16 777 216 pixels par texture, 33 554 432 au total et 64 Mio de PNG ajoutés.

Le lecteur échantillonne la surface complète avec PixelCopy dès Android 7. Android 6
utilise plusieurs bandes de pixels GPU. Il attend des variations de couleur au-delà
du bruit de fond avant de confirmer le premier affichage. Une surface uniforme
ne permet pas cette confirmation. Hors écran, le contrôle compare toujours deux
rendus de la scène, avec et sans modèle.

## Architecture

- `GlbViewerActivity` : écran Android Java, gestes, lecture de la source et état du chargement.
- `GlbRenderer` : rendu natif Filament/gltfio 1.75.0, textures embarquées, caméra et animations glTF.
- `GlbOpenActivity` : entrée Android publique limitée aux URI partagées. Les chemins privés de CHK
  ne sont jamais acceptés par cette entrée.
- `WorkspacePanel` et `FileViewerActivity` : routage des GLB par extension ou signature binaire.
- `FileFormats`, `WorkspaceStore`, `WorkspaceFileAdapter`, `UiIcons` : type de modèle, MIME et icône.
- `FileOpenRequests` : confirmation après rendu réel, erreur explicite et délai de 60 secondes pour les modèles.

Les deux bibliothèques Filament ont la même version. La version 1.75.0 reste compatible
avec la compilation SDK 36 et Java 17 de la chaîne CI existante. Les versions 1.76.1 et
1.81.2 inspectées réclament SDK 37 ; cette modification ne migre pas le projet Android.
La licence Apache 2.0 de Filament est incluse dans `app/src/main/assets/LICENSE-filament.txt`.

Le moteur ne charge aucun script, CDN ou service de rendu distant. Les appels Filament
sont confinés au thread Android de l'interface ; la lecture du fichier s'effectue à part.
Les ressources GPU sont libérées à la fermeture. Le rendu est suspendu en arrière-plan
et ne reste continu que pendant le chargement ou la lecture d'une animation.

## Limites explicites

Le lecteur concerne les fichiers **GLB 2.0 autonomes**, avec géométrie et textures incorporées.
Un paquet `.gltf` accompagné de fichiers séparés n'est pas ajouté à ce parcours.
Un GLB référençant des ressources externes demande un nouvel export avec ressources intégrées.
La lecture est bornée à 128 Mo par GLB et à 8 Mo pour sa description JSON.
Le téléphone doit disposer d'un moteur OpenGL ES 3 compatible et de suffisamment de mémoire
pour les géométries et textures décodées. L'application conserve ses exigences Android existantes.
Le lecteur ne fabrique pas d'animation absente du fichier.

## Validation

`GlbViewerIntegrationTest` construit un vrai GLB texturé et animé sans téléchargement :
quadrilatère, PNG rouge/vert incorporé, matériau `KHR_materials_unlit` et animation de translation.
Le test lit les pixels de la `SurfaceView` avec `PixelCopy` pour vérifier texture et déplacement,
puis teste la pause, le recentrage, la fermeture et la réouverture.

Les autres scénarios couvrent la détection par signature malgré une extension différente,
le MIME pour `.GLB`, la lecture d'une URI `content://`, le refus d'un GLB tronqué et
la conservation du SHA-256 de la source. Une erreur de chargement ne doit jamais être
annoncée comme un modèle visible par `files_open`.

Commandes de validation :

```sh
./gradlew --no-daemon assembleDebug lintDebug
./gradlew --no-daemon :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.chk.agentbrowser.GlbViewerIntegrationTest
```

Les tests d’intégration GLB sont obligatoires dans une étape dédiée avant toute publication sur `main`.
Cette étape utilise une image standard `google_apis` avec ANGLE sur SwiftShader
(`-gpu swangle`, pilote logiciel actuel de l’émulateur). Les tests de régression préexistants
conservent leur environnement ATD et leur collecte de preuves d'origine. Le filtre `notClass`
de cette seconde étape retire uniquement les tests GLB déjà exécutés dans la première ;
aucun ancien test n'est retiré. La signature et tous les contrôles de publication restent obligatoires.
Les images ATD désactivent le rendu matériel et ne permettent pas la validation GLB par pixels,
comme le précise la [documentation Android](https://developer.android.com/studio/test/managed-devices).
Un succès sur émulateur ne remplace pas un essai du modèle de l'utilisateur sur son téléphone.
