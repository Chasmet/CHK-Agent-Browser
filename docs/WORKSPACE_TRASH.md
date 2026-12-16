# Corbeille native du gestionnaire CHK
Remplace la fenêtre « Toucher pour restaurer » du module Fichiers / Notes par un écran clair avec titre, compteur, taille, recherche, tri par date/nom/poids, liste virtualisée, sélection et actions de restauration ou suppression définitive.
- Inventaire complet : aucune limite de 100 fichiers ni de 50 notes ; anciennes API de lecture préservées.
- Vider la corbeille demande confirmation explicite, affiche le nombre d'éléments et ne touche que l'inventaire sélectionné à l'ouverture du dialogue. Aucun vidage automatique.
- Suppression des fichiers : UUID enregistré dans la base de corbeille seulement ; vérification physique et suppression de l'enregistrement après succès ; pas de suivi des liens symboliques. Si suppression partielle, l'élément restant reste répertorié. Les restaurations concurrentes sont sérialisées.
- Notes : suppression seulement si toujours en corbeille et révision identique ; jamais d'effacement d'une note active.
- Restauration : dossier parent sélectionné traité avant ses fichiers ; conflits de destination conservés avec message d'erreur.
- Aucun changement de format SQLite, données historiques intactes, pas de suppression irréversible automatique via le MCP.
Tests Android WorkspaceTrashTest : inventaire au-delà de 100, suppression récursive et protection des fichiers actifs, lien symbolique, restauration, protection des notes actives/restaurées.
