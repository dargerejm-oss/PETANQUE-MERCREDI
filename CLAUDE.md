# Règles du projet
- Tout en français (textes de l'appli, messages, explications).
- Ne jamais commiter de keystore ni de mot de passe.
- Interface : étapes numérotées, bandeau « Où j'en suis », bouton Aide, gros boutons, TERMINÉ bien visible.
- Pas de chrono de partie.
- Pour changer la version : app/build.gradle (versionCode + versionName).
- Quand un bouton, un écran ou un mode change : mettre à jour l’aide intégrée (FORM et Aide dans index.html), le site formation/index.html, puis copier index.html à la racine vers app/src/main/assets/index.html (la copie APK app/src/main/assets/index.html reçoit les mêmes changements, sans l’écrire par-dessus l’autre).
