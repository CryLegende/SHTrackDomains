<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHTrackDomains

*Adresses de connexion du réseau : refus des adresses inconnues et statistiques d'acquisition par domaine*

<img src="https://img.shields.io/badge/Velocity-3.5.1-f2a900?style=for-the-badge" alt="Velocity 3.5.1"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Proxy-3aa655?style=for-the-badge" alt="SkyHand Proxy">

</div>

---

## Présentation

Chaque connexion est rattachée à une « source » d'après l'adresse que le joueur a tapée. La première connexion d'un pseudo fixe sa source pour toujours, ce qui permet de savoir d'où viennent les nouveaux joueurs : liste de serveurs, créateur, campagne.

Les mêmes adresses servent à deux choses. Une connexion par une adresse que le réseau ne connaît pas est refusée avant même l'authentification, et la liste des serveurs n'y montre qu'un texte « adresse invalide ».

Utilisé sur : **Proxy**.

## Alerte au staff

Quand `alerte.joueurs` pseudos différents sont refusés pour leur adresse dans la même période (`alerte.periode-minutes`), un message part sur le webhook `alerte.webhook` avec les adresses tapées et la version du jeu la plus fréquente. Les adresses en chiffres ne comptent pas. Une alerte par période au plus.

## Adresses acceptées

- Sont acceptés : le `domaine` de base, tous ses sous-domaines (`*.domaine`, ce qui couvre les adresses de créateurs et de campagnes), chaque adresse de `sources` et les lignes de `adresses-acceptees.supplementaires` (`*` vaut n'importe quels caractères). Majuscules, point final et port n'ont aucune importance.
- Adresse refusée : le joueur lit `adresse-refusee`, la console du proxy note le pseudo, l'adresse tapée et l'adresse IP (`adresses-acceptees.journal-refus`). Dans la liste des serveurs, l'adresse refusée voit `adresse-invalide` à la place de la description, sans joueurs, version ni icône.
- `adresses-acceptees.actif: false` coupe le filtre. `/shtrackdomains verifier <adresse>` dit si une adresse passe et à quelle source elle serait rattachée ; `/shtrackdomains reload` applique tout de suite un changement.

## Fonctionnement

- `data.yml` : compteur de connexions par adresse (`/shtrackdomains list`, `/shtrackdomains show <adresse>`).
- Chaque connexion est aussi écrite dans MariaDB (base de `base-de-donnees.url`) :
  - `sh_acq_players` : une ligne par pseudo, avec l'adresse et la **source de sa première connexion**,
    `new_player = 1` s'il n'avait pas de compte AuthMe (ou un compte de moins de `nouveau-joueur-heures`),
    connexions et jours distincts ;
  - `sh_acq_logins` : une ligne par connexion.
- `<code>.example.com` sans entrée dans `sources` donne la source `<code>` : adresses de créateurs et de campagnes.
  Créateurs, campagnes, espace créateur et cadeau de première connexion : plugin `skyhandcreators` du site
  (panel « Créateurs »).
- `temps-de-jeu.serveurs` : serveurs dont le temps de jeu est mesuré, par joueur et par jour, dans la table
  `sh_acq_playtime` (`name`, `day`, `server`, `seconds`). Un segment s'ouvre à l'arrivée sur un de ces serveurs et
  se ferme au changement de serveur ou à la déconnexion ; le temps en cours est écrit toutes les 5 minutes et à
  l'arrêt du proxy. Liste vide : pas de mesure (avertissement au démarrage). `/shtrackdomains player <pseudo>` l'affiche.

Le client Minecraft envoie la **cible** d'un enregistrement SRV, pas l'adresse tapée : deux adresses
qui partagent une cible SRV ne se distinguent plus. Chaque adresse publique a donc sa propre cible.

Les tables `sh_acq_*` ne sont pas créées par le plugin. L'utilisateur MariaDB du plugin n'a besoin que de `SELECT`, `INSERT` et `UPDATE` sur ces tables et de `SELECT (username, regdate)` sur la table AuthMe.

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/shtrackdomains list` | `/shtd` | Domaines utilisés, joueurs en ligne et connexions au total. | `shtrackdomains.admin.list` |
| `/shtrackdomains show <domaine>` | `/shtd` | Joueurs connectés via ce domaine. | `shtrackdomains.admin.show` |
| `/shtrackdomains sources [jours]` | `/shtd` | Nouveaux joueurs par source (venus, inscrits, revenus un 2e jour, vus 3 jours et plus) et connexions par source. | `shtrackdomains.admin.sources` |
| `/shtrackdomains player <pseudo>` | `/shtd` | Source, historique et temps de jeu d'un joueur (la sous-commande `joueur` marche aussi). | `shtrackdomains.admin.player` |
| `/shtrackdomains verifier <adresse>` | `/shtd` | Dit si une adresse de connexion est acceptée et à quelle source elle est rattachée. | `shtrackdomains.admin.verifier` |
| `/shtrackdomains reload` | `/shtd` | Relit `config.yml` et `messages.yml`. La base de données et `temps-de-jeu.serveurs` demandent un redémarrage du proxy ; `data.yml` n'est jamais relu. | `shtrackdomains.admin.reload` |

Les textes sont dans `messages.yml` (créé au premier démarrage).

## Permissions

Velocity ne déclare pas de permissions : elles s'accordent avec le plugin de permissions du proxy (LuckPerms), et la console a tous les droits.

| Permission | Description | Par défaut |
|---|---|---|
| `shtrackdomains.admin` | Toutes les sous-commandes de `/shtrackdomains`. | `false` |
| `shtrackdomains.admin.list` | `/shtrackdomains list`. | `false` |
| `shtrackdomains.admin.show` | `/shtrackdomains show`. | `false` |
| `shtrackdomains.admin.sources` | `/shtrackdomains sources`. | `false` |
| `shtrackdomains.admin.player` | `/shtrackdomains player`. | `false` |
| `shtrackdomains.admin.verifier` | `/shtrackdomains verifier`. | `false` |
| `shtrackdomains.admin.reload` | `/shtrackdomains reload`. | `false` |

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/shtrackdomains/
├── <a href="src/main/resources/config.yml">config.yml</a>     domaine, sources, adresses acceptées, base de données, temps de jeu
├── <a href="src/main/resources/messages.yml">messages.yml</a>   messages
└── data.yml       compteurs de connexions par adresse, écrit par le plugin
</pre>

Le fichier `config.yml` est créé au premier démarrage et chaque clé y est documentée : `domaine`, `sources` (adresse → nom de source), `adresses-acceptees` (`actif`, `supplementaires`, `journal-refus`, `journal-acceptees`) et `base-de-donnees` (`actif`, `url`, `utilisateur`, `mot-de-passe`, `table-authme`, `nouveau-joueur-heures`).

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le jar est généré dans `target/`.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
