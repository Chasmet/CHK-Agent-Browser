# CHK Browser Local 3 — mode PC réel

Mis à jour en décembre 2026.

L'ancienne bascule de compatibilité ne modifiait que le User-Agent. La WebView est désormais mesurée à une largeur cible de 1366 ou 1920 dp avant d'être réduite visuellement pour l'écran Android. La largeur CSS de la page est ensuite relue pour vérifier l'effet réel.

## Utilisation
- Toucher PC pour Mobile / Ordinateur ; appui long pour choisir 1366, 1920 ou Automatique.
- Transport MCP existant : action desktop, tool browser, operation get_viewport, set_viewport ou full_page_scan.
- Liste les onglets, récupère leur ID et cible l’onglet sans changer l’onglet visible. Exemple : {"tool":"browser","operation":"set_viewport","tab_id":"tab-…","expected_host":"play.google.com","mode":"desktop","width":1366}
- Exemple de lecture : {"tool":"browser","operation":"get_viewport","tab_id":"tab-…","expected_host":"play.google.com"}
- Vérifie `verified:true`, le `tab_id`, la largeur native et `dom.client_width`. `INDETERMINATE` ne confirme pas le changement. Un identifiant inconnu n’est jamais remplacé par l’onglet actif. Sans identifiant, les commandes restent compatibles avec l’onglet actif.
- Exemple de scan : {"tool":"browser","operation":"full_page_scan","expected_host":"play.google.com"}
- Exemple de diagnostic : {"tool":"browser","operation":"get_page_status","expected_host":"play.google.com"}
- Auto : bureau pour play.google.com et github.com ; mobile ailleurs.
- Le réglage distant ne change ni les préférences persistantes du site ni ses autres onglets. Il reste sur l’onglet et le domaine jusqu’à sa fermeture ou remplacement.
- Pas de rechargement par défaut, pour conserver les saisies. Le User-Agent peut rester celui du document courant jusqu’à la prochaine navigation. Pour un site qui exige une nouvelle requête en mode PC, utiliser `reload:true` uniquement après avoir protégé les saisies en cours.

## Limites
Le scan de l'ensemble du DOM est borné à 260 contrôles et n'est PAS une capture visuelle multi-défilement. La largeur CSS mesurée ne prouve pas le succès des clics ou de la publication. La reprise de transferts binaires, la capture par tuiles et le zoom/pan piloté restent au programme. Les modes n'affectent pas les paramètres de Tor, les données utilisateur ni le mécanisme de signature.
