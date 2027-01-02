# 1.0.875 — ouverture directe du navigateur classique

- Suppression du choix de navigateur au démarrage : l’icône existante ouvre directement le navigateur classique, sans écran intermédiaire ni Activity résiduelle.
- Au retour Android depuis la racine du navigateur, la tâche passe en arrière-plan au lieu de fermer le navigateur ; le service et son écran virtuel privé restent disponibles selon les autorisations existantes.
- Android intégré reste accessible sur les appareils compatibles dans Réglages > Navigation et données.
- Test de régression du vrai point d’entrée Android et de l’accès facultatif à Android intégré depuis les réglages. Aucune modification des comptes, dossiers, onglets enregistrés ou réglages MCP.

# 1.0.874 — maintien du compositeur privé en arrière-plan

- Le même WebView actif rejoint un écran virtuel privé du service, avec son document, ses champs et sa session ; retour dans l’Activity sans rechargement. Contextes et ressources sont restaurés à la fermeture ou à la révocation.
- Un seul VirtualDisplay de navigation ; surface ImageReader renouvelée à la taille native de l’onglet, tampons immédiatement fermés, aperçu réduit et horodaté. Capture après barrière visuelle et nouvelle image, refus en cas de DOM modifié ou de pixels indisponibles. Aucun overlay, aucune permission nouvelle, aucun partage sans consentement.
- Test Android réel sur émulateur standard : rAF, visibilité, changement de pixels, dialogue animé, brouillon et stockage, trois rattachements, screen-off. La confirmation sur HONOR et TikTok doit suivre l’installation, sans publication.
- Diagnostic `private_browser_display` dans l’état du service. Le relais Render et les données de l’utilisateur restent inchangés.

---

# Navigateur — calendriers et interactions web en arrière-plan

- L’inspecteur ne signale plus comme utilisable un descendant d’une fenêtre totalement transparente. Le refus de clic précise la cause (opacité, visibilité, dimensions, dialogue hors contexte).
- En arrière-plan, CHK peut terminer une courte animation d’ouverture déjà déclenchée par le site, limitée aux effets visuels et suivie d’une vérification réelle du contrôle. Une fenêtre cachée volontairement, un bouton désactivé ou recouvert restent interdits. Les menus externes sont suivis uniquement via leurs liens ARIA explicites.
- Un appui simple sur un contrôle HTML identifié utilise un clic DOM unique lorsque la WebView est masquée. Les gestes natifs, canvas, champs de fichiers et validations de formulaire gardent leurs propres voies ; aucun rejeu après un résultat incertain. Le résultat indique le mode utilisé et non une publication prétendument confirmée.
- Diagnostic du rattachement, du focus de fenêtre et du callback de sélection de fichiers, sans journaliser de contenu privé. Le relais Render, son worker et sa surveillance, les comptes, Notes, Fichiers, Cut, Studio et les données ne changent pas.
- Tests de régression : ancêtre opaque/transparent, ouverture courte, fermeture/animation inactive, bouton recouvert ou désactivé, coordonnées et cible périmées, mode fenêtre visible et validation de formulaire.

---

# Connecteur Render : continuité en arrière-plan

- Communication MCP sur un worker série indépendant du navigateur et du thread d’interface. Les commandes restent exécutées par leurs gestionnaires habituels, avec contrôle du reçu avant l’action suivante.
- Surveillance Render toutes les 15 secondes, renouvellement du verrou processeur existant, reprise des échanges anciens et tentative d’interruption des requêtes HTTP au-delà de 35 secondes. Aucun écran rallumé, aucune nouvelle permission, aucune relance automatique d’une action dont le résultat est incertain.
- Diagnostic des retards de surveillance, du temps CPU suspendu estimé, des blocages réseau Android, du dernier passage UI et des reprises. Android peut toujours suspendre ou arrêter un processus malgré les autorisations; la tenue prolongée doit être vérifiée sur le HONOR.
- Fichiers, Notes, Cut, Studio, autorisations, identifiants et autres canaux inchangés.

---

# CHK Agent Browser • Navigateur, connecteur et outils de création

- Suppression du navigateur Tor, de son service, des dépendances et des commandes associées. Les adresses .onion restent bloquées dans le navigateur classique. Aucune suppression des données personnelles lors de la mise à jour.
- Navigation mobile et ordinateur. CHK prépare les dimensions avant le chargement, mesure la largeur CSS et peut relire l’état de la page si le moteur tarde à répondre. Aucune répétition automatique du clic ou de la saisie.
- Saisie dans les éditeurs enrichis. Meilleure prise en compte des paragraphes, des lignes vides, du curseur et des réponses différées.
- Connecteur 1. Ajout du catalogue des commandes Android et de mesures locales du relais. Les gestes distinguent le changement d’interface et la réussite d’une action.
- Tâches MCP. Liste paginée et pause persistante après l’étape en cours. Une écriture au résultat incertain reste bloquée tant que son effet n’est pas vérifié.
- Notes et Fichiers. Conservation des propriétés omises lors d’une modification partielle, recherche des références locales et création de ZIP à partir de plusieurs chemins sans écrasement.
- Cut. Corbeille rétablie, protection du planning, découpe par intervalles et reprise des lots vérifiables. Un rappel local ne confirme aucune publication.
- Studio. Contrôle du poids UTF-8 avant sauvegarde. Un export direct interrompu peut être relancé depuis le début si le projet, les médias et le journal correspondent et que la destination est libre.

---

## Historique des versions antérieures

# WebView PC : conservation du moteur de rendu

- Un onglet PC ou plus grand que la surface de composition n’est plus transféré vers une fenêtre privée, même si son aperçu logiciel est vide. Sa taille, son parent, son contexte, son zoom et sa session restent en place.
- À partir d’Android 10, un rendu matériel hors écran de taille limitée est tenté si l’aperçu logiciel est indisponible. Lorsque Chromium ne produit pas de pixels, les contrôles DOM restent accessibles. Les aperçus sur place sont identifiés comme non vérifiés.
- La zone CSS et la révision DOM sont relues avant et après le rendu. Un changement entraîne le rejet de l’image, sans redimensionnement forcé.
- Régression : deux captures d’un onglet PC blanc de 4440 × 7093 pixels ne doivent provoquer aucun rattachement, aucune modification de layout ou de hauteur CSS.

# Capture en mode PC

- Les grands onglets PC détachés privilégient une capture sur place sans changement de fenêtre. Cet aperçu logiciel reste identifié comme tel et peut omettre certaines vidéos.
- Si cet aperçu est vide, la capture privée refuse les images dont la zone visible a changé. Les commandes de lecture de la page restent disponibles.

# Mode PC et navigation autonome

- CHK conserve les dimensions de chaque onglet PC lors du passage en arrière-plan. Les messages du pilote et la barre de progression gardent une place stable. Les fenêtres courtes en paysage utilisent la hauteur disponible.
- Les clics, les zones défilantes et les boutons d’importation utilisent la même échelle sur les deux axes. Un toucher manuel invalide les coordonnées déjà observées. Les clics vérifiés contrôlent à nouveau la cible avant l’envoi.
- La capture laisse l’onglet affiché en place. Les onglets détachés utilisent une surface privée de taille écran et un aperçu de taille limitée. CHK indique les limites des aperçus logiciels, notamment pour la vidéo.
- Local 3 reprend plus vite après une coupure passagère et peut recevoir une confirmation courte du serveur PC. La liste distante des notes masque les extraits et les adresses sources.

# Lecteur GLB de Fichiers et aperçus 3D

- Correction des créatures invisibles dont la texture WebP est aussi un masque de transparence. Le lecteur et le moteur hors écran préparent la texture localement, sans toucher au GLB enregistré.
- Vérification de l’image de la surface 3D avant de confirmer l’affichage. Une surface uniforme déclenche de nouveaux essais, puis un message d’erreur si elle reste vide.
- Tests sur un GLB animé combinant compression Meshopt, texture WebP obligatoire et masque de transparence. Vérification des couleurs, du mouvement et de l’intégrité du fichier.

# Modèles 3D compressés Meshopt

- Compatibilité des GLB EXT_meshopt_compression produits par Sync 3D, y compris les créatures des chapitres 4 et 6. Le lecteur prend en compte les tampons virtuels réservés à la décompression.
- Vérification des plages binaires, dimensions, modes, filtres et budget de décompression avant chargement par Filament. Le fichier d’origine reste inchangé.
- Tests de pixels et de mouvement sur un GLB animé et texturé utilisant des positions et des clés d’animation compressées.

# Aperçus autonomes et reprise en arrière-plan

