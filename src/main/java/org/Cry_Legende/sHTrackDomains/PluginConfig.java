package org.Cry_Legende.sHTrackDomains;

import org.slf4j.Logger;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * config.yml : adresses connues -> source, et acces a la base des statistiques d'acquisition.
 * Le fichier par defaut (dans le jar) documente chaque cle.
 */
final class PluginConfig {

    private static final int MAX_HOST = 255;
    private static final int MAX_SOURCE = 64;

    final String baseDomain;
    final Map<String, String> sources;
    final boolean databaseEnabled;
    final String jdbcUrl;
    final String dbUser;
    final String dbPassword;
    final String authmeTable;
    final int newPlayerWindowHours;
    final Set<String> playtimeServers;
    final int playtimeWriteSeconds;
    final int saveSeconds;
    final int defaultDays;
    final int maxRows;
    final AdressesAcceptees adresses;
    final boolean journalRefus;
    final boolean journalAcceptees;
    final String alerteWebhook;
    final String alerteNom;
    final int alerteSeuil;
    final int alerteMinutes;

    private PluginConfig(Map<?, ?> root) {
        this.baseDomain = normalizeHost(String.valueOf(get(root, "domaine", "skyhand.fr")));

        Map<String, String> map = new LinkedHashMap<>();
        if (root.get("sources") instanceof Map<?, ?> raw) {
            raw.forEach((host, label) -> map.put(normalizeHost(String.valueOf(host)), clip(String.valueOf(label), MAX_SOURCE)));
        }
        this.sources = Map.copyOf(map);

        Map<?, ?> db = root.get("base-de-donnees") instanceof Map<?, ?> m ? m : Map.of();
        this.databaseEnabled = Boolean.parseBoolean(String.valueOf(get(db, "actif", "false")));
        this.jdbcUrl = String.valueOf(get(db, "url", "jdbc:mariadb://127.0.0.1:3306/Global"));
        this.dbUser = String.valueOf(get(db, "utilisateur", "shtrackdomains"));
        this.dbPassword = String.valueOf(get(db, "mot-de-passe", ""));
        // Nom de table interpole dans les requetes : on n'accepte qu'un identifiant simple
        String table = String.valueOf(get(db, "table-authme", "authme"));
        this.authmeTable = table.matches("[A-Za-z0-9_]{1,64}") ? table : "authme";
        Object window = get(db, "nouveau-joueur-heures", 168);
        this.newPlayerWindowHours = window instanceof Number n ? Math.max(1, n.intValue()) : 168;

        // Serveurs dont on mesure le temps de jeu (noms de velocity.toml) ; absent ou vide = pas de mesure
        Map<?, ?> playtime = root.get("temps-de-jeu") instanceof Map<?, ?> pm ? pm : Map.of();
        Set<String> servers = new LinkedHashSet<>();
        if (playtime.get("serveurs") instanceof List<?> list) {
            list.forEach(name -> {
                String server = String.valueOf(name).trim().toLowerCase(Locale.ROOT);
                if (server.matches("[a-z0-9_-]{1,32}")) {
                    servers.add(server);
                }
            });
        }
        this.playtimeServers = Set.copyOf(servers);
        this.playtimeWriteSeconds = positive(get(playtime, "ecriture-secondes", 300), 300);

        this.saveSeconds = positive(get(root, "sauvegarde-secondes", 300), 300);
        Map<?, ?> stats = root.get("statistiques") instanceof Map<?, ?> sm ? sm : Map.of();
        this.defaultDays = Math.clamp(positive(get(stats, "jours-par-defaut", 30), 30), 1, 3650);
        this.maxRows = positive(get(stats, "lignes-max", 25), 25);

        Map<?, ?> filtre = root.get("adresses-acceptees") instanceof Map<?, ?> fm ? fm : Map.of();
        List<String> supplementaires = new ArrayList<>();
        if (filtre.get("supplementaires") instanceof List<?> list) {
            list.forEach(line -> supplementaires.add(String.valueOf(line)));
        }
        this.adresses = new AdressesAcceptees(Boolean.parseBoolean(String.valueOf(get(filtre, "actif", "true"))),
            baseDomain, this.sources.keySet(), supplementaires);
        this.journalRefus = Boolean.parseBoolean(String.valueOf(get(filtre, "journal-refus", "true")));
        this.journalAcceptees = Boolean.parseBoolean(String.valueOf(get(filtre, "journal-acceptees", "false")));

        Map<?, ?> alerte = root.get("alerte") instanceof Map<?, ?> am ? am : Map.of();
        this.alerteWebhook = String.valueOf(get(alerte, "webhook", ""));
        this.alerteNom = String.valueOf(get(alerte, "nom", "SkyHand"));
        this.alerteSeuil = alerte.get("joueurs") instanceof Number n ? n.intValue() : 5;
        this.alerteMinutes = positive(get(alerte, "periode-minutes", 60), 60);
    }

