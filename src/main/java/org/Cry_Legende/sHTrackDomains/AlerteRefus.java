package org.Cry_Legende.sHTrackDomains;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Les refus d'adresse de la dernière période : quand assez de pseudos différents sont refusés, le staff est prévenu une
 * fois pour la période. Les adresses en chiffres (celle du serveur, visée par les robots qui parcourent Internet) ne
 * comptent pas.
 */
final class AlerteRefus {

    private record Refus(long quand, String pseudo, String adresse, String version) {
    }

    /** Ce que dit l'alerte : pseudos différents, adresses tapées (les plus fréquentes d'abord), version la plus vue. */
    record Bilan(List<String> pseudos, List<Map.Entry<String, Long>> adresses, String version) {
    }

    private static final Pattern EN_CHIFFRES = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?|\\[?[0-9a-f]*:[0-9a-f:.]*:[0-9a-f:.\\]]*(:\\d+)?");
    private static final int MAX = 500;

    private final Deque<Refus> refus = new ArrayDeque<>();
    private long derniereAlerte = Long.MIN_VALUE / 2;

    static boolean compte(String adresse) {
        return !adresse.isEmpty() && !EN_CHIFFRES.matcher(adresse).matches();
    }

    /**
     * @param adresse adresse tapée, normalisée
     * @return le bilan quand le seuil vient d'être atteint, sinon null
     */
    synchronized Bilan noter(long maintenant, String pseudo, String adresse, String version, int seuil, long periode) {
        if (seuil <= 0 || !compte(adresse)) {
            return null;
        }
        refus.addLast(new Refus(maintenant, pseudo, adresse, version));
        while (refus.size() > MAX || !refus.isEmpty() && maintenant - refus.peekFirst().quand() > periode) {
            refus.removeFirst();
        }
        if (maintenant - derniereAlerte < periode) {
            return null;
        }
        Map<String, Refus> parPseudo = new LinkedHashMap<>();
        refus.forEach(r -> parPseudo.put(r.pseudo().toLowerCase(java.util.Locale.ROOT), r));
        if (parPseudo.size() < seuil) {
            return null;
        }
        derniereAlerte = maintenant;
        Map<String, Long> adresses = new HashMap<>();
        Map<String, Long> versions = new HashMap<>();
        parPseudo.values().forEach(r -> {
            adresses.merge(r.adresse(), 1L, Long::sum);
            versions.merge(r.version(), 1L, Long::sum);
        });
        return new Bilan(parPseudo.values().stream().map(Refus::pseudo).collect(Collectors.toList()),
            adresses.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                    .thenComparing(Map.Entry.comparingByKey())).limit(5).toList(),
            versions.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("?"));
    }
}
