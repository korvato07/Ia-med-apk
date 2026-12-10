# MedGemma Chat (Android)

Chatbot d'avis médical **100 % hors ligne** basé sur **MedGemma 2 E4B** (Google, HAI-DEF),
exécuté sur le téléphone avec **LiteRT-LM** (GPU + Multi-Token Prediction, repli CPU).

## Fonctions
- Téléchargement du modèle (~4,7 Go) en arrière-plan, avec reprise automatique en cas de coupure
- Ou import d'un fichier `medgemma-2-e4b-it.litertlm` déjà téléchargé
- Chat en streaming (réponse affichée mot par mot), bouton Stop, nouvelle conversation
- Pièces jointes : photos de la galerie, appareil photo, PDF
  - PDF texte : texte extrait (PdfBox) et ajouté au contexte (≈12 000 caractères max)
  - PDF scanné : 3 premières pages envoyées en image au modèle
- Jusqu'à 4 images par message, redimensionnées à 1024 px

## Obtenir l'APK
Pousse ce dossier sur GitHub : le workflow **Build APK** compile l'APK
(onglet *Actions* > dernier run > artefact `MedGemmaChat-apk`).
Un tag `v1.0.0` crée aussi une Release avec l'APK.

En local : Android Studio (JDK 17, SDK 36) puis *Build > Build APK(s)*, ou `gradle :app:assembleRelease`.

## Premier lancement
1. Crée un compte sur huggingface.co, ouvre la page
   `litert-community/medgemma-2-e4b-it-litert-lm` et accepte les conditions HAI-DEF.
2. Crée un token d'accès **Read** (Settings > Access Tokens) et colle-le dans l'appli.
3. Lance le téléchargement (Wi-Fi conseillé).

## Matériel
Android 12+ (arm64), 8 Go de RAM conseillés (~4–5 Go utilisés par le modèle), 6 Go de stockage libre.

## Avertissement
Google indique que MedGemma 2 n'est pas validé pour les décisions cliniques.
Les réponses sont informatives et ne remplacent pas un médecin. Urgence : 15 / 112.
