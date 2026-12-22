// Pétanque Mercredi : donne les réponses du formulaire à l'appli, sans publication CSV.
// À coller dans Extensions > Apps Script de la feuille « Inscription Pétanque Mercredi (réponses) ».
// Puis : Déployer > Gérer les déploiements > crayon > Version : Nouvelle version > Déployer
// (l'adresse /exec ne change pas). Type : Application web, Exécuter en tant que : moi, Qui a accès : Tout le monde.

// Colonnes à ne jamais envoyer à l'appli (adresse e-mail des inscrits).
var ID_FEUILLE = '1nL-gd2pybuB48oSx2MCsdhIGOhDVPJub75LZolsRowQ';
var COLONNES_PRIVEES = ['Adresse e-mail'];

function doGet(e) {
  var ss = SpreadsheetApp.openById(ID_FEUILLE);
  var sh = ss.getSheetByName('Réponses au formulaire 1') || ss.getSheets()[0];
  var data = sh.getDataRange().getDisplayValues();
  var texte = data.length ? csvDe(data) : '';
  // Avec ?callback=... (iPhone, navigateurs web) : renvoie le CSV dans une fonction JSONP
  if (e && e.parameter && e.parameter.callback) {
    return ContentService.createTextOutput(e.parameter.callback + '(' + JSON.stringify(texte) + ')')
      .setMimeType(ContentService.MimeType.JAVASCRIPT);
  }
  return ContentService.createTextOutput(texte).setMimeType(ContentService.MimeType.CSV);
}

function csvDe(data) {
  var entete = data[0];
  var garder = [];
  for (var c = 0; c < entete.length; c++) {
    if (COLONNES_PRIVEES.indexOf(entete[c]) < 0) garder.push(c);
  }
  return data.map(function (ligne) {
    return garder.map(function (c) {
      return '"' + String(ligne[c] || '').replace(/"/g, '""') + '"';
    }).join(',');
  }).join('\n');
}
