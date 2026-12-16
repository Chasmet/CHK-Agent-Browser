# YouTube Data API dans Cut Vidéo
Cette intégration ne modifie pas les rappels locaux et ne publie pas automatiquement les anciennes fiches. Elle utilise Google Identity Services et YouTube Data API v3, dans CHK Agent Browser, sans automatisation du navigateur ni nouveau serveur.

## Configuration Google nécessaire (une fois)
1. Dans Google Cloud Console, activer YouTube Data API v3. Configurer l'écran de consentement OAuth et la liste des utilisateurs de test ou la publication adaptée au projet.
2. Ajouter un client OAuth Android : package **com.chk.agentbrowser**, empreinte SHA-1 du certificat de signature **Release existant**, obtenue à partir de l'APK signé avec apksigner. Pour les tests debug, client Android séparé com.chk.agentbrowser.debug et certificat debug correspondant.
3. Scope demandé : youtube.force-ssl (nécessaire pour videos.update après le téléversement privé). Le code n'expose aucune commande de suppression ni d'accès aux commentaires. Pas de clé API, secret client, mot de passe ni jeton dans le dépôt. Le jeton d'accès est seulement conservé en mémoire pendant la session (50 min maximum). Une nouvelle autorisation peut être nécessaire après expiration ou redémarrage.
4. Dans Cut > Réglages > YouTube API, autoriser séparément CHKNOIRSHADOW (musique) et QG (général), choisir le compte Google et confirmer le titre **et l'identifiant de chaîne** renvoyés par Google. Si plusieurs chaînes sont accessibles, le code refuse de deviner ; choisir le bon compte/chaîne avant de poursuivre. Une même chaîne ne peut pas être liée aux deux profils.

## Utilisation
Créer une programmation locale YouTube publique avec une date future ; puis sélectionner la fiche dans YouTube API et choisir les déclarations "destiné aux enfants" et "contenu réaliste altéré ou synthétique". Il est également possible d'initier les envois via le MCP existant après autorisation.
Le MP4 est d'abord envoyé de façon resumable avec status.privacyStatus=private et sans date (il ne peut donc pas devenir public lors d'un transfert lent). Une fois la vidéo identifiée et la chaîne vérifiée, videos.update attribue status.publishAt seulement si la date est encore future de plus de cinq minutes. Une lecture videos.list confirme identifiant de chaîne, date et état du téléversement. La fiche locale et la vidéo source restent intactes. Un état scheduled signifie réellement confirmé à l'instant de lecture. Les limites de chaîne, traitements, réclamations ou règles YouTube peuvent encore bloquer la publication.

## MCP (fichiers CHK)
Lire d'abord CutVideo/publications.json pour obtenir les identifiants locaux existants. Écrire via files_write_text sur CutVideo/youtube_inbox.json :
```json
{"operation":"status"}
```
```json
{"operation":"schedule","entries":[{"schedule_id":"ID-LOCAL-EXISTANT","made_for_kids":false,"synthetic_media":true}]}
```
Les déclarations ne sont pas déduites : elles doivent correspondre à chaque contenu, validées par le propriétaire. Jusqu'à 25 fiches par lot, transferts séquentiels. Une fiche est refusée si l'alias n'a pas un jeton actuellement autorisé. Le retour queued n'est pas une confirmation. Lire CutVideo/youtube_status.json pour voir le reçu ; les états sont queued/uploading/uploaded_unverified/scheduled/published/failed_before_upload/unknown. La présence d'un reçu interdit le double upload en cas d'effet incertain. Aucun jeton ni URL de session de transfert ne figure dans les reçus. 
Pour vérifier un identifiant distant déjà obtenu : 
```json
{"operation":"verify","schedule_id":"ID-LOCAL-EXISTANT"}
```
La vérification ne publie ni ne modifie la vidéo distante. Pour reprendre l'attribution de date sans nouvel upload si un reçu possède déjà video_id : operation=schedule_existing avec schedule_id. Une programmation distante différente est refusée. Les fonctions de reprogrammation/annulation distante (différentes des rappels locaux) ne sont pas incluses dans cette première intégration ; utiliser YouTube Studio. Après un incident à effet incertain, contrôler YouTube Studio avant toute nouvelle tentative.
Les limites par projet sont consultables dans Google Cloud Console. Ne pas confondre quota API et limite d'envoi d'une chaîne. Aucun frais engagé par cette modification.

## Validation
Tests Android CutYoutubeApiTest : génération de payload, date UTC, règles de chaîne, HTTPS, requête MCP invalide. Les tests réseau réels exigent la configuration Google et le consentement volontaire. Ne jamais prétendre qu'une chaîne est connectée sans résultat réel.
