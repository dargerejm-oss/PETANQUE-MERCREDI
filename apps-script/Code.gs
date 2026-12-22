// Pétanque Mercredi : donne les réponses du formulaire à l'appli, sans publication CSV.
// À coller dans Extensions > Apps Script de la feuille « Inscription Pétanque Mercredi (réponses) ».
// Puis : Déployer > Nouveau déploiement > Application web
//   - Exécuter en tant que : moi
//   - Qui a accès : Tout le monde
// Copier l'adresse qui se termine par /exec et la coller dans « Lecture automatique » de l'appli.

// Colonnes à ne jamais envoyer à l'appli (adresse e-mail des inscrits).
var COLONNES_PRIVEES = ['Adresse e-mail'];

function doGet() {
  var ss = SpreadsheetApp.getActiveSpreadsheet();
  var sh = ss.getSheetByName('Réponses au formulaire 1') || ss.getSheets()[0];
  var data = sh.getDataRange().getDisplayValues();
  if (!data.length) {
    return ContentService.createTextOutput('').setMimeType(ContentService.MimeType.CSV);
  }
  var entete = data[0];
  var garder = [];
  for (var c = 0; c < entete.length; c++) {
    if (COLONNES_PRIVEES.indexOf(entete[c]) < 0) garder.push(c);
  }
  var lignes = data.map(function (ligne) {
    return garder.map(function (c) {
      return '"' + String(ligne[c] || '').replace(/"/g, '""') + '"';
    }).join(',');
  });
  return ContentService.createTextOutput(lignes.join('\n'))
    .setMimeType(ContentService.MimeType.CSV);
}