- Depuis les outils MCP autorisés, CHK peut lire les fichiers de son espace privé sans ouvrir de fenêtre ni interrompre l’application utilisée.
- Pour un modèle GLB intégré, on peut choisir la rotation, le zoom, l’animation et l’instant à vérifier. Le lecteur visible utilise PixelCopy sur sa surface 3D. Le rendu hors écran s’appuie sur un moteur Filament séparé.
- Les images, pages PDF, images vidéo, formes d’onde audio et extraits de documents disposent d’aperçus adaptés à leur contenu. Les vérifications distinguent ouverture, décodage, pixels, mouvement et intégrité.
- La reconnexion tient compte du retour du réseau et de la sortie de veille. Les restrictions Android, le partage des aperçus et les droits des dossiers restent appliqués.
- [Commandes et limites des aperçus](https://github.com/Chasmet/CHK-Agent-Browser/blob/main/docs/APERCUS_MCP.md)

# Web · formulaires et programmation vidéo

- CHK distingue les indicateurs de chargement invisibles ou hors écran des véritables obstacles. Il vérifie la zone du bouton avant le clic.
- Les menus d’horaires liés aux fenêtres et les cases cochées sont mieux reconnus. Après une saisie ou une sélection, CHK relit le champ sans répéter la commande.
- L’import d’une vidéo écarte les boutons de produit et de couverture. Les erreurs de traitement priment sur les pourcentages. Un transfert à 100 % ne vaut toujours pas confirmation de programmation.
- La vérification TikTok Studio distingue les heures du matin et du soir. Une date ambiguë reste à vérifier en l’absence d’horodatage fiable.
- Les commandes en attente sont suivies séparément par onglet. Une nouvelle fenêtre laisse le site charger sa destination.

# Continuer à travailler en arrière-plan

- En mode autonome, tu peux quitter CHK en cours de navigation. Le relais garde le même onglet et son formulaire tant qu’Android conserve la session en mémoire. Les commandes Fichiers et Notes ne dépendent plus d’une page ouverte.
- À la fin d’un téléchargement direct dans Fichiers, Android peut relancer la vérification et la copie sans rouvrir CHK. Le traitement conserve la destination et évite les doubles copies.
- Dans **Réglages → Général → Batterie et veille**, vérifie les restrictions Android et le compteur de commandes reçues écran éteint. Désactive le mode éco MCP pour privilégier la réactivité. Cela consomme plus de batterie.
- CHK demande une reconnexion en sortie de veille profonde. Android peut toujours retarder les tâches et le réseau. Les actions nécessitant ta confirmation restent en attente de ton accord.

# Fichiers · téléchargements, rangement et corbeille

- Dans un dossier, ouvre **Créer / Importer → Télécharger depuis un lien**. Utilise un lien HTTPS direct accessible sans connexion au site. Tu peux suivre la progression et annuler avant la vérification. Pour un gros fichier, prévois jusqu’à deux fois sa taille et 64 Mio de marge pendant la copie. Le plafond est de 6 Go par fichier.
- Dans **Options**, lance **Analyser ce dossier** ou **Analyser le stockage CHK** pour comparer les tailles et repérer les doublons par leur contenu. Aucune suppression automatique. Au-delà de 10 000 entrées, poursuis dans un sous-dossier.
- La corbeille indique le poids de la sélection. Le connecteur local peut préparer une sélection. Vérifie-la avant de confirmer l’effacement définitif sur le téléphone.
- Les lecteurs qui utilisent uniquement un décalage peuvent continuer au-delà des huit premières pages des PDF pris en charge.
- La passerelle PC du dépôt prend en charge les transferts jusqu’à 6 Go avec reprise et contrôle SHA-256. Mets aussi à jour le composant PC pour en bénéficier. Le téléchargement direct sur téléphone fonctionne indépendamment du relais d’import.

# Réglages · connexions MCP

- Render, Local 2 et Local 3 ont chacun un interrupteur en haut de Réglages → Général. « Activé » indique ton choix. « Connecté » indique un échange récent avec le serveur.
- Touche la ligne d’état pour afficher le lien, l’association ou la reconnexion du canal concerné. Une coupure de Render laisse les connexions locales activées.
- Les autorisations, la batterie, les mises à jour et les données de navigation ont leurs propres rubriques. L’onglet IA locale indique si le modèle est installé et prêt.

# Cut · API TikTok Sandbox

- Compatibilité avec les deux hôtes de transfert HTTPS TikTok (standard et international). La validation refuse toujours les domaines étrangers, les redirections, les ports non standard et les URL malformées ; les diagnostics distinguent les causes sans révéler l’URL signée. Les reçus existants sont conservés sans renvoi automatique.

- Écran TikTok API dans les réglages Cut et les fiches vidéo ; client Upload officiel pour brouillons de test, comptes distincts et reçus anti-doublons. L’activation exige le sandbox enregistré et le relais OAuth existant sécurisé. Sans configuration, connexion et envoi désactivés. Aucun Direct Post, aucune programmation TikTok distante. YouTube et les dates existantes restent inchangés.

# CHK Agent Browser · Transferts et navigation

- Le menu ⋮ ouvre les téléchargements et les envois. Un appui long sur ⋮ y mène directement. La barre de suivi affiche la progression et le panneau détaille la taille, la vitesse et la durée estimée quand elles sont mesurables.
- Android garde la main sur les téléchargements par défaut. Une option permet de mettre en pause et de reprendre pendant la session CHK si le serveur confirme la même ressource. La fermeture du processus interrompt cette option.
- Les fichiers terminés peuvent être importés dans Fichiers. Les imports contrôlent la taille et la copie, repèrent les doublons et vérifient la structure et les CRC des AAB. Ce contrôle ne valide pas leur signature.
- Les envois distinguent sélection, transmission, traitement et confirmation visible du site. Si l’onglet ne fournit aucune preuve, le résultat reste à vérifier.
- Recherche et groupes d’onglets, réouverture des huit derniers onglets fermés pendant la session, favoris et historique filtrables. Jusqu’à 24 onglets.
- Les gestes de l’agent tiennent compte du zoom et de la partie visible des pages. Une page remplacée invalide les gestes en attente.

# CHK Browser · Lecteur GLB natif

- Un appui sur un fichier GLB dans Fichiers ouvre maintenant un lecteur 3D intégré à CHK, avec textures, rotation au doigt, zoom à deux doigts et recentrage.
- Les animations présentes dans le modèle sont sélectionnables, avec lecture et pause. Un modèle sans animation reste consultable en 3D.
- Le moteur est embarqué et fonctionne hors ligne. Le rendu s'arrête en arrière-plan et reste à la demande lorsque le modèle est immobile.
- Les modèles GLB ont une icône 3D. Android peut proposer « Lecteur 3D CHK » pour ouvrir un GLB partagé par une autre application.
- Les erreurs de fichier incomplet, de ressources externes ou de mémoire insuffisante sont affichées dans le lecteur. Les fichiers d'origine restent en lecture seule.
- Local 3 confirme l'ouverture après le premier rendu et dispose d'un délai adapté au chargement 3D. La mise à jour conserve le package, la signature CI existante et les données de CHK.

# CHK Browser · Clics et formulaires Local 3

- CHK vérifie plus tôt la destination d’un clic si la navigation interrompt la réponse de la page. La vérification peut se poursuivre sans envoyer un second clic.
- Le navigateur reconnaît les libellés associés aux cases et aux boutons radio, et peut vérifier quelle option est décochée.
- Avec le moteur Windows 1.1.9, le téléphone peut recevoir une commande dès son arrivée. Les versions précédentes du moteur restent compatibles.

# CHK Browser · Raccourcis créateurs

- L’accueil Web propose une deuxième rangée avec YouTube Studio, TikTok Studio et Instagram, sans retirer les raccourcis existants. Les liens s’ouvrent dans CHK, sans changer de compte ni déclencher de publication.

# CHK Browser · Lots Local 3 et reçus de programmation

- Local 3 peut préparer jusqu’à cinq brouillons dans un seul lot vérifié sur Android. Le journal conserve les preuves par ligne, le temps écoulé et la vérification finale du lot. Aucun envoi ni publication n’est déclenché par cette préparation.
- Les commandes peuvent repérer un contrôle par rôle, nom exact et ligne. Une cible absente, masquée, ambiguë ou modifiée est refusée plutôt que remplacée par une autre.
- Le suivi sépare fichier sélectionné, progression affichée par le site et programmation confirmée dans la liste. Une relecture groupée des reçus ne renvoie aucun clic.
- Mise à jour Android par-dessus la version installée : identifiant, certificat de signature, onglets et données existantes conservés.

# CHK Browser — connexion Local 3 et pilotage des onglets

- CHK distingue un appareil joignable, une reconnexion en cours et l’absence de réseau. Le serveur Local 3 1.1.8 ajoute l’état du dernier contact et précise quand une commande attend encore le téléphone.
- Pour TikTok Studio (programmation de vidéos), un clic ne vaut pas confirmation. Le navigateur cherche la publication correspondant au compte, au texte, à la date et à l’heure dans la liste ; si elle reste incertaine, il vérifie à nouveau sans recliquer.
- La commande Local 3 peut cibler un onglet par identifiant, passer en vue PC/mobile et relire le résultat. Les autres onglets ne changent pas.
- Même identifiant d’application, même signature CI et mêmes réglages de mise à jour ; aucune réinitialisation de données.

# Convertisseur multimédia local\n\n- Menu Fichiers > Convertir une copie ; MP3 320/256/192/128 kb/s, WAV, FLAC, AAC/M4A, OGG/Opus, vidéo MP4/MOV/MKV/AVI/WebM/3GP et GIF selon codecs disponibles. Extraction audio depuis vidéo.\n- Encodage local sur Android 7+ 64 bits, sans serveur ni abonnement ; source conservée, conversion annulable, contrôle des pistes/durée et refus d'écraser la destination. Les autres outils et la signature sont conservés.\n- Commande MCP files_convert étendue, catalogue version 6. Détails et limites : docs/MEDIA_CONVERTER.md.\n\n## Retrait des modes Android

- CHK Agent Browser s’ouvre directement sur le navigateur Web. Les entrées Émulateur Android et Android direct ont été retirées, ainsi que QEMU et l’intégration Shizuku.
- Cette mise à jour conserve les données locales et les connexions existantes. Elle n’efface pas les images Android déjà téléchargées.

## Nouveau mode : Android direct (Shizuku) — 19 novembre 2026

- Ajout **dans CHK Agent Browser existant** d'un mode Android direct, sans QEMU ni image LineageOS. Il utilise un second écran Android véritable pour afficher et piloter des applications déjà installées sur le téléphone.
- Configuration explicite de Shizuku par débogage sans fil (sans PC). La permission est gérée par l'app Shizuku et accordée volontairement par le propriétaire.
- L'agent Local 3 peut lire l'état, afficher l'écran réel, cliquer, défiler et saisir uniquement après autorisation pendant 20 minutes. Même serveur MCP et mêmes règles d'autorisation ; aucune route PC/Render modifiée.
- Aucun clonage, import ni ressignature d'APK ; les applications affichées partagent leurs données existantes. Un arrêt libère seulement le second écran, sans détruire d'application.
- L'ancien émulateur et son image QEMU restent disponibles sous « Ancien émulateur Android · expérimental » pour ne perdre aucune donnée.
- **Limites :** Shizuku est nécessaire et peut devoir être redémarré après un redémarrage du téléphone. Certaines applications refusent l'écran secondaire ou masquent le DRM. Fonctionnement réel à confirmer sur Honor Android 16 ; le build ne vaut pas test de bout en bout.

## Capture de l'Android virtuel plus robuste (19 novembre 2026)

- Corrige l'erreur "Aperçu Android trop volumineux" rencontrée en direct via CHK Browser Local 3. La capture réelle QEMU est maintenant compressée progressivement (qualité JPEG et résolution) jusqu'à respecter la limite MCP de 40 Ko, sans simuler l'écran.
- Les dimensions originales restent disponibles pour les gestes de Local 3 ; les dimensions de prévisualisation correspondent précisément au JPEG réellement envoyé.
- La capture ne modifie ni le système Android invité ni ses données ; elle conserve le contrôle d'autorisation local de 20 minutes.
- Nouveau test instrumenté avec capture synthétique bruitée pour vérifier qu'un écran coloré n'est plus refusé. Le démarrage complet de LineageOS reste à valider sur le téléphone.

## Correctifs de diagnostic Android invité (18 novembre 2026)

- L'animation blanche sur fond noir (LineageOS) ne constitue plus une preuve de démarrage complet : l'écran indique le temps de lancement et propose un diagnostic après 5 minutes.
- La capture de l'invité passe de 750 ms à 3 secondes pendant l'animation de démarrage, pour diminuer la pression CPU/mémoire, puis 1,5 seconde sur les autres écrans.
- Nouveau diagnostic Android dans le menu ⋮ : état de QEMU, durée, image, journal de lancement et console série. Il peut être copié dans le presse-papiers.
- Nouveau canal Local 3 `desktop / tool=android_emulator / operation=diagnostics` ; le journal privé exige toujours l'autorisation de 20 minutes.
- Optimisation prudente de la mémoire de traduction QEMU (TCG : 256 MiB) et des options de disques ; journal série conservé dans le dossier privé de l'Android invité.
- Ajout d'une option **Forcer l'arrêt** avec confirmation, seulement en dernier recours. Ne supprime pas l'image ni les données CHK.
- Ajout de l'option **Importer un APK dans Android** : copie vérifiée dans le stockage d'échange du système invité, installation manuelle après redémarrage de celui-ci. Aucune installation sur Android hôte.
- Le Play Store et la compatibilité d'applications tierces ne sont pas garantis par l'image LineageOS officielle. Le moteur reste en émulation logicielle : le démarrage réel de LineageOS et l'installation d'applications doivent être confirmés sur le téléphone.
- Les autres modules (Web, Tor, Fichiers, Notes, Studio, Cut), les routes du serveur PC et la signature APK restent inchangés.

## Émulateur Android intégré à CHK Browser

- Le nouvel espace utilise une machine virtuelle ARM64 locale, affichée dans CHK et pilotable par Local 3.
- CHK télécharge et vérifie l’image LineageOS ARM64 depuis **Navigateur Android → Installer Android**. Fichiers, Studio, Cut et Notes restent disponibles dans CHK.
- L’APK officielle embarque le moteur ARM64. La compatibilité des applications sociales et le démarrage sur le téléphone de l’utilisateur restent à valider.

## Local 3 — mode PC réel et diagnostic (14 novembre 2026)

- Barre Web : bouton PC, appui long pour Mobile, PC 1366, PC 1920 ou Automatique pour Play Console et GitHub.
- WebView réellement élargie puis réduite visuellement, aussi en navigation MCP autonome. Changer seulement le User-Agent ne suffisait pas.
- MCP : desktop / tool=browser / operation=set_viewport|get_viewport|full_page_scan et alias récents browser_viewport, browser_viewport_status, browser_full_page_scan.
- Vérification de window.innerWidth et de la taille de la WebView ; résultat indéterminé en cas de preuve manquante. Pas de rechargement automatique des formulaires non enregistrés.
- Diagnostic des boutons grisés et chargements, inventaire DOM borné même hors écran.
- Authentification, signatures APK, onglets et notes inchangés.
- Limites : le scan DOM ne constitue pas une capture PNG de la page entière. Tests sur l'APK installé et transferts binaires résumables encore à faire.

## Production vidéo de l'agent dans CHK

- Nouveau canal Android `desktop / tool=production` avec découverte des paramètres et version APK installée.
- Enregistrement H.264 de la WebView réellement contrôlée sur un affichage Android privé. Arrêt par le MCP ou la notification, MP4 vérifié et rangé dans le projet.
- Dossiers de production pour captures, documents, médias, narrations, montages, exports et publications. Copie et empreinte des médias importés.
- Narration française par le moteur vocal Android installé, choix de voix, débit, hauteur, pauses, WAV et segments horodatés. Les exigences réseau de chaque voix sont exposées. Les silences de bord sont mesurés et retirés du montage quand l'option est active.
- Création automatique de projets Studio éditables en 1080p, titre, générique, fondus, mouvement optionnel, sous-titres par segments vocaux et baisse de la musique pendant la narration.
- Les étapes d'un workflow Local 3 conservent les onglets Android du propriétaire lorsque les réglages passent au premier plan, avec Render désactivé.
- Reprise optionnelle des workflows après redémarrage de Local 3, vérifications asynchrones et reprises bornées des lectures. Les actions d'écriture incertaines sont vérifiées avant continuation.
- File d'export et contrôle d'images, de durée et de niveaux audio. Préparation de publication liée au MP4 vérifié puis utilisation des outils navigateur existants pour confirmer la programmation sur les plateformes.
- La capture enregistre l'image de l'onglet, avec une piste audio fournie ensuite par les narrations et médias du montage. Les contenus protégés restent protégés.

## Cut — lecture complète des métadonnées

- Correction de l'erreur « Unterminated string at character 12000 » visible pendant le partage.
- Les fiches JSON sont lues intégralement jusqu'à 1 Mo. Les longues listes de clips et de réseaux restent partageables.
- Test de régression avec une fiche de plus de 64 Ko et la vidéo ciblée en fin de liste.

## Cut et fiabilité générale — 5 novembre 2026

- Bouton « PARTAGER LE MP4 » visible sur chaque vidéo de la bibliothèque, avec ou sans métadonnées.
- Partage Android direct depuis les métadonnées et le planning. Le partage simple ouvre les applications disponibles immédiatement.
- Miniatures réduites et mises en cache, avec deux décodeurs simultanés pour garder la bibliothèque réactive.
- Type MP4 transmis par le fournisseur Android et lecture du fichier couvert par un test de régression.
- Studio regroupe l'accès au MP4 existant, Remplacer et Nouvelle copie dans le même menu Exporter. Le suivi signale un rendu interrompu après redémarrage.
- Sauvegarde des notes fiabilisée lors de la recréation de l'éditeur pendant un chargement.
- Traductions Web protégées contre les résultats tardifs. Dans Tor, Retour revient à l'original et les rechargements effacent la traduction précédente.
- Les rappels Cut sont programmés même si l'export de leur copie JSON échoue.

## CHK Studio — copier un clip déjà exporté vers Android (2 novembre 2026)

- Le bouton « Exporter » propose maintenant d'ouvrir/enregistrer/partager un MP4 déjà rendu, même après redémarrage de Studio ; un nouveau rendu reste possible par choix explicite. Le menu refuse de reprendre le dernier MP4 d'un autre projet.
- Le panneau « MP4 terminé » reste visible et cliquable après la fin du rendu (il disparaissait auparavant après six secondes), ce qui laisse accessibles Lire, Partager et les deux modes d'enregistrement.
- Après un rendu MP4 déjà terminé et vérifié, le menu « Montage MP4 » propose « Téléchargements Android — copier sans réencoder ». Évite un second passage par le décodeur vidéo du téléphone, utile sur les projets longs et les médias Grok hétérogènes.
- Le fichier d'origine est vérifié (durée, pistes, échantillons vidéo) avant la copie ; la copie Android est contrôlée par SHA-256 et devient visible dans `Téléchargements/CHK Studio`.
- Aucun changement aux cuts, pistes audio, montages enregistrés, codecs utilisés pour les nouveaux rendus, autorisations Local 3 ou au serveur PC CHK Universal Control 1.0.4.
- Le test final sur le téléphone nécessite l'installation de l'APK signé ; un commit ou une compilation ne constitue pas une mise à jour installée.

## Notes 2.0 — interface chaleureuse et dossiers imbriqués (31 octobre 2026)

- Nouvel espace Notes brun nuit et ambre : cartes de notes plus lisibles, actions accessibles par « ⋮ », dossiers colorés avec emojis.
- Hiérarchie libre de dossiers et sous-dossiers, fil d’Ariane et création depuis le dossier courant.
- Déplacement des notes entre dossiers, épinglage, recherche, affichage des notes récentes, « Sans dossier » et corbeille.
- Modifier le nom/la couleur/l’emoji ou déplacer un dossier. Une tentative de le déplacer dans un descendant est refusée.
- Supprimer un dossier ne détruit **aucune note ni sous-dossier** : tous ses éléments directs sont replacés dans le parent.
- Migration SQLite additive de l’espace privé, ancienne API de notes maintenue et conflits de révision toujours protégés.
- MCP Local 3 : gestion des dossiers via le canal Android existant, sans modification du PC Universal Control 1.0.4.
- Mise à jour signée avec la clé de l’application déjà installée, distribuée via GitHub Releases et détectée dans CHK.
- Le visuel de présentation comporte des miniatures, pièces jointes et étiquettes : ces éléments ne sont pas encore un nouveau stockage de médias intégré aux Notes. L’accès aux fichiers CHK et les exports Markdown existants restent disponibles.

## Tor intégré — traducteur français et navigation plus fluide (30 octobre 2026)

- Bouton FR toujours visible dans Tor et panneau de lecture traduit à l'intérieur du navigateur. L'original reste accessible immédiatement.
- Installation unique des modèles EN→FR depuis le processus CHK classique, sans transmission de pages Tor ni nouvelle connexion directe depuis le processus Tor.
- Vérification des modèles avant lecture du site, extraction native rapide du texte visible sans JavaScript, traduction progressive des passages. Un accès HTTP via Tor sert uniquement de solution de secours.
- Navigations et chargements distincts : la lecture lente ne bloque plus les commandes. Les quatre dernières lectures Tor sont conservées en mémoire dans le processus isolé, jamais après renouvellement du circuit.
- Barre d'outils avec boutons et libellés lisibles. Images désactivées par défaut pour les services lents, réactivation en un clic. Statut réseau Tor compact.
- Limites : traduction en mode lecture, pas dans la mise en page interactive du site ; certaines destinations restent lentes par nature sur Tor. JavaScript reste désactivé, aucune navigation directe de secours, serveur PC 1.0.4 inchangé.

---

## Tor : nouvelle interface française et navigation plus réactive — 30 octobre 2026

- Accueil natif en français avec raccourcis officiels Ahmia, DuckDuckGo .onion, ProPublica SecureDrop, Projet Tor, guide de sécurité et vérification de connexion. Adresse Ahmia vérifiée auprès d'ahmia.fi (l'ancien lien diffusé était différent).
- Barre d'adresse compacte, bouton « Aller », navigation retour/suivant, indicateur de chargement, annulation explicite et « Mode léger » désactivant les images.
- Réutilisation courte d'une preuve réseau Tor encore valide (moins de 30 secondes), au lieu de relancer le diagnostic HTTPS avant chaque clic ; nouvelle vérification obligatoire dès que la preuve vieillit. Aucun accès direct autorisé.
- Limite de chargement par navigation : 45 s sur le Web, 90 s pour les .onion ; un site protégé ou lent peut toujours échouer.
- Mode lecture en français avec modèle local ML Kit anglais → français : téléchargement explicite dans la partie CHK ordinaire, **jamais depuis le processus Tor**. Les pages sont relues à travers Tor puis traduites localement après installation du modèle.
- JavaScript désactivé ; isolation des données et du processus Tor inchangée. Cette WebView ne revendique pas toutes les protections anti-empreinte de Tor Browser officiel.
- Serveur PC CHK Universal Control 1.0.4, autorisations, jumelage et CHK Web inchangés.
- La livraison exige la compilation, les tests et la publication de l'APK signé dans les Releases GitHub.

