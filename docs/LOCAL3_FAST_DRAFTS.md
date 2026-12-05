# Lots vérifiés et suivi des programmations (Local 3)

Ces opérations passent par les transports Android existants. La préparation, l’envoi approuvé et sa vérification sont trois opérations distinctes.

## Lot de préparation

Envoyer un seul workflow Local 3 (`task_run`) avec une étape de type `browser_batch_plan`. Utiliser un identifiant unique de workflow, l’onglet déjà affiché et son URL HTTPS exacte. Le plan réutilise des sélecteurs réellement observés sur la page, jamais des coordonnées devinées.

```json
{
  "id": "lot-demo",
  "steps": [{
    "id": "preparer",
    "action": "browser_batch_plan",
    "args": {
      "tab_id": "tab-identifiant-observe",
      "expected_host": "example.com",
      "expected_url": "https://example.com/studio/drafts",
      "row_selector": ".draft-row",
      "label_selector": ".filename",
      "caption_selector": ".caption",
      "slot_selector": ".slot",
      "items": [{
        "id": "creation-a",
        "media_label": "creation-a.mp4",
        "caption": "Création A",
        "slot_text": "05/12/2026 18:00",
        "steps": [
          {"phase":"open_editor","selector":"#edit-a","name":"Modifier","expect_selector":"#editor-a"},
          {"phase":"caption","selector":"#caption-a","scope_selector":"#editor-a","expect_selector":"#caption-a"},
          {"phase":"save_editor","selector":"#save-a","name":"Enregistrer le brouillon","scope_selector":"#editor-a","expect_selector":"#row-a .caption-saved"}
        ]
      }]
    }
  }]
}
```

Les valeurs sont fictives. L’éditeur d’une ligne doit lui appartenir ou y être relié par des attributs observables. Les phases autorisées sont `open_editor`, `caption`, `open_calendar`, `choose_day`, `choose_hour`, `choose_minute`, `save_schedule` et `save_editor`. En particulier, un bouton nommé « Publier maintenant » n’est utilisable comme ouvre-calendrier que s’il est relié au véritable sélecteur d’heure de la ligne. Le lot ne permet ni téléversement, ni soumission finale, ni changement de compte, ni navigation.

Suivre son état par `task_status`. Pour une préparation complète, attendre `state=completed` et `draft_batch.all_rows_verified_together=true`. `elapsed_ms` mesure la durée du lot Android ; `submission_commands` compte la commande de préparation, pas les lectures d’état ni les actions du site. Une valeur de DOM momentanément modifiée ne suffit pas : la légende et l’heure doivent réapparaître ensemble dans la bonne ligne après enregistrement. Si la page est remplacée ou si une écriture est incertaine, relire avant de reprendre ; ne pas relancer avec un nouvel identifiant à l’aveugle.

## Cibler un contrôle

`desktop / tool=browser / operation=resolve_target` demande `expected_host`, un `role`, un `name` exact, éventuellement `tab_id`, `scope_role`, `scope_name` ou `scope_text`. Sans nom, un SVG n’est identifiable que par un indice observé et un conteneur précis. La réponse `semantic_state=resolved` indique le sélecteur observé, son URL exacte et si le contrôle se trouve hors écran. Rien n’est cliqué. La recherche est limitée au document principal ; une ambiguïté ou un dépassement ne renvoie pas de cible utilisable.

Pour un clic vérifié déjà autorisé, conserver le `selector` obtenu et fournir les mêmes critères dans `semantic_target`, avec `semantic_document_url` égal à l’URL observée. Le navigateur recontrôle la cible juste avant le clic, dans le même document. Ce contrôle ne remplace ni le reçu anti-doublon ni la preuve finale et ne donne aucune autorisation supplémentaire.

## Reçus et progression

- `publication_receipt_status` : `id` de publication ; `upload_id` et `upload_progress_selector` observé facultatifs. Distingue la sélection locale, le pourcentage visible, l’éventuel blocage hors premier plan et une confirmation déjà acquise. Zéro pour cent n’est pas une acceptation du site.
- `publication_reconcile_batch` : jusqu’à huit `ids` de publications disposant déjà de preuves enregistrées ; lecture de la liste liée. Une même ligne ne compte jamais pour deux demandes. Si la preuve manque, le résultat reste non confirmé : aucune seconde soumission n’est déclenchée.
- Ces lectures acceptent `expected_host` et, si nécessaire, `tab_id` sans changer l’onglet affiché.

Compatible uniquement avec les interfaces dont les contrôles et les preuves peuvent être relus. Aucun facteur de vitesse garanti : la connexion, la taille du fichier et le traitement externe restent indépendants du navigateur. Les tests de cette version n’utilisent aucun compte réel et n’envoient aucune publication.
