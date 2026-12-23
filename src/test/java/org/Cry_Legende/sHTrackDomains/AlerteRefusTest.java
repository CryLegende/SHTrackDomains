package org.Cry_Legende.sHTrackDomains;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlerteRefusTest {

    @Test
    void lesAdressesEnChiffresNeComptentPas() {
        assertFalse(AlerteRefus.compte("188.40.89.176"));
        assertFalse(AlerteRefus.compte("188.40.89.176:25565"));
        assertFalse(AlerteRefus.compte("2a01:4f8::1"));
        assertFalse(AlerteRefus.compte(""));
        assertTrue(AlerteRefus.compte("play.autre.fr"));
        assertTrue(AlerteRefus.compte("cafe.fr:25565"));
    }

    @Test
    void uneAlerteParPeriodeEtParPseudosDifferents() {
        AlerteRefus a = new AlerteRefus();
        long h = 3_600_000;
        assertNull(a.noter(0, "a", "x.fr", "26.4", 3, h));
        assertNull(a.noter(1, "a", "x.fr", "26.4", 3, h));
        assertNull(a.noter(2, "b", "x.fr", "26.4", 3, h));
        AlerteRefus.Bilan bilan = a.noter(3, "c", "y.fr", "1.21", 3, h);
        assertEquals(List.of("a", "b", "c"), bilan.pseudos());
        assertEquals("x.fr", bilan.adresses().get(0).getKey());
        assertEquals("26.4", bilan.version());
        assertNull(a.noter(4, "d", "x.fr", "26.4", 3, h));
        // période suivante : les anciens refus ne comptent plus
        assertNull(a.noter(2 * h, "e", "x.fr", "26.4", 3, h));
    }
}
