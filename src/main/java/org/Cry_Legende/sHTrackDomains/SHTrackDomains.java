package org.Cry_Legende.sHTrackDomains;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.event.proxy.ProxyPingEvent;
import com.velocitypowered.api.proxy.server.ServerPing;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import org.slf4j.Logger;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Plugin(
    id = "shtrackdomains",
    name = "SHTrackDomains",
    version = "3.5.0-velocity",
    description = "Adresses de connexion du réseau : refus des adresses inconnues et statistiques d'acquisition par domaine",
    authors = {"Cry_Legende"}
)
public class SHTrackDomains {

    // Stockage en memoire des statistiques par domaine (cles en minuscule)
    private final ConcurrentHashMap<String, Integer> totalCount = new ConcurrentHashMap<>();
    // Nombre de connexions en cours par domaine (cles en minuscule)
    private final ConcurrentHashMap<String, Integer> onlineCount = new ConcurrentHashMap<>();
    // Joueurs comptes dans onlineCount (par instance) : DisconnectEvent part aussi pour une connexion refusee
    // avant PostLoginEvent ou chassee par un doublon, qui ne doit pas retirer un joueur jamais compte
    private final Set<Player> tracked = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataFolder;
    private final AlerteRefus alerte = new AlerteRefus();

    private DataManager dataManager;
    // Remplacés d'un bloc par /shtrackdomains reload
    private volatile PluginConfig config;
    private volatile Messages messages;
    // null si la base est desactivee ou config.yml illisible : seuls les compteurs de data.yml tournent
    private AcquisitionStore store;
    // null sans base ou sans serveur dans « temps-de-jeu.serveurs »
    private PlaytimeTracker playtime;

    @Inject
    public SHTrackDomains(ProxyServer proxy, Logger logger, @DataDirectory Path dataFolder) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataFolder = dataFolder;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        dataManager = new DataManager(dataFolder, logger, totalCount);
        dataManager.loadData();
        messages = Messages.loadOrDefaults(dataFolder, logger);

        try {
            config = PluginConfig.load(dataFolder, logger);
            if (config.databaseEnabled) {
                store = new AcquisitionStore(config, logger);
                logger.info("Attribution des joueurs active ({} adresses connues).", config.sources.size());
                if (!config.playtimeServers.isEmpty()) {
                    playtime = new PlaytimeTracker(config.playtimeServers, store, ZoneId.systemDefault(),
                        uuid -> proxy.getPlayer(uuid).isPresent());
                    logger.info("Temps de jeu mesure sur : {}.", String.join(", ", config.playtimeServers));
                } else {
                    logger.warn("Temps de jeu non mesure (temps-de-jeu.serveurs vide dans config.yml) : "
                        + "les conditions de temps de jeu des createurs du site ne pourront pas etre remplies.");
                }
            } else {
                logger.info("Base desactivee dans config.yml : attribution des joueurs coupee.");
            }
        } catch (Exception e) {
            logger.error("config.yml illisible : attribution des joueurs coupee, compteurs conserves", e);
        }

        recalcOnlineCounts();

        proxy.getCommandManager().register(
            proxy.getCommandManager().metaBuilder("shtrackdomains").aliases("shtd").plugin(this).build(),
            new ShTrackDomainsCommand(this)
        );


        // Sauvegarde automatique de data.yml toutes les « sauvegarde-secondes »
        Duration save = Duration.ofSeconds(config != null ? config.saveSeconds : 300);
        proxy.getScheduler().buildTask(this, () -> dataManager.saveData())
            .delay(save)
            .repeat(save)
            .schedule();