---

## Tor intégré · contrôle MCP en arrière-plan — 30 octobre 2026

- Correctif Android Tor : une WebView Tor **déjà ouverte** reste pilotable par Local 3 si elle passe en arrière-plan lorsque ChatGPT est au premier plan. La navigation exige toujours une session valide, la preuve du circuit Tor et un identifiant de requête stable. Aucune bascule de connexion directe.
- Capture hors écran limitée au rendu de la WebView Tor conservée, sous la source `webview_draw_background` ; **ce n'est pas une capture native PixelCopy et certains éléments graphiques peuvent manquer**.
- Indicateurs MCP `webview_attached` et `background_navigation_ready` pour distinguer une session connectée d'une fenêtre effectivement pilotable.
- Page de contrôle Tor préremplie en français ; JavaScript désactivé, WebView et données isolées dans le processus `:tor`. Les protections anti-empreinte complètes du navigateur Tor officiel ne sont pas revendiquées.
- Tests instrumentés ajoutés pour la navigation et la capture après masquage de Tor. La validation GitHub Actions et un test après installation sur Android restent nécessaires. Serveur PC 1.0.4 inchangé.

---

## CHK Studio / Tor — branche de validation, aucune Release finale

Le moteur audio v2, le mixeur tactile et les commandes MCP correspondantes sont décrits dans [le contrat Studio](STUDIO_AUDIO_CROP_MCP_20261029.md). Les anciens projets séquentiels restent lisibles. Le mode avancé ajoute pistes parallèles, gains séparés, keyframes, fondus, Mute/Solo, ducking Vosk et limitation avant encodage du master.

