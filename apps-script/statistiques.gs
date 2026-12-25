// Script « Statistiques » : projet Apps Script SÉPARÉ (script.google.com > Nouveau projet).
// Ne pas le coller dans le script des inscriptions ni dans le script des noms.
//
// Réglages à faire une fois :
// 1. Paramètres du projet > Propriétés du script > ajouter SECRET = un mot de passe que vous choisissez.
//    (Il ne doit pas être écrit dans ce fichier.)
// 2. Lancer creerFeuille une fois (autoriser). La feuille « Statistiques Pétanque » est créée.
// 3. Déployer > Nouveau déploiement > Application Web : Exécuter en tant que moi, accès à Tout le monde.
//    Copier l'adresse /exec.
// 4. Lien d'envoi (dans l'appli, section « Statistiques en ligne ») : l'adresse /exec suivie de
//    ?action=ecrire&k=VOTRE_MOT_DE_PASSE
// 5. Lien de lecture (page publique) : l'adresse /exec seule.
// Mise à jour : l'heure de mise à jour est écrite en texte, heure de Thaïlande.

var NOM_FEUILLE = 'Statistiques Pétanque';

function creerFeuille() {
  var ss = SpreadsheetApp.create(NOM_FEUILLE);
  PropertiesService.getScriptProperties().setProperty('ID_FEUILLE', ss.getId());
  Logger.log('Feuille créée : ' + ss.getUrl());
}

function feuille() {
  var id = PropertiesService.getScriptProperties().getProperty('ID_FEUILLE');
  return SpreadsheetApp.openById(id).getSheets()[0];
}

// Onglet « Fiches » : une ligne par joueur (nom, fiche en JSON). Créé à la première écriture.
function fichesFeuille(creer) {
  var ss = SpreadsheetApp.openById(PropertiesService.getScriptProperties().getProperty('ID_FEUILLE'));
  var sh = ss.getSheetByName('Fiches');
  if (!sh && creer) sh = ss.insertSheet('Fiches');
  return sh;
}

// Heure écrite en texte (heure de Thaïlande) : Google Sheets ne la convertit pas en date
function dateTexte(d) {
  return Utilities.formatDate(d, 'Asia/Bangkok', 'dd/MM/yyyy') + " à " +
    Utilities.formatDate(d, 'Asia/Bangkok', "HH'h'mm") + ' (Thaïlande)';
}

function repondre(obj, callback) {
  var txt = JSON.stringify(obj);
  if (callback) {
    return ContentService.createTextOutput(callback + '(' + txt + ');')
      .setMimeType(ContentService.MimeType.JAVASCRIPT);
  }
  return ContentService.createTextOutput(txt).setMimeType(ContentService.MimeType.JSON);
}

function doGet(e) {
  var p = (e && e.parameter) || {};
  var cb = p.callback ? String(p.callback).replace(/[^\w$.]/g, '') : '';
  var props = PropertiesService.getScriptProperties();

  // Fiches des joueurs (appareil principal), par lots : le premier lot vide l'onglet
  if (p.action === 'fiches') {
    var secretF = props.getProperty('SECRET');
    if (!secretF || p.k !== secretF) return repondre({ ok: false, erreur: 'refuse' }, cb);
    var lot;
    try { lot = JSON.parse(p.d || '[]'); } catch (err) { return repondre({ ok: false, erreur: 'format' }, cb); }
    var fs = fichesFeuille(true);
    if (String(p.i) === '0') {
      fs.clear();
      fs.getRange('B:B').setNumberFormat('@');
      fs.appendRow(['Joueur', 'Fiche']);
    }
    lot.forEach(function (j) {
      fs.appendRow([j.n, JSON.stringify(j)]);
    });
    return repondre({ ok: true, n: lot.length }, cb);
  }

  // Écriture (appareil principal) : protégée par le mot de passe SECRET
  if (p.action === 'ecrire') {
    var secret = props.getProperty('SECRET');
    if (!secret || p.k !== secret) return repondre({ ok: false, erreur: 'refuse' }, cb);
    var donnees;
    try { donnees = JSON.parse(p.d || '[]'); } catch (err) { return repondre({ ok: false, erreur: 'format' }, cb); }
    var sh = feuille();
    sh.clear();
    sh.getRange('A:A').setNumberFormat('@'); // la date reste du texte : pas de conversion par Google Sheets
    sh.appendRow(['Mise à jour', 'Rang', 'Joueur', 'Victoires', 'Matchs', 'Pourcentage', 'Présences']);
    var maj = dateTexte(new Date());
    donnees.forEach(function (j) {
      sh.appendRow([maj, j.r || '', j.n, j.v, j.m, j.p, j.s]);
    });
    return repondre({ ok: true, n: donnees.length }, cb);
  }

  // Lecture publique : seulement le classement, pas de mot de passe ni d'autres données
  var v = feuille().getDataRange().getValues();
  var joueurs = v.slice(1).filter(function (r) { return r[2]; }).map(function (r) {
    return { r: r[1], n: r[2], v: r[3], m: r[4], p: r[5], s: r[6] };
  });
  var maj = '';
  if (v.length > 1) {
    var m0 = v[1][0];
    maj = (m0 instanceof Date) ? dateTexte(m0) : String(m0);
  }
  // Fiches (si envoyées) : pas de fiche = page affichée sans le détail
  var fiches = {};
  try {
    var fsh = fichesFeuille(false);
    if (fsh) {
      fsh.getDataRange().getValues().slice(1).forEach(function (r) {
        if (r[0] && r[1]) fiches[r[0]] = JSON.parse(r[1]);
      });
    }
  } catch (err) { fiches = {}; }
  return repondre({ maj: maj, joueurs: joueurs, fiches: fiches }, cb);
}
