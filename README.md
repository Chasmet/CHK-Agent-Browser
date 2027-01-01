# CHK Agent Browser

Navigateur Android Java avec liaison MCP via le relais Render existant. Onglets, favoris, historique, téléchargements et mises à jour signées via GitHub Releases.

La barre de navigation regroupe **Web**, **Fichiers**, **Studio**, **Cut** et **Notes**. Le navigateur bloque les adresses `.onion` dans les onglets visibles et en arrière-plan. Les anciens profils isolés restent exclus des sauvegardes et des transferts Android.

## Travail autonome

Dans **Réglages → Général**, chaque carte indique le choix enregistré (Activé ou Désactivé) et l’état du réseau. Le vert indique un échange récent, l’orange une liaison en attente et le gris une connexion désactivée. Touche la ligne d’état pour ouvrir les outils de la connexion. L’interrupteur Render agit uniquement sur le relais Internet. Le bouton de la notification Android arrête toutes les connexions.

Dans Réglages, activer une fois **Mode autonome**. Cet accord reste enregistré après fermeture, redémarrage et mise à jour. Tous les travaux demandés via ce connecteur sont concernés. Désactiver le switch revient au mode de confirmation par commande ; **Arrêter le MCP** dans la notification révoque la connexion immédiatement.

Les permissions du plugin ChatGPT et celles de l’APK sont indépendantes. L’APK ne peut pas modifier les confirmations imposées par ChatGPT. Les descriptions des outils du relais doivent refléter le mode autonome ; le serveur Render se trouve dans `Chasmet/Modeliseur-3d`, branche `agent/trellis-third-tab-auto-update`, module `backend/browser_relay.py`.

## Connexion écran éteint

En mode autonome, Render, Local 2 et Local 3 utilisent les onglets Android quand ils sont disponibles. Quitter CHK ne recharge pas le formulaire. Le processus doit rester vivant pour conserver ses données en mémoire. En l’absence d’onglet, le relais peut utiliser une page de secours indépendante. Les commandes autonomes de fichiers et de notes fonctionnent sans page ouverte.

Dans **Réglages → Général → Batterie et veille**, vérifie les restrictions Android et le nombre de commandes reçues écran éteint depuis le démarrage du service. Le compteur indique la réception, pas la réussite. Avec le mode éco désactivé, Render conserve la cadence interactive pendant deux minutes après une commande puis retrouve la cadence de veille. Les fenêtres de sortie de veille profonde permettent une nouvelle tentative de connexion. Android peut toujours différer le réseau et les tâches.

La session utilise un service au premier plan de type `specialUse`, adapté au contrôle distant interactif, avec notification d’arrêt. Un verrou CPU borné est renouvelé pendant la session. Le retour d’un réseau déclenche immédiatement une tentative de reconnexion ; les erreurs utilisent un délai progressif plafonné à 30 secondes. Un résultat non livré reste en attente et est renvoyé sans refaire le clic ou la saisie. Les accusés de réception du relais sont idempotents ; une commande expirée ne bloque pas les commandes suivantes. Une commande interrompue avec résultat inconnu n’est pas rejouée automatiquement.

Dans Réglages, **Batterie et veille → Réglages de batterie Android** ouvre la demande Android ciblée d’exemption de batterie. Sur Honor/Huawei, autoriser également le lancement automatique et l’exécution en arrière-plan dans les réglages système. Une session permanente consomme davantage de batterie. Sans exemption, Doze peut couper le réseau et ignorer les wake locks. Aucune application ne peut fonctionner lorsque le téléphone est totalement éteint ou après un arrêt forcé Android ; reprise au démarrage lorsque le système l’autorise, sinon à l’ouverture de l’application.

## Clic vérifié et traçabilité de session (mise à jour 2026-10-09)

Le relais propose `browser_click_verified(selector, expected_selector="", expected_text="", expected_url_contains="", timeout_ms=10000)`.
Au moins une condition de réussite est obligatoire. Si l'état demandé existe déjà, **aucun nouveau clic n'est exécuté**.
Après un clic unique, le navigateur attend la condition jusqu'à 20 secondes : il confirme le résultat observé ou signale explicitement un **résultat non confirmé**. Ne pas réessayer un achat, ajout, suppression ou envoi sans relire la page en cas d'incertitude.