L'outil Recadrer sauvegarde une géométrie non destructive et génère un aperçu réel sur demande. Les commandes passent par `desktop / tool=studio` sur le serveur Local 3 1.0.4 inchangé. Les écritures exigent projet, révision et identifiant de requête ; un reçu de sauvegarde ne valide pas un MP4.

Tor utilise une application externe isolée. CHK ne peut ni vérifier sa connexion réseau ni la déconnecter, et n'annonce aucun .onion comme opérationnel. Les URL .onion sont bloquées dans le navigateur ordinaire.

La PR #76 reste en brouillon. Consulter le rapport de validation pour les résultats effectifs. Aucun APK de cette branche n'est annoncé comme une mise à jour de production détectée ou installée sur le téléphone.

## Correction des accusés MCP et reprises sans doublons — 29 octobre 2026

- Après l'expiration d'un retour `evaluateJavascript`, `VerifiedClick` vérifie indépendamment la nouvelle URL ou la condition DOM pendant une fenêtre bornée, sans envoyer de second clic. Une action reste incertaine sans preuve.
- `AgentControl` relit la postcondition pendant cinq secondes et distingue `action_sent` de `completed`. Un geste tactile accepté ne suffit plus à prétendre qu'une publication ou un brouillon est terminé.
- Les workflows terminés ne sont pas relancés par `task_resume`. Les écritures incertaines sont vérifiées avant reprise, même avec `retry_uncertain=true`; seules les lectures sans effet de bord peuvent être réessayées.
- Les paroles et champs enrichis sont comparés après normalisation prudente des sauts de ligne. Les ambiguïtés de libellé sont éliminées seulement lorsqu'un élément unique est réellement visible.
- Tests de non-répétition d'un clic retardé, de lecture multiligne et d'un geste envoyé sans preuve d'issue. Aucune modification de CHK Universal Control ni des routes serveur.
- Distribution par la chaîne GitHub Actions existante : APK signé par la clé persistante déjà utilisée, Release et proposition de mise à jour intégrée. L'installation finale reste soumise à Android.

**Important :** les modifications corrigent les erreurs observées et ajoutent des gardes. Une validation réelle sur Suno et YouTube Studio reste nécessaire après installation ; ni la création musicale ni la programmation vidéo ne peuvent être considérées comme réussies sans preuve du site.

## Fiabilité des formulaires TikTok, Suno et YouTube — 29 octobre 2026

- Les éditeurs enrichis reçoivent une seule transaction de saisie. Suppression du `beforeinput` synthétique en double, des événements `input/change` redondants et du repli qui forçait la modification du DOM en cas de refus. Le remplacement et l’effacement incluent les hashtags et autres entités non modifiables.
- Les fenêtres de dialogue visibles sont inspectées avant la bibliothèque située derrière. Champs prioritaires, sélecteurs courts par attribut unique, et indication explicite des listes tronquées.
- La commande directe `keyboard` fonctionne aussi pour le web avec les mêmes contrôles de contexte et de domaine que le transport de compatibilité.
- Navigation visible et en arrière-plan : délai de secours indépendant de la réponse JavaScript. Une réponse tardive ne valide pas une seconde fois la commande ; aucune action n’est rejouée automatiquement.
- Défilement horizontal gauche/droite mesuré, en complément des listes verticales et des colonnes d’heure ciblées.
- Mise à jour par le pipeline signé existant ; aucune modification de l’identifiant du paquet, du jumelage ou des fichiers utilisateur.

Ces correctifs sont vérifiés sur des reproductions locales et par les tests Android. Ils ne garantissent pas les changements futurs des sites. La programmation TikTok du test réel précédent n’a pas été validée ; ne pas la considérer comme effectuée.

## CHK Browser Local 3 — fiabilité YouTube et Suno (préparation après 1.0.454)

- Le ciblage par libellé exact `label:Importer des vidéos` accepte désormais les véritables éléments ARIA `role=menuitem`, notamment les menus YouTube Studio, ainsi que les options et onglets. Les libellés ambigus sont toujours refusés.
- Les menus d'importation sont également prioritaires dans la lecture DOM. Cette amélioration évite les sélecteurs CSS non standards comme `:has-text()`.
- La saisie `browser_type` dans les éditeurs riches préserve la structure de l'éditeur et vérifie le texte réellement rendu, y compris ses sauts de ligne. Une saisie refusée est signalée explicitement, jamais validée à tort.
- Le clavier avancé `chk://keyboard` accepte, après inspection, l'équivalence entre paragraphes visibles et texte saisi ; les valeurs rejetées après le rendu ne sont plus annoncées comme une action MCP réussie.
- Aucune simulation de publication, aucun upload supposé confirmé à partir de `selected`. Une programmation YouTube requiert toujours la preuve `Programmée` avec date/heure correctes.
- Paquet Android `com.chk.agentbrowser`, Local 3, permissions, données et signature persistante inchangés. Aucun changement des trois routes MCP, du serveur PC ni de l'identité Tailscale.
- Vérifications ajoutées : menu YouTube accessible, refus de libellés ambigus, rendu multiligne Suno et saisie réellement rejetée.

**Limite :** ces correctifs améliorent les commandes individuelles, mais ne démontrent pas à eux seuls que le workflow complet de publication YouTube ou de génération Suno aboutit en arrière-plan. Les tests sur les sites réels restent indispensables.

## Sous-titres automatiques synchronisés dans Studio

- Reconnaissance de la parole en local avec Vosk français ou anglais. Le premier téléchargement du modèle peut être nécessaire ; aucun audio n’est envoyé au serveur pour la reconnaissance.
- Les pistes audio découpées et successives sont analysées avec leurs temps source ; les mots reconnus sont regroupés en courts sous-titres placés sur la timeline. Sans piste séparée, Studio peut analyser le son des vidéos.
- Les sous-titres sont visibles dans l’aperçu, modifiables (texte, début, fin), et incrustés dans l’export MP4. Le connecteur peut déclencher la génération avec la révision du projet.
- La reconnaissance de rap ou de musique est approximative : vérifier et corriger texte et horaires. Cette fonction ne réalise pas de synchronisation labiale.

## Récupération des commandes et vision privée CHK

- Clic vérifié : délai de 0,8 à 25 secondes par phase (attente du bouton puis vérification, 50 secondes maximum au total), y compris si une réponse JavaScript n’arrive jamais ; aucun rejeu automatique après résultat incertain.
- Une condition déjà satisfaite produit `already_satisfied`, `action_sent:false`, `outcome_confirmed:false`.
- Local 3 continue de sonder la file pendant les commandes : jusqu’à quatre tâches reçues, résultats persistants séparés, diagnostics indépendants, entrées sur onglets explicitement distincts. Les commandes qui pourraient modifier le même écran restent ordonnées. Compatible avec les baux multiples du serveur PC 1.0.4 existant.
- Délai de secours indépendant du thread d’interface : 45 secondes pour les commandes courantes, 60 secondes pour les clics avec attente ; délais adaptés pour audio et grands fichiers. Les résultats de tâches closes par le serveur sont conservés sans bloquer les suivantes.
- Capture hors écran : rendu de l’onglet existant sur un affichage privé CHK, sans miroir de l’écran du téléphone. Pixels vérifiés par PixelCopy et comparaison de l’état de page ; restauration de l’onglet ensuite. Délai de 6 secondes, repli explicite DOM/cache si le téléphone refuse ce rendu ou si la page change.
- Signature et installation par-dessus l’application existante conservées. Aucun changement du serveur PC ni de l’association.

## Local 3 — contrôle unifié, vision après action et tâches concurrentes (27 octobre 2026)

- Écoute ajoutée via desktop/tool=hearing : vrais extraits WAV de 1 à 5 secondes, mesure des niveaux/silences par passage de 120 secondes maximum, transcription locale fr/en avec position de départ. Les extraits choisis sont transmis au connecteur ; la transcription locale ne téléverse pas le fichier source. Aucun enregistrement automatique du microphone.
- Décodage PCM WAV direct et extraction audio des MP4/compressions prises en charge par Android ; même moteur borné pour les transcriptions.
- Nouveau contrôle intégré via desktop/tool=control : status, observe, act et parallel, utilisables avec le serveur PC 1.0.4 existant sans nouveau jumelage.
- Chaque observation réunit vision et clavier, cible un onglet précis sans changer celui qui est affiché et fournit un identifiant temporaire. La révision est relue avant chaque entrée ; la vision et les champs sont relus après.
- Reçus persistants pour les actions souris/clavier : relire une demande ne rejoue pas le geste ; une interruption reste inconnue jusqu’à inspection. Le geste envoyé et le résultat attendu confirmé sont distincts.
- Curseur visible et indicateur clavier dessinés uniquement dans CHK, sans interception des gestes du propriétaire.
- Lancement groupé de 1 à 4 workflows durables ; entrées concurrentes sur des onglets différents. Verrou partagé souris/clavier par cible et exclusion des gestes natifs conflictuels. Les téléchargements et exports existants peuvent continuer en parallèle.
- Les captures cachées gardent leur indication DOM/cache ; aucun accès aux autres applications ni nouvelle promesse de pixels Android en arrière-plan.
- Tests Android pour les entrées natives/web, les observations périmées, les reçus interrompus, les collisions, les onglets indépendants et les workflows concurrents. Détails et exemples : docs/AGENT_CONTROL.md.

## Local 3 principal — fichiers 6 Go et corrections du navigateur (27 octobre 2026)

- Capacité de fichiers : 6 000 000 000 octets, offsets et tailles 64 bits, reprise par blocs, réservations disque et marge de sécurité. Le sélecteur WebView natif transmet les URI des gros médias ; les copies JavaScript/Blob gardent un plafond mémoire distinct.
- HTTP et HTTPS partagent une politique de navigation, téléchargement, restauration et import ; le canal MCP et les mises à jour restent en HTTPS. Aucun contournement des certificats TLS.
- Jusqu’à 24 onglets, identifiants de session stables acceptés par le champ id du connecteur, sélection indépendante des avertissements HTTP antérieurs.
- Onglets créés en arrière-plan : viewport mesuré pour l’inspection DOM et le sélecteur natif. Les pixels cachés restent explicitement indisponibles ou marqués comme cache.
- Les commandes Studio create/update/render sont raccordées aux véritables opérations du moteur. Une sauvegarde MCP Local 3 exige la révision attendue.
- Téléchargements MCP durables : identifiant stable, suivi download_status, vérification du fichier/MP4 et SHA-256, import facultatif dans workspace_path sans écrasement. Un téléchargement en cours n’est pas déclaré terminé.
- Workflows : téléchargement et opérations navigateur vérifiables, attente de fin sans répéter l’envoi, conservation intégrale des grands résultats dans un fichier référencé.
- Réglages de compatibilité par site : mode ordinateur, cookies tiers, ouverture externe ; caméra/microphone/localisation web soumis au consentement du propriétaire et aux permissions Android.
- PDF : lecture explicite des URL dynamiques et redirections bornées, sans transmettre les cookies à un autre domaine.
- Messages réseau détaillés et reçus anti-doublon disponibles pour les clics standards également.
- Tests : sélection native d’un fichier sparse de 6 Go et lecture de son dernier bloc par la page, lecture au-delà de 4 Go, navigation HTTP, onglets et faux HTTP 503, viewport, téléchargement natif terminé/importé et rejet de HTML déguisé en MP4.

