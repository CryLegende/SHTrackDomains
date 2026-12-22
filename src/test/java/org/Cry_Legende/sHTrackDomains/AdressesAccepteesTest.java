package org.Cry_Legende.sHTrackDomains;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdressesAccepteesTest {

    private static AdressesAcceptees prod() {
        return new AdressesAcceptees(true, "skyhand.fr", Set.of("mc1.skyhand.fr", "127.0.0.1"),
            List.of("localhost", "skyhand1.ddns.net", "192.168.1.*"));
    }

    @Test
    void domaineEtSousDomainesAcceptes() {
        AdressesAcceptees a = prod();
        assertTrue(a.accepte("skyhand.fr"));
        assertTrue(a.accepte("SkyHand.FR"));
        assertTrue(a.accepte("play.skyhand.fr"));
        assertTrue(a.accepte("a.b.skyhand.fr"));
        assertTrue(a.accepte("xn--m0x14jb9djtco25a56hfxk1xjwnami.skyhand.fr"));
        assertTrue(a.accepte("齉齾龘驫籲鑿矗爩躤纛.skyhand.fr"));
        assertTrue(a.accepte("skyhand.fr."));
    }

    @Test
    void sourcesEtSupplementairesAcceptes() {
        AdressesAcceptees a = prod();
        assertTrue(a.accepte("127.0.0.1"));
        assertTrue(a.accepte("localhost"));
        assertTrue(a.accepte("SKYHAND1.ddns.net"));
        assertTrue(a.accepte("192.168.1.42"));
        assertTrue(a.accepte("skyhand.fr:25565"));
    }

    @Test
    void autresAdressesRefusees() {
        AdressesAcceptees a = prod();
        assertFalse(a.accepte("1.2.3.4"));
        assertFalse(a.accepte("notskyhand.fr"));
        assertFalse(a.accepte("skyhand.fr.evil.com"));
        assertFalse(a.accepte("192.168.2.1"));
        assertFalse(a.accepte("skyhand1xddns.net"));
        assertFalse(a.accepte(""));
        assertFalse(a.accepte(null));
    }

    @Test
    void filtreCoupeAccepteTout() {
        AdressesAcceptees a = new AdressesAcceptees(false, "skyhand.fr", Set.of(), List.of());
        assertTrue(a.accepte("1.2.3.4"));
        assertTrue(a.accepte(""));
    }
}
