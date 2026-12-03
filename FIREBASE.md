# Cloud Tempo (option « Obtenir une capacité »)

## 1. Créer le projet Firebase
1. console.firebase.google.com → Ajouter un projet.
2. Ajouter une appli Android, nom du package : `com.rahim.tempo`.
3. Télécharger `google-services.json` et le mettre dans `app/` (à côté de `app/build.gradle.kts`).
4. Authentication → Méthode de connexion → activer **E-mail/Mot de passe**.
5. Firestore Database → Créer une base → onglet Règles → coller `firebase/firestore.rules` → Publier.
6. Storage → Commencer (il faut passer au plan Blaze, avec une carte) → onglet Règles → coller `firebase/storage.rules` → Publier.

## 2. Activer un palier pour un utilisateur
Firestore → collection `users` → document de l'utilisateur → champ `plan` (en octets) :
- 2 Go = 2147483648
- 5 Go = 5368709120
- 10 Go = 10737418240
- 25 Go = 26843545600

Le champ `requested` te montre quel palier l'utilisateur a demandé.

## 3. Limites à connaître
- Le quota est vérifié dans l'appli (pas sur un serveur) : suffisant pour démarrer, mais pas à l'épreuve d'un utilisateur qui modifie l'appli.
- Le gratuit Firebase Storage est de 5 Go **au total** pour tous les utilisateurs. Surveille Storage → Utilisation et mets une alerte de budget dans Google Cloud.