Les 6 Go concernent les fichiers et transferts, pas une allocation RAM. Les plafonds de décodage PDF/images et d’analyse restent bornés. Le moteur de lip-sync phonétique n’est pas ajouté ; la validation MP4 distingue ses contrôles techniques des lèvres et des niveaux audio. Les limites propres aux sites de téléversement restent applicables.

## Local 3 — compatibilité 1.0.4 et confirmation des actions (26 octobre 2026)

- Synchronisation des capacités : négociation du catalogue exact du serveur 1.0.4 après HTTP 400. Les opérations avancées restent accessibles via le canal desktop existant, sans changer de serveur ni de jumelage.
- Téléchargement natif également accessible par `desktop` → `browser` → `download_file` sur le serveur 1.0.4, avec vérification du domaine et transport HTTPS.
- Protocole navigateur 2 dans les diagnostics et les capacités Android.
- Navigation : confirmation du document interactif par son URL et son état JavaScript, sans attendre les ressources tierces lentes. Erreurs réseau et lecture du DOM sont présentées séparément.
- Rechargement de la même adresse : attente de la confirmation Chromium du nouveau document avant toute validation, pour ne pas confondre l'ancienne page avec la nouvelle.
- Clic avec reçu : une nouvelle demande vérifie le résultat du clic précédent sans le rejouer. Le délai de vérification commence au clic effectif, après l'attente du bouton.
- Le reçu reste vérifiable après un changement d'URL consécutif au clic : les paramètres de l'action restent contrôlés, et aucun clic supplémentaire n'est envoyé.
- Ciblage par libellé exact avec `label:Envoyer`, y compris Shadow DOM et cadres de même origine. Refus des libellés ambigus.
- Vision : contrôles DOM actuels conservés si PixelCopy est indisponible. Derniers pixels réellement capturés réutilisables pendant 60 secondes sur le même document, avec âge, source et indication explicite qu'ils ne sont pas actuels. Aucun rendu conservé n'est déclaré comme pixels vérifiés.
- Tests de régression pour le catalogue 1.0.4, les clics différés et les libellés ambigus. Même package et mécanisme de signature persistante, installation par-dessus l'application existante.

Limites : Android ne fournit pas de nouveaux pixels de la WebView cachée ; cette version n'ajoute pas de moteur de lip-sync phonétique ni de validation serveur Grok à partir de la seule sélection d'un fichier.

## Local 3 — fiabilité des commandes Grok et téléchargements (26 octobre 2026)

- Nouveau clic sécurisé `browser_click_when_enabled` : attend qu'un bouton React/ARIA devienne actif, envoie **un seul** clic et vérifie une condition de navigation ou de DOM. Chaque action garde un `receipt_id` sur Android afin de refuser une seconde soumission par erreur de réseau.
- Les statuts « clic envoyé » et « résultat métier confirmé » restent distincts : une génération vidéo n'est acquise qu'après preuve dans Grok.
- Nouveau `browser_download_file` : utilise le gestionnaire Android existant avec attente du résultat réel, cookies WebView et disponibilité dans les fichiers CHK. Pas de téléchargement supposé réussi sur un simple clic de menu.
- Les fichiers injectés dans un champ Grok sont relus après rendu pour observer si la sélection tient et si l'envoi devient actif. Le connecteur **ne prétend pas** certifier le serveur Grok lors de la seule sélection locale.
- Une erreur HTTP 503 mémorisée n'empêche plus la lecture de la page quand le DOM de l'application est réellement chargé ; l'avertissement réseau reste présent dans le résultat.
- Contrôle des boutons `aria-disabled` et `inert` avant clic ; tests de validation ajoutés pour les flèches dynamiques.
- Vision : la lecture DOM reste disponible sans exiger l'écran au premier plan. Android ne fournit pas de véritables pixels PixelCopy d'une WebView cachée : aucun faux aperçu ne sera signalé comme vérifié.
- L'application conserve son identifiant, ses données, les fichiers, les projets Studio et les autorisations du propriétaire. Publication automatique via le workflow Android existant après validation des tests et signature, et installation toujours soumise à la sécurité Android.

## Local 3 — autorisations persistantes et workflows autonomes (26 octobre 2026)

- Réglages : interrupteur propre à Local 3 pour autoriser ou révoquer les commandes automatiques, sous le mode autonome déjà accepté. Aucun changement de l’activation Local 2 ou Render.
- Synchronisation authentifiée de cette autorisation avec le serveur PC : navigation, saisie, fichiers et Studio ne demandent plus une validation serveur à chaque commande autorisée.
- 83 capacités déclarées : outils directs pour l’import web, l’état d’import, la relecture des formulaires et les workflows durables (démarrer, suivre, reprendre, annuler).
- Workflows sans le précédent plafond de 50 étapes, progression paginée et arrêt effectif lors d’une révocation Local 3.
- Une commande interrompue sur Android est signalée comme résultat inconnu, sans rejouer son effet. Les résultats volumineux sont conservés comme fichiers lisibles par blocs.
- Nécessite le serveur PC 1.0.4 pour les autorisations persistantes et les nouveaux outils MCP. Aucun quota de nombre total de demandes ; les formats, tailles des paquets et autorisations du système restent techniques.
- L’alignement des WAV dans Studio n’est pas un moteur de synchronisation labiale ; cette mise à jour n’ajoute pas de moteur lip-sync.
- Même package, même signature permanente, conservation des associations, fichiers, notes et projets.

## Local 3 — vision et liaison Android fiables (26 octobre 2026)

- Vision web/native accessible par browser_inspect et browser_capture, sous le contrôle du partage d’aperçus existant.
- Transport Local 3 indépendant des limites historiques Local 2 : captures et réponses paginées conservées en entier.
- Lecture des résultats volumineux par files_transfer_read, avec date, taille et empreinte de contrôle.
- Synchronisation des 74 capacités après mise à jour, sans refaire l’association ; les anciens serveurs continuent de recevoir leurs commandes et sont signalés dans le diagnostic.
- Réglages : diagnostic Local 3 détaillé, dernière commande et bouton de reconnexion/actualisation des outils.
- Nécessite le serveur Universal Control compatible pour la synchronisation et le retour des images MCP.
- Package, clé de signature persistante, paramètres, fichiers, notes et projets existants conservés.

## CHK Browser Local 3 — troisième connecteur MCP et mise à jour automatique (26 octobre 2026)

- Troisième connexion MCP indépendante dans Réglages : activation/désactivation sans toucher à Render ni Local 2.
- Association à CHK Universal Control par URL HTTPS réelle du serveur personnel et invitation temporaire, sans jeton dans l’APK ni dans les sauvegardes.
- Commandes natives CHK : navigateur/onglets, clavier, pointeur virtuel, fichiers, documents PDF, médias MP3/MP4, Notes et Studio, dans les limites des autorisations Android.
- Diagnostic du canal, reprise après redémarrage, confirmations des commandes, protection contre leur répétition en cas de panne réseau.
- Conservation de la mise à jour intégrée à CHK : Release GitHub signée avec la même identité Android, installation par-dessus et conservation des données.

## Studio — calques et aperçu rendu sur Android (24 octobre 2026)

- Jusqu’à trois incrustations image/vidéo au-dessus de la piste principale, avec début, durée, position, largeur relative et opacité. Sons des incrustations coupés. Les plans et sources restent intacts.
- Piste Calques visible dans la timeline et réglages accessibles depuis la barre Outils. Import depuis les catégories CHK ou le téléphone. Ordre de superposition modifiable.
- Aperçu rendu à la demande en 480p : utilise la même composition Media3 que l’export final pour montrer les calques et les effets. Progression, annulation, cache privé supprimable, retour au mode source après modification. Aucun export final n’est créé par ce bouton.
- Le mode source est identifié clairement ; l’aperçu rendu nécessite un calcul local et n’est pas un effet instantané. Le contrôle MCP accepte la piste layers et ses réglages.
- Validation des bornes des calques, protection de leurs sources contre l’écrasement, empreintes incluses dans les instantanés de file d’export et chemins relatifs inclus à l’import des projets JSON.

## Studio tactile — montage direct sur téléphone (24 octobre 2026)

- Timeline avec curseur central fixe, défilement au doigt, zoom par pincement/boutons et double appui sur la règle pour cadrer le projet. Miniatures vidéo échantillonnées dans le plan, pas une image répétée unique.
- Poignées tactiles de découpe avec durée affichée pendant le geste ; limites de source, vitesse et durées photo respectées. Appui long pour réordonner les plans. Les sources originales restent intactes.
- Sélection directe des segments audio et texte. Outils contextuels horizontaux avec boutons lisibles, au lieu de huit icônes comprimées sur une ligne. Aperçu vidéo agrandi et état d’export superposé.
- Vitesse de 0,25× à 4× avec curseur, durée résultante et écoute. Volume indépendant des plans et des segments audio, de 0 à 100 %, appliqué à l’aperçu et au MP4 exporté. La commande MCP video_editor_timeline accepte le même réglage volume.
- Duplication immédiatement après le plan choisi. La piste musicale séquentielle est raccourcie à la fin du montage après découpe/changement de vitesse ; annuler restaure le projet antérieur.
- Import multiple depuis le sélecteur Fichiers CHK à miniatures, catégories et recherche, sans recopier les médias déjà présents. Les imports du téléphone restent accessibles.
- Projets, historique persistant, contrôle MCP et signature Android existants conservés. Le moteur reste une piste vidéo séquentielle, une suite audio et les textes par plan ; les filtres/animations GPU gardent leur aperçu brut explicitement indiqué et leur rendu à l’export.

## Importation — mêmes dossiers que Fichiers (24 octobre 2026)

- Nouveau sélecteur CHK plein écran : Images, Vidéos, Audio, Documents et Récents utilisent les catégories et dossiers du gestionnaire Fichiers, sans déplacement des médias.
- Miniatures, grille/liste, recherche dans les sous-dossiers, tri et sélection multiple conservée entre dossiers. Bouton Importer explicite et liste de sélection consultable.
- Les formats refusés par le site restent visibles et expliqués ; filtre optionnel. Formats acceptés MIME/extensions/valeurs séparées par virgules corrigés. Les fichiers au-delà de la première page sont accessibles.
- Lecture du catalogue et vérification des fichiers en arrière-plan. Fichiers déplacés, annulation et changement de page n’annoncent aucun succès.
- Fichiers Android reste disponible pour Photos, Téléchargements et les fournisseurs autorisés. Aucun changement de serveur MCP, de signature ou de données utilisateur.