Les lectures renvoient également `document_url`, `session_source` (`visible` / `shared_android` / `background`) et `visibility` pour détecter un basculement de WebView. Le relais MCP expose la provenance de la session dans `browser_status`. La source `shared_android` désigne les onglets Android conservés. Compare aussi `tab_id` et le contenu avant une action. Seul le moteur de secours utilise un contexte JavaScript indépendant.

Pour employer les nouveaux outils, mettre à jour **à la fois** l'APK et le relais Render, puis actualiser le connecteur ChatGPT pour exposer les commandes supplémentaires.

## Navigation et formulaires

La lecture MCP renvoie du texte et les sélecteurs CSS des contrôles visibles, sans valeurs des mots de passe. La saisie prend en charge les champs natifs et les zones éditables, avec événements compatibles avec les formulaires React. Les champs password, file, hidden et readonly sont bloqués. La sélection manuelle de fichiers est disponible dans le navigateur visible ; le moteur de fond n’automatise pas le sélecteur Android.

## Validation et APK

`bash validation/check.sh` vérifie les délais de reconnexion et exécute les scripts réellement livrés avec des cas de formulaire natif, champs protégés, sélecteurs et tailles de réponse. GitHub Actions compile et vérifie l’APK avec `assembleDebug lintDebug`, puis construit la Release avec la signature permanente existante. Les versions sont calculées avec le numéro croissant du workflow.

La connexion MCP, le package et la signature sont conservés pendant une mise à jour. Installer via **Réglages > Général > Mises à jour > Vérifier les mises à jour**, ou depuis Releases.

## Vérification sur téléphone après installation

1. Activer le mode autonome et la protection batterie, conserver la même adresse MCP.
2. Vérifier lecture, clic et saisie sans dialogue Android par commande.
3. Éteindre l’écran pendant 15 minutes puis lancer une lecture MCP depuis ChatGPT.
4. Couper le réseau, le rétablir et vérifier la reconnexion et le résultat en attente.
5. Passer entre navigateur et ChatGPT pendant une commande : pas de double exécution.
6. Arrêter le MCP : aucune commande ne doit être exécutée ; réactiver puis redémarrer le téléphone pour vérifier la reprise.

Références Android : https://developer.android.com/training/monitoring-device-state/doze-standby et https://developer.android.com/develop/background-work/services/fgs/service-types

## Nouvel espace mobile Fichiers et Notes

La navigation inférieure donne accès au Navigateur, aux Fichiers et aux Notes. L’adresse est accessible au pouce, les onglets se retrouvent dans un panneau vertical et les actions supplémentaires dans le menu ⋮. Les adresses des onglets et la taille du texte sont restaurées.

Fichiers : dossiers, import multiple depuis Android, création de documents texte, renommage, déplacement, recherche, aperçu image/vidéo, partage, export, téléchargements existants et corbeille récupérable. Notes : autosauvegarde SQLite, recherche, épinglage, URL source, capture de texte de page et export Markdown. Les révisions protègent les modifications concurrentes du téléphone et du MCP.

Le module isolé `backend/browser_workspace.py` dans le dépôt du relais expose les outils `browser_files_*`, `browser_notes_*`, `browser_workspace_status` et `browser_upload_workspace_file`. Il utilise le même service, la même URL MCP et les droits déjà enregistrés. Aucun nouveau service Render ni clé API. Voir [audit et limites de la version](docs/AUDIT_MOBILE_2026-10-09.md).

## Clavier réservé à l’agent MCP

L’agent peut inspecter et remplir les champs web ainsi que les écrans et dialogues natifs CHK : dossiers, Notes, Studio et Cut. Texte, nombres, curseur, touches et lots vérifiés sont disponibles avec le même connecteur. Aucun clavier utilisateur supplémentaire ; Gboard reste inchangé. Voir [contrat des outils et compatibilité](docs/CLAVIER_AGENT_MCP.md).

Les cinq nouveaux outils de travail IA sont décrits dans [ORDINATEUR_AGENT_MCP.md](docs/ORDINATEUR_AGENT_MCP.md).