        // Temps de jeu des joueurs en ligne ecrit toutes les « temps-de-jeu.ecriture-secondes » : un arret brutal en
        // perd au plus une periode
        if (playtime != null) {
            Duration write = Duration.ofSeconds(config.playtimeWriteSeconds);
            proxy.getScheduler().buildTask(this, playtime::checkpoint)
                .delay(write)
                .repeat(write)
                .schedule();
        }
    }

    /**
     * Résultat de /shtrackdomains reload : le fichier illisible et l'erreur (rien n'a changé), ou la liste des réglages
     * modifiés qui ne se relisent qu'au démarrage du proxy.
     */
    record ReloadResult(String file, String error, List<String> restart) {
    }

    /**
     * Relit config.yml et messages.yml, lus tous les deux avant que quoi que ce soit change. Le domaine, les sources, la
     * table AuthMe, la fenêtre des nouveaux joueurs, les statistiques et les textes sont repris tout de suite ; la base de
     * données, le temps de jeu et l'intervalle de sauvegarde ne se relisent qu'au démarrage. data.yml n'est pas relu :
     * les compteurs en mémoire font foi.
     */
    ReloadResult reload() {
        PluginConfig fresh;
        try {
            fresh = PluginConfig.load(dataFolder, logger);
        } catch (IOException | RuntimeException e) {
            return failed("config.yml", e);
        }
        Messages freshMessages;
        try {
            freshMessages = Messages.load(dataFolder, logger);
        } catch (IOException | RuntimeException e) {
            return failed("messages.yml", e);
        }
        PluginConfig old = config;
        config = fresh;
        messages = freshMessages;
        if (store != null) {
            store.useSettings(fresh);
        }
        List<String> restart = new ArrayList<>();
        if (old != null) {
            if (old.databaseEnabled != fresh.databaseEnabled) restart.add("base-de-donnees.actif");
            if (!old.jdbcUrl.equals(fresh.jdbcUrl)) restart.add("base-de-donnees.url");
            if (!old.dbUser.equals(fresh.dbUser)) restart.add("base-de-donnees.utilisateur");
            if (!old.dbPassword.equals(fresh.dbPassword)) restart.add("base-de-donnees.mot-de-passe");
            if (!old.playtimeServers.equals(fresh.playtimeServers)) restart.add("temps-de-jeu.serveurs");
            if (old.playtimeWriteSeconds != fresh.playtimeWriteSeconds) restart.add("temps-de-jeu.ecriture-secondes");
            if (old.saveSeconds != fresh.saveSeconds) restart.add("sauvegarde-secondes");
        }
        logger.info("Configuration et messages rechargés ({} adresses connues).", fresh.sources.size());
        return new ReloadResult(null, null, List.copyOf(restart));
    }

    private ReloadResult failed(String file, Exception e) {
        String error = String.valueOf(e.getMessage()).replace("&", "").replaceAll("\\s+", " ").trim();
        logger.warn("{} illisible, configuration inchangee : {}", file, error);
        return new ReloadResult(file, error, List.of());
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        if (dataManager != null) {
            dataManager.saveDataSync();
        }
        // Avant store.shutdown() : les dernieres lignes passent par le fil SQL, qui finit ses ecritures
        if (playtime != null) {
            playtime.closeAll();
        }
        if (store != null) {
            store.shutdown();
        }
        logger.info("SHTrackDomains desactive !");
    }

    /**
     * Extrait le domaine utilise par le joueur, normalise en minuscule.
     * getHostString() evite toute resolution DNS inverse, contrairement a getHostName().
     */
    static Optional<String> domainOf(Player player) {
        return player.getVirtualHost()
            .map(InetSocketAddress::getHostString)
            .map(host -> host.toLowerCase(Locale.ROOT));
    }

    /**
     * Recalcule le nombre de joueurs en ligne pour chaque domaine au demarrage/reload.
     */
    void recalcOnlineCounts() {
        onlineCount.clear();
        tracked.clear();
        for (Player player : proxy.getAllPlayers()) {
            domainOf(player).ifPresent(domain -> {
                tracked.add(player);
                onlineCount.merge(domain, 1, Integer::sum);
            });
        }
    }

    /** Dans la liste des serveurs : en dernier, après MiniMOTD, PremiumVanish et la version affichée par SHVersions. */
    private static final short ORDRE_LISTE = -32768;
    /** Refus à la connexion : tôt, après Floodgate (EARLY), avant les plugins d'authentification (NORMAL). */
    private static final short ORDRE_CONNEXION = 1100;

    /** Adresse non acceptée : refusée avant l'authentification, avec le texte « adresse-refusee ». */
    @Subscribe(priority = ORDRE_CONNEXION)
    public void onPreLogin(PreLoginEvent event) {
        PluginConfig cfg = config;
        if (cfg == null || !cfg.adresses.actif() || !event.getResult().isAllowed()) {
            return;
        }
        String host = event.getConnection().getVirtualHost().map(InetSocketAddress::getHostString).orElse("");
        if (cfg.adresses.accepte(host)) {
            if (cfg.journalAcceptees) {
                logger.info("{} accepte : adresse {}", event.getUsername(), shown(host));
            }
            return;
        }
        if (cfg.journalRefus) {
            logger.info("{} refuse : adresse {} ({})", event.getUsername(), shown(host),
                event.getConnection().getRemoteAddress().getAddress().getHostAddress());
        }
        event.setResult(PreLoginEvent.PreLoginComponentResult.denied(messages.get("adresse-refusee", "host", shown(host))));
        try {
            compterRefus(cfg, event, host);
        } catch (RuntimeException e) {
            logger.warn("Refus de {} non compte : {}", event.getUsername(), e.toString());
        }
    }

    /** Prévient le staff quand plusieurs pseudos sont refusés dans la même période. */
    private void compterRefus(PluginConfig cfg, PreLoginEvent event, String host) {
        ProtocolVersion protocol = event.getConnection().getProtocolVersion();
        String version = protocol.isUnknown() ? messages.raw("alerte-version-inconnue")
            : protocol.getMostRecentSupportedVersion();
        AlerteRefus.Bilan bilan = alerte.noter(System.currentTimeMillis(), event.getUsername(),
            PluginConfig.normalizeHost(host).replaceAll("\\p{Cntrl}", "?"), version,
            cfg.alerteSeuil, Duration.ofMinutes(cfg.alerteMinutes).toMillis());
        if (bilan == null) {
            return;
        }
        String adresses = bilan.adresses().stream()
            .map(e -> "`" + e.getKey().replace('`', '\'') + "` (" + e.getValue() + ")")
            .collect(java.util.stream.Collectors.joining(", "));
        String contenu = messages.raw("alerte-discord")
            .replace("{nombre}", String.valueOf(bilan.pseudos().size()))
            .replace("{minutes}", String.valueOf(cfg.alerteMinutes))
            .replace("{version}", bilan.version())
            .replace("{adresses}", adresses);
        logger.warn("{} pseudos refuses pour leur adresse en {} minutes au plus : {}", bilan.pseudos().size(),
            cfg.alerteMinutes, String.join(", ", bilan.pseudos()));
        proxy.getScheduler().buildTask(this, () -> {
            String erreur = Webhook.envoyer(cfg.alerteWebhook, cfg.alerteNom, contenu);
            if (erreur != null) {
                logger.warn("Alerte Discord non envoyee : {}", erreur);
            }
        }).schedule();
    }

    /** Adresse non acceptée : la liste des serveurs ne montre que le texte « adresse-invalide », sans joueurs ni version ni icône. */
    @Subscribe(priority = ORDRE_LISTE)
    public void onPing(ProxyPingEvent event) {
        PluginConfig cfg = config;
        if (cfg == null || !cfg.adresses.actif()) {
            return;
        }
        String host = event.getConnection().getVirtualHost().map(InetSocketAddress::getHostString).orElse("");
        if (cfg.adresses.accepte(host)) {
            return;
        }
        event.setPing(event.getPing().asBuilder()
            .description(messages.get("adresse-invalide"))
            .clearSamplePlayers().onlinePlayers(0).maximumPlayers(0)
            .version(new ServerPing.Version(0, ""))
            .clearFavicon()
            .build());
    }

    /** Adresse tapée, sans caractère de contrôle ni rien après le premier octet nul (marqueurs Forge, Floodgate). */
    private static String shown(String host) {
        String h = PluginConfig.normalizeHost(host);
        return h.isEmpty() ? "(aucune)" : h.replaceAll("\\p{Cntrl}", "?");
    }

    @Subscribe
    public void onPostLogin(PostLoginEvent event) {
        Player player = event.getPlayer();
        domainOf(player).ifPresent(domain -> {
            totalCount.merge(domain, 1, Integer::sum);
            if (tracked.add(player)) {
                onlineCount.merge(domain, 1, Integer::sum);
            }
        });
        if (store != null) {
            String host = PluginConfig.normalizeHost(domainOf(player).orElse(""));
            store.recordLogin(player.getUsername(), player.getUniqueId().toString(), host, config.sourceOf(host));
        }
    }

    @Subscribe
    public void onServerConnected(ServerConnectedEvent event) {
        Player player = event.getPlayer();
        // Joueur deja parti (evenement traite apres sa deconnexion) : pas de segment qui ne serait jamais ferme
        if (playtime != null && player.isActive()) {
            playtime.onServerConnected(player.getUniqueId(), player.getUsername(), event.getServer().getServerInfo().getName());
        }
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        // Avant le test « tracked » : un joueur peut etre sur Opale sans avoir de domaine (adresse absente)
        if (playtime != null) {
            playtime.onDisconnect(event.getPlayer().getUniqueId());
        }
        if (!tracked.remove(event.getPlayer())) {
            return;
        }
        domainOf(event.getPlayer())
            .ifPresent(domain -> onlineCount.computeIfPresent(domain, (k, v) -> (v > 1) ? v - 1 : null));
    }

    Messages messages() {
        return messages;
    }

    /** Réglages en cours, null si config.yml était illisible au démarrage. */
    PluginConfig config() {
        return config;
    }

    ProxyServer proxy() {
        return proxy;
    }

    ConcurrentHashMap<String, Integer> totalCount() {
        return totalCount;
    }

    ConcurrentHashMap<String, Integer> onlineCount() {
        return onlineCount;
    }

    DataManager dataManager() {
        return dataManager;
    }

    AcquisitionStore store() {
        return store;
    }

    PlaytimeTracker playtime() {
        return playtime;
    }
}