## Importation web Local 2, session Android et formulaires vérifiés

- Importer les fichiers CHK dans les sites depuis le MCP Windows existant, y compris 1.3.0, via `desktop` / `tool:browser`. Découverte par `files_browser_capabilities`.
- Transfert local des gros MP4 par flux vers la WebView, y compris en arrière-plan ; reçu contrôlé et journal anti-doublon. La sélection du fichier et la fin du téléversement sur le site restent distinctes.
- Conservation des mêmes onglets et du DOM lorsque l'écran navigateur est détruit en mode autonome ; réattachement au retour dans CHK.
- Remplissage et relecture des champs dynamiques, dates, heures, options et descriptions. Programmation avec contrôle des champs, du compte et de la preuve finale via le journal de publication existant.
- Aucun changement de serveur, de lien MCP, de permissions Android, de signature APK ou de données utilisateur. Android peut toujours interrompre le processus ; les sites peuvent imposer une vérification humaine.

## Vidéos 9:16 — lecteur CHK en plein écran (23 octobre 2026)

- Depuis Fichiers, un MP4 ouvre directement le lecteur vidéo dédié, et non plus l'afficheur texte de documents.
- Vidéo verticale affichée sur toute la largeur en mode ajusté, sur fond noir, sans bandes latérales grises générées par l'ancien conteneur 260 dp.
- Bouton « Remplir l’écran » / « Afficher toute la vidéo » pour choisir entre plein écran recadré et image complète.
- Le JSON technique n'apparaît plus sous la vidéo ; les métas TXT restent consultables et copiables séparément.
- Les commandes MCP `files_open` conservent la confirmation de visibilité du lecteur.

## Local 2 — reconnexion, service Android et diagnostics (23 octobre 2026)

- Reconnexion agit aussi sur Local 2 ; réveil après changement de réseau et retour dans CHK, sans répéter une commande en cours.
- Maintien du service idempotent, reprises espacées après arrêts rapprochés et arrêt de notification respecté pour les deux canaux.
- Erreurs HTTP/DNS/TLS/délai distinctes, compteurs Local 2 séparés de Render, historique des commandes identifié par canal.
- État du service, refus de démarrage et dernier motif de fin de processus signalé par Android, sans attribuer arbitrairement chaque destruction à Android.
- La disponibilité du service MCP Windows derrière Funnel reste distincte de la présence Tailscale ; un HTTP 502 côté PC nécessite toujours un diagnostic PC.

## Render MCP — dossiers visibles et renommage de fiches (22 octobre 2026)

- Corrige l’écart entre le chemin affiché « Documents » et le chemin de stockage « Categories/Documents ». Les commandes MCP existantes acceptent désormais `Documents/...`, `Images/...`, `Vidéos/...` et `Audio/...` en plus des chemins réels ; les anciens chemins et le contenu des dossiers sont conservés.
- `browser_files_list(path="")` annonce `visible_categories` avec le chemin simple et le chemin canonique. Les commandes existantes de lecture, aperçu, renommage, copie et corbeille fonctionnent dans ces sous-dossiers, sans nouveau service Render et sans PC Windows.
- Régression Android ajoutée : liste, lecture texte/binaire, renommage, corbeille/restauration, protection contre la traversée des dossiers.
- Ce correctif concerne les fichiers **importés dans CHK**. Les fichiers d’autres applications et les répertoires Android externes continuent à exiger une autorisation explicite du propriétaire via le sélecteur système (SAF). Aucun accès root, aucune suppression de protection Android.
- Mises à jour : même application, même package et même signature Release persistante via GitHub Actions ; données privées conservées à l’installation par-dessus la version précédente.

## Local 2 — efficacité des requêtes et état du navigateur (22 octobre 2026)

- Passerelle HTTPS 1.1.0 : diagnostic sans récursion Supabase, catalogue réel de 13/20 outils, identité vérifiée lorsqu'elle est disponible et connexion Android séparée de la preuve d'exécution/affichage.
- `server_info` retourne aussi le canal Android ; conseils de lots persistants et de suivi sans renvoi d'une commande incertaine, délai de transport adapté à Windows.
- Correction Android : `workspace_status` consulte la vraie WebView sur le fil principal, puis le stockage sur IO. Corrige l'erreur de fil WebView en commande individuelle et dans `browser_batch`.
- Même serveur, même URL, mêmes permissions et signature APK ; aucune réinstallation du relais Windows requise.

## Fichiers — ouverture intégrée, métas copiables et lecteurs locaux (22 octobre 2026)

- Un appui sur META_A_COPIER.txt ouvre le contenu directement dans CHK, avec sélection et Copier tout. Recherche, Markdown simple, validation JSON/JSONL stricte et tableaux CSV/TSV.
- Lecture seule par défaut. Édition volontaire des textes jusqu’à 1 Mo ; nouvelle copie UTF-8 ou remplacement explicite protégé par SHA-256 avec sauvegarde en corbeille. Les gros textes sont lus progressivement.
- Détection du contenu par signature, encodage et structure des paquets. Les extensions trompeuses et formats non pris en charge ont des avertissements ; le secours hexadécimal n’exécute rien.
- Visionneuse locale PDF, extraction DOCX/XLSX/PPTX/OpenDocument, images et lecteur Media3 selon les codecs disponibles. ZIP consultables sans extraction, sélection d’entrées par MCP, protections de taille et de chemin ; SQLite en lecture seule.
- Le lecteur audio intégré de Fichiers reste disponible. Les aperçus et conversions d’images respectent rotation et miroir EXIF, sans modifier la source.
- Copies converties en PNG/JPG/WEBP ; conversions documentaires simples à partir de textes, JSON et CSV/TSV. Aucune sortie existante écrasée.
- Catalogue natif v5 : files_open, files_detect_format, files_copy_content, files_search_content, files_convert, files_extract_archive, files_database, files_verify et files_batch. Les 13 outils Local 2 existants restent utilisables. files_open confirme seulement une visionneuse chargée et au premier plan.
- Limites détaillées dans docs/UNIVERSAL_FILES.md : pas encore de lecture native de tous les formats propriétaires, éditeur Office fidèle, 3D/CAD, archives non ZIP ou PDF professionnel complet. Les mises à jour et la signature habituelles sont conservées.

## Studio — photos, montage MCP et exports sur Android (22 octobre 2026)

- PNG, JPG/JPEG et WEBP utilisent le mode image natif Media3, avec durée de 1 à 60 secondes et cadence 24/30/60 fps dans le projet. Le lecteur de pistes vidéo n’est plus appelé pour ces photographies.
- Import multiple jusqu’à 100 médias ; les photos sont ajoutées avec une durée initiale de 5 secondes, réglable dans Découper. Miniatures et prévisualisation acceptent aussi les photos.
- Ouverture des projets de montage JSON depuis Fichiers, validation avant changement du projet actif, résolution des chemins relatifs. Un JSON ordinaire conserve son ouverture habituelle.
- Timeline visible : déplacement des plans par appui long, zoom/panoramique avec positions de début et fin. Historique annuler/rétablir conservé par projet après fermeture ; sauvegarde atomique et récupération du brouillon le plus récent.
- MCP Local 2 : découverte Studio, import de projet, opérations atomiques sur la timeline avec révision, réglages, textes, filtres, durées, mouvements et historique. Les actions passent aussi par les 13 outils du relais Windows 1.3.0 existant.
- File durable de 1 à 10 projets par demande, jusqu’à 40 entrées conservées. Les projets sont figés, leurs sources contrôlées par SHA-256, leurs destinations distinctes et sans écrasement. Un request_id rejoué n’ajoute pas une seconde série. Écran Exports dans Studio et commandes MCP pour consulter, suspendre et reprendre.
- Après arrêt du processus, les exports actifs deviennent interrompus ; Reprendre vérifie le MP4 existant avant une nouvelle tentative. La notification de rendu protège la succession des exports ; Annuler suspend aussi la file.
- Avant publication : contrôle de durée, présence de la musique demandée et décodage d’une image au milieu de chaque plan, comparaison avec la source pour détecter un plan noir inattendu. Un échec conserve la sortie précédente.
- Relais Windows 1.4.1 : catalogue android_media étendu à Studio ; aucune réinstallation nécessaire pour utiliser les nouvelles actions avec android_action.
- Ce lot n’ajoute pas encore de composition vidéo multipiste avec superpositions, transitions croisées, masques, LUT, transcription automatique, mixeur audio parallèle, proxies ni export 4K. Les pistes vidéo et audio restent séquentielles. Aucun générateur vidéo ni rendu sur PC.

## Local 2 — fichiers, documents et transferts vérifiés (21 octobre 2026)

- Catalogue Android version 4 avec schémas paginés : `android_action` → `files_capabilities`. Compatible avec le serveur Windows 1.3.0 déjà installé.
- Imports binaires jusqu’à 512 Mo, blocs de 48 Ko, point de reprise durable, rejeu de bloc identique sans doublon, contrôle SHA-256 final et publication atomique. Exports par blocs de 8 Ko avec contrôle de version.
- Édition texte avec contrôle du SHA-256 lu et sauvegarde récupérable en corbeille. SHA-256 et présence des fichiers, copie de dossiers, sauvegardes ZIP et extraction protégée dans un nouveau dossier. Les destinations existantes sont refusées ; quota de 5 000 entrées et 512 Mo décompressés.
- Création locale de PDF, DOCX, XLSX, PPTX, JSON, CSV et TXT sans service cloud. Extraction native des valeurs XLSX et textes PPTX. Documents Office simples, éditables, sans macros ni moteur de calcul ; l’édition fidèle d’un document Office arbitraire n’est pas incluse.
- Dossiers Android externes : création de sous-dossiers dans les accès persistants autorisés. Les exports sont relus et leur SHA-256 comparé avant confirmation.
- Les aperçus JPEG sont adaptés à la taille du transport. Un résultat volumineux est conservé intégralement dans `Fichiers/AgentResults`, avec chemin et SHA-256, au lieu d’un JSON tronqué.
- Tâches persistantes étendues aux documents, archives, vérifications et montage. Attente d’un export existant puis vérification du MP4, sans relancer l’export en cas de délai.
- Contrôles locaux automatiques à la première ouverture après une mise à jour, avec fichiers synthétiques uniquement ; bilan affiché dans Diagnostic. La navigation, les accès externes et le rendu vidéo dépendent de leurs conditions réelles et ne sont pas certifiés par ce test de stockage.
- Relais Windows 1.4.0 : 20 outils, dont 7 spécialisés Android ; copies PC ↔ Android en arrière-plan, reprise et SHA-256. L’installateur existant conserve la configuration et l’URL privée ; aucune création de nouveau serveur.
- Le pack Windows est joint à cette même Release après ses tests Windows. Les nouveaux outils spécialisés exigent cette mise à jour du relais ; les nouvelles actions Android restent utilisables avec les 13 outils de Windows 1.3.0.
- Vérifications : tests Android de stockage, formats, reprise, ZIP malveillant et tâches ; lecture indépendante des documents réellement produits par Android. Signature permanente et mise à jour APK intégrée conservées.

