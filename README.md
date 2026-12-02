# Tempo 0.2.0

Transfert de fichiers rapide, sans publicité (Nearby Connections : Wi-Fi Direct / hotspot / Bluetooth).

## Nouveautés
- Interface sombre indigo/cyan avec radar animé, barre de navigation 4 onglets
- Fichiers : Photos et Vidéos (grille + miniatures), Musique, Apps (APK), Fichiers (sélecteur)
- Sélection multiple avec pastilles, barre « N sélectionnés · taille » et bouton Envoyer
- Liste des appareils trouvés (tu choisis à qui te connecter)
- Envoi en file d'attente : les fichiers partent dès la connexion
- Progression par fichier (%, taille), échecs visibles
- Historique Reçu / Envoyé groupé par date, bouton Ouvrir
- Réglages : nom de l'appareil, thème sombre/clair, filtre petites images, effacer l'historique

## APK
Pousse sur GitHub (branche main) → Actions → Artifacts → Tempo-debug.

## Mises à jour automatiques
Chaque push sur `main` construit un APK signé avec une clé fixe (`app/tempo.jks`) et le publie dans **Releases**.
Dans l'app : Réglages → « Rechercher une mise à jour » (vérifié aussi au lancement). Dépôt GitHub **public** requis.
La première installation doit venir de ce workflow (désinstalle l'ancienne version une fois).
