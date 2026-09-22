# Copilote Contrôle Interne

Application Android d'assistance **en direct** pour un collaborateur qui conduit une procédure de contrôle interne (entretien, revue de procédure, prise de connaissance).

Elle transforme un questionnaire en copilote de séance :

1. **transcrit la conversation au fil de l'eau** (reconnaissance vocale du système, français) ;
2. **repère les questions abordées** et les passe en « évoquée », avec la **citation horodatée** qui l'a déclenchée ;
3. **garde sous les yeux ce qui reste à poser**, section par section, avec la **relance à utiliser** quand un sujet n'a été qu'effleuré ;
4. **produit le compte rendu** de séance : questions traitées avec leurs citations, questions non traitées, sujets à creuser, actions à suivre, transcription complète — partageable en PDF et en markdown.

Public visé : collaborateurs juniors, pour qui le questionnaire est autant une **checklist de non-oubli** qu'un **guide de relance**.

## Aperçu de l'interface

![Écran de séance](docs/maquette-apercu.png)

Maquette de l'écran de séance (couleurs de la charte CNCC, bleu #004787 et terracotta #D66C54) :
à gauche le questionnaire avec l'état de chaque question et la citation entendue, à droite la
transcription en direct, en bas la question suggérée avec sa relance. Le fichier `docs/maquette.html`
est cliquable et rejoue une séance simulée.

## Principes

- **L'humain garde la main.** L'application propose (question évoquée), le collaborateur valide (« répondue », « sans objet »). Toute détection est réversible et tracée : chaque passage automatique en « évoquée » est signalé (vibration + message) avec un bouton **Annuler**.
- **Tout reste sur l'appareil.** Audio, transcription et compte rendu sont écrits dans le stockage privé de l'application. Aucun serveur, aucun compte, aucune télémétrie — et **pas de permission Internet** dans le manifeste (SPEC §7).
- **Traçabilité.** Chaque question porte l'heure, la citation exacte, le niveau de confiance et l'origine (auto ou manuel). L'empreinte SHA-256 de l'audio conservé figure dans l'en-tête du compte rendu.
- **Rien ne se perd.** La séance est journalisée au fil de l'eau dans un fichier local : après un crash ou une batterie vide, l'accueil propose de **reprendre la séance interrompue** ; les séances passées restent consultables dans l'**historique**.

## Écrans

- **Préparation** : dossier client (avec rappel des derniers dossiers), participants pré-remplis depuis la trame, choix du questionnaire, **import d'une trame JSON** du cabinet sans republier l'application, réglages (sensibilité de la détection, reconnaissance vocale hors ligne), reprise de séance interrompue, historique des séances.
- **Séance** : bandeau d'état (à l'écoute / en pause / erreur), progression, question suggérée avec relance (un tap l'amène dans la liste, « Suivante » l'écarte), filtres par état, sections repliables, glisser une carte à droite = répondue / à gauche = sans objet, notes, actions (qui / quoi / quand), vraie pause (audio + transcription + chrono ensemble), écran maintenu allumé, capture protégée par un service de premier plan. Sur tablette ou en paysage large : questionnaire et transcription côte à côte.
- **Revue** : questions non traitées, sujets à creuser, actions, génération du compte rendu (PDF paginé + markdown, audio conservé joint) et partage ; retour en séance possible tant qu'on n'a pas enchaîné.
- **Fin de séance** : confirmation avant d'arrêter la capture, puis choix du sort de l'audio — conserver (le fichier est alors intouchable) ou effacer immédiatement.

## Questionnaires embarqués

Les trames sont des fichiers YAML du dossier [`questionnaires/`](questionnaires), converties en JSON embarqué par `tools/export_trames.py`.

| Trame | Questions | Sections |
|---|---|---|
| Cycle achats | 52 | 10 |
| Cycle paie et personnel | 51 | 10 |
| Cycle trésorerie | 50 | 10 |
| Prise de connaissance — entité et contrôle interne | 20 | 4 |

Chaque question porte : la formulation à l'oral, la **réponse attendue** (ce qui prouve que la réponse est complète), une **relance**, les **mots-clés** utilisés pour la détection automatique, et les pièces justificatives à demander.

La trame de prise de connaissance suit la démarche de la **NEP-315** (prise de connaissance de l'entité et de son environnement, identification et évaluation des risques) et les thèmes des outils CNCC correspondants. Aucun document CNCC n'est reproduit ici : les trames sont des questionnaires de travail rédigés pour l'application.

## Qualité des données

```bash
python3 docs/verifier_trames.py      # structure, identifiants, mots-clés, doublons, longueur des questions
python3 tools/export_trames.py       # YAML → assets JSON de l'application
./gradlew testDebugUnitTest          # tests unitaires du moteur d'appariement
```

## Compilation

```bash
export ANDROID_HOME=/chemin/vers/android-sdk
./gradlew assembleDebug     # APK de test
./gradlew assembleRelease   # APK signé (clé lue dans ~/.secrets/keystores-android/)
```

L'APK de production est publié dans les [releases](../../releases).

## Feuille de route

- **v1.1 (cette version)** : reprise de séance interrompue et historique ; import de trames JSON ; vraie pause ; service de premier plan et écran allumé ; annulation des détections ; filtres, sections repliables et gestes ; deux volets sur tablette ; fenêtre de contexte et appariement par frontière de mots ; rapport horodaté avec empreinte SHA-256 de l'audio et PDF paginé ; réglages (seuil de détection, STT hors ligne) ; suppression de la permission Internet.
- **v1.2** : moteur de transcription locale whisper.cpp (comme `transcripto-stream`) en remplacement du moteur système, pour un fonctionnement entièrement hors ligne.
- **v1.3** : deuxième niveau d'appariement (embeddings locaux) pour détecter une réponse formulée sans les mots-clés de la trame, et arbitrage par un modèle local.
- **v1.4** : trames ventes, stocks et immobilisations ; écoute d'un passage audio depuis une citation.
- **v2** : distribution des trames depuis le cabinet, sans republier l'application.

## Licence

Code sous licence MIT (voir `LICENSE`). Les trames de questionnaires sont des documents de travail du cabinet, libres d'adaptation.