## Local 2 — onglets Android partagés et fichiers indépendants (21 octobre 2026)

- Les commandes Local 2 utilisent les véritables onglets du navigateur Android, y compris lorsque CHK passe derrière ChatGPT ou Réglages. Elles ne basculent plus vers le moteur distinct du relais Render.
- Si Android ferme l'activité du navigateur, Local 2 indique qu'il faut rouvrir CHK ; aucune navigation cachée n'est déclarée visible. Les fichiers restent utilisables sans navigateur ouvert.
- Fichiers, dossiers et tâches Local 2 fonctionnent lorsque Render est désactivé. Le canal d'origine et le consentement autonome sont contrôlés séparément ; désactiver Local 2 interrompt ses commandes.
- Une navigation n'est confirmée qu'après chargement et lecture du document réel. Le résultat distingue page affichée et page prête pour le retour dans CHK. Les erreurs HTTP, délais et changements d'onglet produisent un résultat non confirmé.
- `browser_tabs` accepte les opérations list, new, close et switch ; `browser_open_url` conserve son option new_tab.
- La création d'un dossier vérifie sa présence dans le stockage Android. Les écrans Fichiers sont actualisés après une opération réussie.
- Les clics Local 2 utilisent `expected_selector`, `expected_text` ou `expected_url_contains` pour vérifier le résultat, avec protection contre le double clic. Une condition manquante bloque le clic. La saisie est relue dans le champ après les événements de la page ; une valeur annulée par le site n'est pas déclarée confirmée.
- Réglages et Diagnostic séparent connexion Local 2, mode autonome, disponibilité du navigateur, exécution, acquittement PC et preuve d'affichage.
- Tests Android ajoutés avec Render désactivé, sur le vrai WebView et le stockage de test. Le package, la signature persistante, les données et la mise à jour intégrée sont conservés.

## Correctif Local 2 — connexion Android vérifiée (21 octobre 2026)

- Suppression du faux état « connecté » lorsque le PC répond HTTP 200 avec une erreur MCP ou sans canal Android.
- Vérification du nom du serveur avant la connexion ; contrôle des réponses de commande et de l'acquittement des résultats.
- Compatibilité automatique avec Windows MCP 1.3.0 lorsque Tailscale Funnel retire le préfixe /mcp : nouvelle tentative ciblée sur le même PC, sans réinstallation du serveur.
- Diagnostic dans Réglages : hôte réellement contacté, version PC, route utilisée, âge du dernier échange et suivi de commande ; l'URL privée complète reste masquée.
- Les nouveaux serveurs Windows 1.3.1 exposent une empreinte d'installation commune à server_info, android_status et au canal Android. Le serveur 1.3.0 ne fournit pas cette empreinte ; le diagnostic l'indique.
- Rafraîchissement continu de l'état Local 2, maintien du service et reprise après mise à jour lorsque seul Local 2 est activé.
- Tests de protocole Android et tests HTTP des différentes routes authentifiées.

## CHK Agent Browser — MCP Local 2 Android (21 octobre 2026)

- Deux transports indépendants dans Réglages : relais Render existant et nouveau MCP Local 2 via le PC Windows.
- Le nouveau canal Android communique avec CHK Home MCP sur HTTPS, sans requêtes applicatives vers Render ni Supabase pour ce canal.
- Le navigateur CHK conserve ses fonctionnalités et ses données ; les commandes navigateur Local 2 sont filtrées.
- Le serveur Windows propose 13 outils, dont le nouveau pont Android, en conservant ses dix outils fichiers/vidéo.
- La connexion et l'exécution des commandes via Local 2 nécessitent la nouvelle version du serveur Windows installée sur le PC ; sans celle-ci, le relais Local 2 reste indisponible.
- L'application Android conserve son identifiant de package et le mécanisme de mise à jour signé existant.

## CHK Agent Browser — collecte des commentaires X/TikTok (19 octobre 2026)

