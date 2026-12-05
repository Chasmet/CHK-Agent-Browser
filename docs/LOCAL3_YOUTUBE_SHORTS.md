# YouTube Shorts : préparation et reçu exact (Local 3)

Ces opérations ne remplacent ni les règles de consentement de Local 3 ni les contrôles de YouTube. L'import se fait avec le mécanisme de fichiers déjà disponible. Vérifier la réception des fichiers sur Studio, puis ouvrir leurs brouillons Shorts. Ne jamais relancer un transfert dont le résultat est incertain.

## Préparer plusieurs brouillons en un lot

Envoyer un workflow Local 3 ordinaire avec une étape `desktop / tool=browser / operation=youtube_short_metadata_prepare` par brouillon (par exemple cinq). Chaque étape prend `expected_host: "studio.youtube.com"`, `tab_id`, `channel_id`, `video_id`, `title`, `description`. Utiliser une étape de vérification `youtube_short_metadata_verify` avec les mêmes arguments et `expect: { "verified": true }`. Le workflow retient le résultat de chaque étape. Il ne téléverse, ne programme et ne publie rien. La saisie se limite au titre et à la description ; ouvrir d'abord le panneau Détails, vérifier l'identifiant Short et utiliser des textes de 100 caractères maximum.

Reprendre avec l'identifiant initial du workflow. Après une coupure, relire les champs du brouillon avant toute nouvelle écriture. Si Studio n'offre pas un identifiant Short vérifiable ou si sa page change, l'opération s'arrête.

## Programmer explicitement, une seule fois

Hors workflow, `youtube_short_schedule_once` prend les mêmes arguments, `owner_authorized: true` uniquement après accord de l'utilisateur et `schedule_at` avec date, heure et décalage explicite (ex. `2026-12-10T18:00:00+01:00`). Ouvrir Visibilité > Programmer avec l'heure validée dans Studio et le contrôle de droits terminé. La commande exige le premier plan, la section Shorts de la bonne chaîne, le lien du Short, son titre, les contrôles terminés et un formulaire exact, notamment le fuseau. Elle refuse les dispositions non reconnues au lieu de choisir un autre bouton.

Le clic unique est journalisé par chaîne et identifiant Short avant d'être envoyé. Changer d'identifiant de commande ne permet pas de le répéter. Le résultat à ce stade est **en attente**, pas « programmé ». Une tâche interrompue après cette étape doit aller directement à la lecture du reçu.

## Relire le reçu

Dans l'onglet de la tentative, utiliser `youtube_short_schedule_receipt` avec les mêmes paramètres, sans `owner_authorized`. Seule la boîte de confirmation Studio liée au même Short et au même titre, avec la date complète et l'heure attendues, peut confirmer la programmation. Un écart affiché par Studio remonte comme `schedule_mismatch` (par exemple 18 h 30 au lieu de 18 h). La preuve observée est conservée localement. Un bouton activé, une valeur dans un formulaire, `Changes saved` ou un affichage de date sans heure ne suffit pas. Si la confirmation disparaît avant d'être lue, contrôler manuellement l'heure du Short existant, sans relancer la programmation.

Notes de validation : les tests automatisés emploient des pages synthétiques et ne publient rien sur des comptes réels. Certaines variantes de langue ou de disposition Studio ne sont pas reconnues ; ne pas contourner ces refus.