    static PluginConfig load(Path dataFolder, Logger logger) throws IOException {
        // « sources » et « temps-de-jeu.serveurs » sont des listes propres au serveur : jamais d'exemple du jar
        Object loaded = new Yaml().load(FusionYaml.lecteur(readFile(dataFolder, "config.yml", logger, "sources",
            "temps-de-jeu.serveurs", "adresses-acceptees.supplementaires")));
        return new PluginConfig(loaded instanceof Map<?, ?> root ? root : Map.of());
    }

    /**
     * Texte de {@code name} dans le dossier de données, créé depuis le jar s'il manque. Les options du jar absentes du
     * fichier y sont ajoutées (texte et commentaires du jar, rien d'autre ne change), sauf dans les sections de contenu
     * {@code contents}. Un fichier qui n'est pas du YAML valide lève une exception et n'est pas touché.
     */
    static String readFile(Path dataFolder, String name, Logger logger, String... contents) throws IOException {
        Path file = dataFolder.resolve(name);
        String jar;
        try (InputStream in = PluginConfig.class.getResourceAsStream("/" + name)) {
            if (in == null) {
                throw new IOException(name + " absent du jar");
            }
            jar = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (!Files.exists(file)) {
            Files.createDirectories(dataFolder);
            Files.writeString(file, jar, StandardCharsets.UTF_8);
            logger.info("{} cree avec les valeurs par defaut.", name);
            return jar;
        }
        String text = Files.readString(file, StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        // Erreur de syntaxe : levée ici, avant toute écriture
        new Yaml().load(FusionYaml.lecteur(text));
        FusionYaml.Resultat merge = FusionYaml.completer(text, jar, List.of(contents));
        if (merge.erreur != null) {
            logger.warn("{} : options nouvelles non ajoutees ({}).", name, merge.erreur);
        } else if (!merge.ajouts.isEmpty()) {
            try {
                Files.writeString(file, merge.texte, StandardCharsets.UTF_8,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                logger.info("{} : {} option(s) ajoutee(s) : {}", name, merge.ajouts.size(), String.join(", ", merge.ajouts));
            } catch (IOException e) {
                logger.warn("{} : ecriture impossible ({}).", name, e.getMessage());
            }
            return merge.texte;
        }
        return text;
    }

    /**
     * Adresse tapee par le joueur, normalisee : minuscules, sans point final ni marqueur Forge.
     */
    static String normalizeHost(String host) {
        if (host == null) {
            return "";
        }
        String h = host;
        int nul = h.indexOf('\0');
        if (nul >= 0) {
            h = h.substring(0, nul);
        }
        h = h.trim().toLowerCase(Locale.ROOT);
        while (h.endsWith(".")) {
            h = h.substring(0, h.length() - 1);
        }
        return clip(h, MAX_HOST);
    }

    /**
     * Source d'une adresse : la table « sources », sinon le sous-domaine direct du domaine de base
     * (code createur ou campagne), sinon l'adresse elle-meme.
     */
    String sourceOf(String host) {
        String h = normalizeHost(host);
        if (h.isEmpty()) {
            return "inconnue";
        }
        String label = sources.get(h);
        if (label != null) {
            return label;
        }
        String suffix = "." + baseDomain;
        if (h.endsWith(suffix)) {
            String sub = h.substring(0, h.length() - suffix.length());
            if (!sub.isEmpty() && sub.indexOf('.') < 0) {
                return clip(sub, MAX_SOURCE);
            }
        }
        return clip(h, MAX_SOURCE);
    }

    private static Object get(Map<?, ?> map, String key, Object fallback) {
        Object value = map.get(key);
        return value != null ? value : fallback;
    }

    private static int positive(Object value, int fallback) {
        return value instanceof Number n && n.intValue() > 0 ? n.intValue() : fallback;
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