- Nouvelle action MCP `collect_public_comments` autorisée dans `browser_task_submit`, compatible avec les onglets visibles et autonomes. Le moteur de tâches reconnaît également `scroll` pour les séquences lecture/défilement.
- Collecte locale bornée de 1 à 8 URL HTTPS de publications X ou de vidéos TikTok, jusqu'à 15 défilements par publication (90 au total), plafond de 500 commentaires par lot.
- Lecture des commentaires réellement présents dans le DOM de la WebView (pas d'API privée ni de contournement de connexion, de CAPTCHA ou de restrictions de plateforme). Les pages inaccessibles ou les redirections vers Google Play sont déclarées comme telles.
- Déduplication SHA-256 sur le texte normalisé, suppression des mentions de comptes et des URL intégrées aux commentaires, sans conservation du pseudonyme des auteurs.
- Écriture locale dans Fichiers CHK : `Presidentielle_2027/commentaires_<id>_001.jsonl` et `commentaires_<id>_rapport.json`. Sorties fractionnées en petits fichiers pour rester sous 64 Ko ; identifiants de lots uniques.
- Essai d'affichage WebView de bureau uniquement lors de l'ouverture des vidéos TikTok par le collecteur ; restauration de l'agent utilisateur initial après collecte. Les commentaires TikTok peuvent rester bloqués côté plateforme.
- Aucun calcul automatique d'intention de vote : commentaires, vues et likes ne sont pas assimilés à des bulletins. Tests Android ajoutés pour limites, URLs, anonymisation et autorisation de la tâche.
- Le package Android, la signature persistante, les fichiers existants et le relais Render restent inchangés.

## Correctif urgent Fichiers — renommage et lisibilité (18 octobre 2026)

- **Renommage sans risque pour le format :** le nom du fichier est modifié sans exposer son extension à l'édition. `.mp4`, `.mp3`, `.jpg` et les extensions composites d'archives sont automatiquement conservées.
- Fenêtre compacte, claire et à contraste élevé ; saisie du nom sur plusieurs lignes, nom initial pré-sélectionné et extension affichée séparément en lecture seule.
- Coller un nom contenant déjà l'extension n'ajoute plus un doublon `.mp4.mp4`.
- Noms de fichiers plus lisibles : grille à deux colonnes, miniatures et cartes plus hautes, plusieurs lignes de titre ; bouton d'options individuel visible.
- Les actions de création/import utilisent aussi la nouvelle fenêtre de saisie plus lisible.
- Tests Android supplémentaires pour la conservation réelle des extensions, la fenêtre de renommage, les textes longs et les cartes de la grille.
- Aucun changement des routes Render, de l'identité Android, de la signature persistante, du navigateur, du Cut ni des données conservées.

## CHK Publication Agent · 18 octobre 2026

- Outils MCP de publication et programmation via les tâches locales existantes : `publication_prepare`, `publication_status`, `publication_list`, `publication_cancel`, `publication_submit`.
- Préparation de campagnes organiques multi-plateformes, métadonnées, hashtags, médias locaux, calendrier ISO avec fuseau et journal anti-doublon.
- Sécurisation du clic final : domaine HTTPS exact, identité du compte vérifiée dans le document, médias non modifiés, preuve visible avant confirmation ; pas de répétition d'une tentative incertaine.
- Historique des publications dans Réglages ; aucune collecte de mots de passe, aucune modification des routes Render.
- Les publicités payantes restent en préparation uniquement. Aucun achat ni engagement budgétaire automatique.
- Tests Android pour les domaines sociaux, la persistance, les états incertains, le verrouillage des comptes et les promotions payantes.

## Session protégée et Fichiers virtualisés (18 octobre 2026)

- La navigation dans Fichiers utilise désormais RecyclerView + GridLayoutManager + DiffUtil, ce qui ne crée des vues et miniatures que pour les fichiers affichés à l'écran.
- Les catégories, dossiers, opérations par lot, recherche, grilles, listes et Notes conservent les mêmes chemins et paramètres.
- La session MCP autonome garde son onglet lorsque le navigateur visible passe en arrière-plan : plus de chargement silencieux ni d'écrasement de la dernière page autonome.
- Les deux moteurs WebView partagent les cookies Android, mais pas l'état JavaScript des formulaires ; un même moteur unique demeure un chantier séparé.
- Une nouvelle action de tâche MCP `resume_visible_page` ouvre explicitement dans un nouvel onglet autonome l'URL mémorisée de la dernière page visible ; cela ne copie jamais les champs et ne remplace pas l'onglet MCP courant.
- Le relais Render et les routes existantes restent inchangés ; aucune activation de SSE sans contrat serveur confirmé.
- Signature persistante, identité Android et système de mise à jour GitHub conservés.

## CHK Agent Browser — MCP rapide et ergonomie (18 octobre 2026)

- Session sûre : le retour à l'application ne remplace plus automatiquement l'onglet visible par la page du moteur MCP autonome. Action explicite « Reprendre la page MCP » dans le menu navigateur.
- Restauration économe : seuls les onglets réellement ouverts chargent la page à la reprise ; les autres attendent leur sélection. Suppression de la double navigation lors de la création d'un onglet.
- Navigation : la barre inférieure se masque au défilement vers le bas et revient en remontant ; favicons affichés lorsque disponibles dans la grille d'onglets.
- MCP : interrogation du relais plus fréquente lorsque l'application est au premier plan (1,2 s au lieu de 3 s en régime normal), sans augmentation de la fréquence en arrière-plan et avec temporisation des erreurs.
- MCP : limitation des reconnexions rapprochées lors des changements de Wi-Fi ou de réseau mobile.
- Diagnostic : latence réseau, moyenne mobile, nombre d'échanges réussis/échoués et durée de dernière commande.
- Batterie : option explicite de mode éco dans Réglages, désactivée par défaut pour préserver la continuité de la connexion en veille.
- Fichiers : la sélection multiple ne reconstruit plus intégralement la liste, ne perd plus le défilement et ne redécode plus toutes les miniatures à chaque sélection.
- Tests : nouvelles assertions Java pour le mode de polling réactif et test Android de restauration différée des onglets.
- La signature Android, le package, les routes Render et les données existantes sont conservés. Aucun changement au Cut Vidéo indépendant.
- Restent à valider sur un appareil réel : autonomie batterie, performances sur dossiers très volumineux et navigation sur comptes tiers connectés.

## Import vidéo CHK haute qualité via sélecteur natif (16 octobre 2026)

- Nouveau chemin d'importation pour `browser_upload_workspace_file` : les fichiers explicitement désignés dans CHK Files sont fournis au WebView par URI Android `content://`, sans recopier leur contenu dans le relais Render ni encoder le média en base64.
- Préparation locale jusqu'à 512 Mo par sélection, avec contrôle du nom, de la taille, de la destination HTTPS et du document de navigation ; un seul téléchargement est remis au champ demandé.
- Le navigateur cherche un bouton visible « Sélectionner des fichiers » associé au champ du site, puis effectue un toucher natif borné pour solliciter `onShowFileChooser` ; les WebViews visible et autonome utilisent le même chemin.
- Un sélecteur qui ne s'ouvre pas, une navigation pendant l'opération ou une réception non confirmée ne sont jamais considérés comme des publications réussies.
- La méthode JavaScript historique reste uniquement un repli pour les petits fichiers (32 Mo maximum) ; les médias volumineux ne sont pas dupliqués en mémoire du moteur JS.
- Test Android ajouté pour un fichier vidéo de 34 Mio, sans compresser ni supprimer la source. Validation réelle sur YouTube Studio requise après installation de l'APK.

## Navigation rapide, gestion des onglets et traduction EN/FR (16 octobre 2026)

- Onglets en grille de cartes inspirée des navigateurs mobiles : voir, ouvrir, sélectionner ou fermer un onglet.
- Menu Web réorganisé et bouton de traduction dans la barre d’adresse.
- Traduction de texte directement dans la page : anglais vers français, français vers anglais et retour au texte original. Les modèles ML Kit sont téléchargés au premier usage, puis fonctionnent hors ligne ; les pages HTML et cookies ne sont pas envoyés au relais.
- Jusqu’à 12 onglets dans la session visible et dans le moteur MCP autonome, au lieu de 8 pour ce dernier.
- Commandes Android nouvelles : `new_tab`/`open_tab`, `list_tabs`, `close_tab`, `translate_page`. Compatibilité `tabs`, `switch_tab`, `close_popup` conservée.
- Les nouvelles commandes peuvent être exécutées via `browser_task_submit` sans ajouter d’outil direct au relais (mode autonome requis). L’enregistrement d’outils MCP directs distincts sur Render reste une opération indépendante.
- Les URLs de création via MCP doivent être HTTPS publiques. Les autres espaces Fichiers, Cut, Studio et Notes ne changent pas.
- Test instrumenté de création, sélection, inventaire et fermeture d’onglets. Conservation de l’application et de sa signature pour préserver les données lors de l’installation.

## Lecteur universel IA — documents, images, audio et vidéo (12 octobre 2026)

- Lecture des fichiers PDF par extraction native PDFBox (jusqu'à 8 pages par demande), et reconnaissance OCR locale des pages scannées avec ML Kit.
- Lecture du contenu des DOCX, et détection de texte dans les images JPG, PNG, BMP et WebP.
- Aperçu d'une page PDF sous forme d'image; réglage du consentement aux aperçus respecté.
- Lecture des PDF HTTPS ouverts dans la WebView avec les cookies de la session en cours : téléchargement temporaire en cache, lecture seule, fichier effacé à la fin et refus des redirections HTTP.
- Transcription locale des pistes audio et vidéo par Vosk en français et en anglais, avec modèle open source téléchargé au premier usage (environ 40 Mo), puis utilisation sans réseau. Aucun envoi d'audio à Render.
- Nouveaux outils MCP version 3 `browser_document_read`, `browser_document_page`, `browser_media_transcribe` et `browser_media_model_status`; les outils précédents continuent de fonctionner.
- Les fichiers, la clé Android de signature, les données et les réglages MCP restent inchangés lors de la mise à jour.
- Limites : les formats médias dépendent des codecs Android, OCR/ASR ne sont pas infaillibles, aucune lecture des fichiers d'autres applications sans import autorisé.

## Cinq outils IA — souris, vision, fichiers, tâches et terminal

- Vrais gestes tactiles Android dans CHK et ses pages web : clic, double-clic, appui long, déplacement et retour ; canvas et commandes natives inclus.
- Vision des fenêtres, menus, messages et coordonnées ; captures de CHK sous le contrôle du partage d’aperçus existant.
- Sélection et plans de 500 fichiers : renommage en série, classement, copie, déplacement, corbeille et transformations texte ; bilan individuel et reprise sans répéter les réussites.
- Accès aux dossiers externes sélectionnés et autorisés par Android, avec retrait des accès depuis Réglages.
- Tâches locales de 50 étapes avec vérifications, journal durable, pause, reprise et annulation ; résultats incertains signalés.
- Terminal CHK Script pour les traitements de fichiers autorisés et conversion de texte/JSON/Markdown, avec aperçu avant exécution.
- Le clavier Google, les données existantes et la même URL MCP sont conservés. Aucun service d’accessibilité ni accès root ajouté.

## Clavier agent MCP — saisie native et formulaires web

- Nouvel outil réservé à ChatGPT : saisie dans les dialogues et écrans CHK ainsi que dans les pages web, sans remplacer le clavier Google de l’utilisateur.
- Texte et nombres, insertion au curseur, sélection, effacement, navigation entre champs, annulation/rétablissement et touche Entrée.
- Remplissage de plusieurs champs avec bilan individuel ; cases et choix pris en charge, sans envoi automatique du formulaire par un lot.
- Ciblage des contrôles observés et contrôle des valeurs, y compris après les mises à jour des scripts web ; erreurs et résultats incertains explicités.
- Compatible avec l’outil MCP existant, la même adresse et le même accord autonome. Les champs protégés restent exclus.
- Quatorze nouveaux tests Android, ajoutés aux 45 parcours existants.

## Audit des fonctions et confort d’utilisation — 11 octobre 2026

- Recherche dans les sous-dossiers des catégories et dans le dossier ouvert ; recherche globale des dossiers en plus des fichiers.
- Archives et formats non reconnus accessibles dans Documents ; accueil conservé avec les six catégories.
- Recherche séparée pour Fichiers et Notes, conservée lors des changements d’écran et recréations Android ; Retour ferme d’abord la recherche.
- Choix grille/liste et tri mémorisés.
- Téléchargements encore en cours, en pause ou en échec exclus des imports ; vérification renouvelée avant la copie.
- Opérations multiples : bilan des réussites et échecs, poursuite du lot après une collision, sélection des éléments non traités conservée.
- Indicateur ChatGPT visible, avec état de connexion ou de reconnexion et accès aux réglages ; icône Cut cohérente dans chaque espace.
- Liens ouverts depuis Cut et Notes respectés au lancement ; pas de nouvel onglet Cut dupliqué lors d’une recréation Android.
- Fermer une nouvelle note vide ne crée plus de note Sans titre.
- Une erreur de recherche de mise à jour n’empêche plus toute nouvelle tentative pendant 24 heures ; nouvelle tentative automatique possible après dix minutes au prochain démarrage.
- Huit nouveaux tests Android de non-régression, ajoutés à la suite navigateur, import HTML, Fichiers, Notes, Studio et vrais exports MP4 Cut.

Installation via Réglages, par-dessus la version existante avec la même signature Android. Les projets, fichiers, notes et paramètres MCP sont conservés.

## Cut Studio : automatisation native à la demande (2026-10-11)

- Le **Cut Vidéo intégré à CHK Agent Browser**, et non l'application Cut Vidéo indépendante, peut découper des vidéos MP4 depuis Fichiers CHK via une commande MCP.
- `browser_files_write_text` sur `CutVideo/cut_inbox.json` démarre l'export local Media3, dans un sous-dossier du navigateur, sans déplacer ni supprimer la source.
- `CutVideo/cut_status.json` contient l'état vérifiable (`running`, `completed`, `failed`, `cancelled`), le nombre de morceaux et le dossier de sortie.
- `CutVideo/cut_cancel.json` permet une annulation ciblée par identifiant de demande.
- L'interface Cut Studio propose un aperçu, les modes rapide/personnalisé/rogner, et une bibliothèque organisée par dossiers.
- Le planning MCP préexistant reste indépendant : aucune publication distante n'est considérée accomplie sans vérification sur le réseau.
- Ni Render ni l'application externe Cut Vidéo ne sont modifiés par cette mise à jour du navigateur.

NOUVEAU — Fichiers CHK organisés par catégories.

- Accueil « Mes fichiers » épuré : uniquement les six icônes Images, Vidéos, Audio, Documents, Téléchargements et Récents ; aucun dossier sous les icônes.
- Dossiers visibles et accessibles à l'intérieur de chaque catégorie, avec navigation et retour Accueil.
- Bouton Créer / Importer contextuel ; nouveaux dossiers classés automatiquement sous Categories/Images, Videos, Audio, Documents.
- Dossiers et MP4 historiques inchangés sur disque ; toujours accessibles depuis leurs chemins MCP et depuis les catégories, sans migration destructrice.
- Recherche, tri, import multiple, fichiers et corbeille conservés.

ACTUALISATION CUT STUDIO — X sans programmation : fiche prête à publier immédiatement, sans date/heure ni alarme Android. L'import MCP accepte X sans horodatage. Une publication ne passe à « Publié » qu'après confirmation explicite. Les rappels YouTube/TikTok/Instagram restent locaux et ne sont pas des programmations certifiées sur les réseaux.

NOUVEAU — Cut Vidéo directement dans CHK Agent Browser.

- Nouvel onglet Cut dans la navigation mobile, sans modifier l'application Cut Vidéo autonome.
- Découpe MP4 hors ligne : 15, 30, 60, 90 secondes ou personnalisée, début/fin, exports séquentiels Media3.
- Bibliothèque des extraits dans Fichiers CHK/CutVideo ; lecture et partage des MP4.
- Rappels Android locaux pour YouTube, TikTok et Instagram ; fiche de publication immédiate sans rappel pour X.
- Liens directs vers les outils de création des réseaux via la WebView existante, formulaires validables sur place.
- Copie des métadonnées et import depuis le presse-papiers ; gestion multi-comptes CHKNOIRSHADOW et QG.
- Suivi local « Programmé », « À publier », « Publié » ; l'état Publié est une validation manuelle, pas une garantie API.
- Copie du planning dans CutVideo/publications.json consultable via les outils MCP Fichiers.
- Tests Android de non-régression.

Fiabilité : conservation des données existantes, de la signature permanente et du mécanisme de mise à jour intégrée. Les publications ne sont pas expédiées automatiquement : elles doivent être confirmées sur les sites ou par une API autorisée.

Mise à jour générale de fiabilité du navigateur, des fichiers, des notes et du Studio.

- Récupération des onglets après interruption du moteur WebView ; message et action pour rouvrir la page.
- Téléchargements avec noms distincts et prise en compte du nom envoyé par le site.
- Imports multiples plus robustes, noms longs et Unicode conservés, destination du sélecteur restaurée.
- Import web lié à la page autorisée ; abandon des actions retardées lorsque la commande expire ou est arrêtée.
- Réponses MCP conservées en JSON complet ; dépassements explicites au lieu de réponses corrompues ou bloquées.
- Sauvegarde des notes pendant une rotation d’écran sans doublon.
- Annulation/relance des exports isolée ; protection supplémentaire des sources audio.
- Studio : file de sauvegarde, attente avant fermeture, arrêt des vérifications quand l’écran du Studio est masqué.
- Mise à jour : téléchargement identique réutilisé et vérification de l’APK en arrière-plan dans Réglages.

Même application et même signature Android. Installer par-dessus la version existante, sans désinstaller.

## YouTube Shorts : préparation et reçu exact
- Préparer les métadonnées des brouillons en lot, relire la confirmation de date et d’heure et bloquer la répétition du clic pour le même Short. Les anciens parcours restent inchangés.
- Les formulaires non reconnus restent à traiter manuellement. Voir docs/LOCAL3_YOUTUBE_SHORTS.md.
