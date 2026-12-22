package org.Cry_Legende.sHTrackDomains;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Adresses de connexion acceptées : le domaine de base et tous ses sous-domaines, les adresses de « sources » et les
 * lignes de « adresses-acceptees.supplementaires » ({@code *} vaut n'importe quels caractères). Les majuscules et le
 * point final n'ont aucune importance. Une adresse vide est toujours refusée.
 */
final class AdressesAcceptees {

    private final boolean actif;
    private final Set<String> exactes;
    private final String suffixeDomaine;
    private final List<Pattern> motifs;

    AdressesAcceptees(boolean actif, String domaine, Set<String> sources, List<String> supplementaires) {
        this.actif = actif;
        String base = PluginConfig.normalizeHost(domaine);
        this.suffixeDomaine = base.isEmpty() ? null : "." + base;
        Set<String> exactes = new HashSet<>(sources);
        if (!base.isEmpty()) {
            exactes.add(base);
        }
        List<Pattern> motifs = new ArrayList<>();
        for (String ligne : supplementaires) {
            String adresse = PluginConfig.normalizeHost(ligne);
            if (adresse.isEmpty()) {
                continue;
            }
            if (adresse.indexOf('*') < 0) {
                exactes.add(adresse);
            } else {
                motifs.add(motif(adresse));
            }
        }
        this.exactes = Set.copyOf(exactes);
        this.motifs = List.copyOf(motifs);
    }

    /** false : le filtre est coupé dans config.yml, toutes les adresses passent. */
    boolean actif() {
        return actif;
    }

    boolean accepte(String adresseTapee) {
        if (!actif) {
            return true;
        }
        String h = PluginConfig.normalizeHost(adresseTapee);
        int port = h.lastIndexOf(':');
        if (port > 0 && h.indexOf(':') == port) {
            h = h.substring(0, port);
        }
        if (h.isEmpty()) {
            return false;
        }
        if (exactes.contains(h) || (suffixeDomaine != null && h.endsWith(suffixeDomaine))) {
            return true;
        }
        for (Pattern m : motifs) {
            if (m.matcher(h).matches()) {
                return true;
            }
        }
        return false;
    }

    private static Pattern motif(String adresse) {
        StringBuilder regex = new StringBuilder();
        for (String morceau : adresse.split("\\*", -1)) {
            if (regex.length() > 0) {
                regex.append(".*");
            }
            regex.append(Pattern.quote(morceau.toLowerCase(Locale.ROOT)));
        }
        return Pattern.compile(regex.toString(), Pattern.DOTALL);
    }
}
