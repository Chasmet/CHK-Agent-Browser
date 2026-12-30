# Aperçus autonomes de fichiers CHK

Le mode autonome doit être activé sur le canal concerné. Dans `workspace_status`, vérifier `background_preview_version=1` et `preview_sharing`. Les aperçus exigent le partage des aperçus. Les fichiers doivent se trouver dans l’espace privé CHK. Un fichier externe nécessite au préalable un import depuis un dossier déjà autorisé ou une autorisation Android. Aucun chemin absolu, fichier caché ou lien vers un autre espace n’est accepté.

## Choisir une action

| Action Android | Usage |
| --- | --- |
| `files_inspect` | Détection, décodage ou analyse structurelle du GLB, métadonnées et SHA-256 par défaut. Aucun JPEG. Pour un contrôle rapide, passer `compute_sha256=false`. |
| `files_render` | Rendu hors écran et mesures, avec JPEG si possible. Utiliser `metadata_only=true` pour recevoir uniquement les observations. Pages dès 1. |
| `files_preview` | Même moteur pour les connecteurs d’aperçu existants. Échec explicite si aucun JPEG vérifié. Le paramètre historique PDF `page` est indexé à partir de 0. |
| `files_open` | Dans CHK au premier plan, ouvre le lecteur. Avec `background=true`, écran éteint ou CHK en arrière-plan, analyse en privé et renvoie les observations sans montrer la fenêtre. Si le partage est coupé, seule l’inspection est effectuée. |

Le serveur privé direct publie `browser_files_render` et `browser_files_inspect`. Local 2 et Local 3 acceptent `android_action` avec `action` et `args`. La passerelle PC mise à jour permet aussi `android_files` avec `operation=render` ou `inspect`. Consulter `files_capabilities` avec le nom de l’action comme filtre. Pour les connecteurs qui affichent un ancien catalogue, utiliser l’action générique déjà disponible.

## Exemple de lecture d’une animation

```json
{
  "action": "files_render",
  "args": {
    "path": "Documents/modele.glb",
    "width": 640, "height": 640,
    "yaw": 45, "pitch": 10, "zoom": 1.2,
    "animation_index": 0, "time_s": 0.5,
    "test_animation": true
  }
}
```

Le relais qui propose uniquement `browser_files_preview(path)` accepte aussi le chemin `Documents/modele.glb#chk-preview?yaw=45&pitch=10&zoom=1.2&animation_index=0&time_s=0.5`. Un nom existant identique au chemin entier a priorité. Pour un PDF, le suffixe `#chk-preview?page=2` désigne la deuxième page. Pour un média, `#chk-preview?time_s=5` vise la cinquième seconde. Ce relais peut ne montrer que le JPEG.

Avec `browser_task_submit`, utiliser une étape `files_render` ou `files_inspect` dotée d’un identifiant. Le journal renvoie les observations sans enregistrer le JPEG. Une vérification peut exiger `render_verified=true` et `animation_verified=true`. Pour contrôler une animation, comparer deux vues prises avec les mêmes paramètres de caméra. La mesure de mouvement porte sur deux poses. Une pose immobile ou un mouvement très discret peut rester non confirmé.

## Interpréter les résultats

- `opened` indique l’ouverture du fichier. `visible` se rapporte à la fenêtre CHK et reste faux hors écran. `content_verified` concerne le décodage testé. `render_verified` confirme la production de pixels. Dans le lecteur GLB actif, utiliser la capture native et vérifier `capture_source=glb_surface_pixelcopy`.
- `expected_size` et `expected_sha256` servent à contrôler une référence connue. Une discordance provoque une erreur. `integrity_verified` ne devient vrai qu’après comparaison de l’empreinte complète avec une valeur fournie. Cela ne garantit ni l’absence de contenu malveillant ni le décodage de toutes les pages ou pistes.
- Les modèles GLB 2.0 avec ressources intégrées sont limités à 128 Mio. Dimensions de 64 à 1024 px, inclinaison de −89° à 89°, zoom de 0,1 à 8. La caméra est définie à chaque requête. `animation_index=-1` montre la pose initiale. Un rendu 3D peut être refusé par le pilote ou la mémoire disponible.
- Les extraits Office utilisent le texte accessible. Les archives ZIP présentent leur répertoire. Pour un binaire inconnu, consulter l’extrait hexadécimal et le diagnostic. Les macros et exécutables ne sont jamais lancés. Les formats audio et vidéo dépendent des décodeurs Android. La forme d’onde est calculée sans émission sonore.
- Les indicateurs `interactive_at_start`, `interactive_at_end`, `device_idle_at_start` et `chk_foreground_at_request` décrivent les conditions observées. Écran éteint et veille profonde sont distincts. Un arrêt forcé du service ou la suspension du réseau par Android peuvent différer le travail.

## Contrôle sur appareil

Garder le partage autorisé, lancer une demande depuis un autre appareil pendant que les réglages Android sont visibles, puis répéter écran éteint. Vérifier les indicateurs avant et après le rendu, la signature du fichier, le JPEG et le compteur de commandes écran éteint. Contrôler après réveil que la session répond sans réexécuter une écriture passée. Les tests Android automatisés de ce dépôt éteignent l’écran seulement sur un émulateur non sécurisé.
