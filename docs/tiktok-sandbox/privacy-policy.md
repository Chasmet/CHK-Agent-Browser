# Politique de confidentialité — CHK Auto TikTok (Sandbox)

**Version 1 — 17 décembre 2026.** Éditeur : Sync 30 Numérique, entreprise individuelle MBOUP CHEIKH AMADOU BAMBA (SIREN 903337699, France). Contact professionnel et demandes relatives aux données : [skypieachannel@gmail.com](mailto:skypieachannel@gmail.com).

## 1. Périmètre et état du service

Cette notice concerne **CHK Auto TikTok**, le module expérimental de connexion TikTok dans Cut Vidéo de CHK Agent Browser (`com.chk.agentbrowser`). Elle accompagne les [conditions d'utilisation](terms-of-service.md). Elle ne remplace pas les politiques propres aux sites visités dans le navigateur, à YouTube ni aux autres services externes. Le module est réservé aux comptes expressément autorisés dans le Sandbox TikTok. Il ne fait pas d'envoi public automatisé ni de programmation distante.

Le code de la version Android 1.0.834 contient le module de test ; le relais OAuth reste désactivé tant que la configuration et les vérifications préalables ne sont pas terminées. Aucun transfert réel par ce nouveau module n'est présenté comme testé ou approuvé par TikTok à la date de cette notice. Les traitements décrits ci-dessous sont ceux prévus lors de l'activation limitée des essais.

## 2. Données traitées et finalités

| Données | Finalité |
| --- | --- |
| État de session OAuth, code d'autorisation, vérificateur de session, jeton d'accès temporaire | Associer le compte de test choisi et autorisé auprès de TikTok. |
| Identifiant ouvert TikTok (open_id) et nom d'affichage | Identifier sans ambiguïté le compte et vérifier l'autorisation. Le module ne demande ni contacts, ni messages privés, ni liste d'abonnés. |
| Fichier MP4 choisi, taille et empreinte SHA-256, chemin local, fiche Cut, date de rappel et texte préparé localement | Préparer et vérifier le contenu, éviter les doublons. L'API d'envoi utilisée ne transmet pas la légende ni le rappel de date. |
| Identifiant de transfert TikTok, état distant, progression, horodatage et reçu associé | Vérifier le résultat, conserver une trace locale et empêcher un second envoi incertain. |
| Informations techniques de connexion (adresse IP et données réseau éventuellement traitées par les intermédiaires lorsqu'ils fournissent le service) | Établir la connexion, prévenir les abus et diagnostiquer les incidents. |

La permission OAuth `user.info.basic` permet l'identification du compte. `video.upload` permet l'envoi d'un fichier en brouillon. Le module lit le nom d'affichage et l'identifiant ; il ne récupère pas l'avatar dans sa requête actuelle. Le mot de passe TikTok est saisi exclusivement sur l'interface d'authentification TikTok, jamais dans Cut. Le contenu n'est pas envoyé sans confirmation explicite sur le téléphone. Si l'utilisateur active Local 3, les reçus de Cut sans jeton peuvent être consultés par le connecteur autorisé ; les autorisations sont distinctes de TikTok. Les métadonnées et les dates préparées dans Cut ne constituent pas une publication réelle.

Les traitements d'association et d'envoi facultatifs reposent sur le consentement de l'utilisateur et sur l'exécution de la fonctionnalité qu'il demande, selon l'opération concernée. La prévention des doublons, la sécurité et le diagnostic strictement nécessaire relèvent de l'intérêt légitime de l'éditeur à sécuriser son service. Refuser ou retirer l'autorisation ne bloque pas les autres fonctions de Cut ; le module TikTok ne peut alors pas envoyer de brouillon.

## 3. Destinataires et transferts

- **TikTok** reçoit les demandes d'autorisation et d'identification ainsi que le fichier vidéo sélectionné lors d'un envoi confirmé. Android transmet le MP4 directement aux endpoints TikTok autorisés via HTTPS. TikTok traite ensuite ce contenu selon ses propres conditions et sa politique de confidentialité, accessibles dans TikTok.
- **Render**, hébergeur du relais OAuth existant Sync30 API, intervient dans l'échange du code d'autorisation et la remise unique du jeton à Cut. La région configurée est Oregon, États-Unis. Le module ne transfère pas le fichier vidéo au relais OAuth. Render publie son [accord de traitement des données](https://render.com/dpa). L'éditeur doit vérifier l'applicabilité effective des garanties de transfert et la configuration des journaux avant d'activer des essais avec des données personnelles.
- **Connecteur CHK Local 3 / ChatGPT**, uniquement si l'utilisateur l'a autorisé : lecture du reçu de transfert et des informations de la fiche Cut nécessaires à la tâche. Aucune clé OAuth ni jeton ne figure dans ce reçu.
- **GitHub** héberge cette documentation publique et le dépôt, sans recevoir par ce module les jetons ou les fichiers MP4 des essais. Sa propre politique s'applique à la consultation du site.

Aucun engagement de localisation exclusivement européenne n'est donné. L'éditeur vérifiera les garanties applicables aux transferts hors EEE et les destinataires avant activation ; les informations sur ces garanties peuvent être demandées au contact professionnel. Le module n'intègre pas de publicité ni de profilage commercial dans le flux TikTok décrit.

## 4. Conservation et sécurité

- Les sessions OAuth du relais sont valides au plus dix minutes. Le résultat est supprimé après sa récupération unique ; les sessions expirées sont purgées lors des requêtes suivantes et le stockage est en mémoire, non dans une base de données dédiée.
- Les jetons d'accès sont utilisables dans Cut au maximum une heure, ou moins selon l'expiration fournie par TikTok. Ils ne sont pas enregistrés dans le journal, ni renouvelés automatiquement. Les comptes expirés sont écartés lorsqu'ils sont relus ; la déconnexion retire le compte de la mémoire applicative.
- Les fiches, fichiers et reçus locaux restent dans l'espace Cut pour la gestion de l'historique et la prévention des doublons. Aucun délai d'effacement automatique des reçus n'est implémenté dans cette version : ils sont conservés jusqu'à suppression appropriée ou effacement des données locales. L'utilisateur peut demander un effacement ciblé au contact ci-dessus ; il ne doit pas effacer l'ensemble de ses données Cut pour cela. Les sauvegardes Android, si activées, peuvent inclure ces reçus et fichiers selon la configuration du système.
- La durée de conservation des journaux techniques de l'hébergeur et des éventuels connecteurs doit être confirmée avant activation. Le code du relais ne journalise pas volontairement les codes OAuth, jetons ou corps des échanges ; la configuration effective des intermédiaires doit être validée.

La communication API repose sur HTTPS ; le secret client est réservé au relais et ne doit pas être embarqué dans l'APK ni inscrit dans le dépôt. La vérification d'identité du compte et les reçus évitent les confusions et les renvois automatiques. Aucune sécurité absolue n'est promise.

## 5. Contrôle et droits

L'utilisateur peut refuser l'autorisation TikTok, interrompre un essai, dissocier le compte dans Cut et retirer l'accès de l'application dans les paramètres TikTok. La dissociation locale ne révoque pas automatiquement l'autorisation côté TikTok. Un brouillon doit être géré dans TikTok ; le supprimer dans Cut ne garantit pas sa suppression chez TikTok. Les autres données de Cut ou YouTube ne sont pas supprimées par ce processus.

Dans les conditions prévues par le RGPD, il est possible de demander accès, rectification, effacement, limitation, portabilité, opposition et retrait du consentement, sans remettre en cause le traitement effectué avant le retrait. Écrire au contact professionnel en précisant le module et les données concernées, sans transmettre de mot de passe ni de jeton. Il est également possible de saisir la [CNIL](https://www.cnil.fr/). Il n'y a pas de décision automatisée produisant un effet juridique ou similaire dans le flux expérimental décrit.

## 6. Évolution

Cette notice décrit le périmètre du Sandbox. Elle sera réexaminée si la configuration, les destinataires, les traitements ou les durées changent, et complétée avant toute mise à disposition publique ou extension des autorisations. Informations techniques : [documentation du module](../CUT_TIKTOK_SANDBOX.md) ; [documentation TikTok Sandbox](https://developers.tiktok.com/docs/en/add-a-sandbox).
