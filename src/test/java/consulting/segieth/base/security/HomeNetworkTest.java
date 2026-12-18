package consulting.segieth.base.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/** Ohne Anmeldung nur aus dem Heimnetz: spiekeroog.fritz.box ja, computer.segieth.cologne nein. */
class HomeNetworkTest {

    private final HomeNetwork net = new HomeNetwork(List.of(" vfs.heim ", ""));

    @Test
    void ausDemHeimnetz() {
        assertTrue(net.contains(request("192.168.178.20", "spiekeroog.fritz.box:8080")));
        assertTrue(net.contains(request("192.168.178.20", "192.168.178.10:8080")));
        assertTrue(net.contains(request("192.168.178.20", "spiekeroog")));
        assertTrue(net.contains(request("127.0.0.1", "localhost:8080")));
        assertTrue(net.contains(request("10.0.0.7", "vfs.heim")), "eingestellter Name");
        assertTrue(net.contains(request("fd00::5", "[fd00::1]:8080")));
        assertTrue(net.contains(request("fe80::1", "[::1]:8080")));
    }

    @Test
    void vonDraussenDirekt() {
        assertFalse(net.contains(request("84.1.2.3", "computer.segieth.cologne")));
        assertFalse(net.contains(request("84.1.2.3", "spiekeroog.fritz.box")), "Name gefälscht");
        assertFalse(net.contains(request("2a02:810::1", "[fd00::1]:8080")));
        MockHttpServletRequest spoofed = request("84.1.2.3", "spiekeroog.fritz.box");
        spoofed.addHeader("X-Forwarded-For", "192.168.178.20");
        assertFalse(net.contains(spoofed), "behaupteter Absender zählt nicht");
    }

    @Test
    void ueberDenProxyImHeimnetz() {
        assertFalse(net.contains(request("192.168.178.2", "computer.segieth.cologne")), "Proxy reicht den Namen durch");

        MockHttpServletRequest forwarded = request("192.168.178.2", "spiekeroog.fritz.box");
        forwarded.addHeader("X-Forwarded-For", "84.1.2.3");
        assertFalse(net.contains(forwarded), "Proxy schreibt den Namen um, der Absender ist draußen");

        MockHttpServletRequest forwardedHost = request("192.168.178.2", "192.168.178.10:8080");
        forwardedHost.addHeader("X-Forwarded-Host", "computer.segieth.cologne");
        assertFalse(net.contains(forwardedHost));

        MockHttpServletRequest standard = request("192.168.178.2", "192.168.178.10");
        standard.addHeader("Forwarded", "for=\"[2a02:810::1]:5555\";host=computer.segieth.cologne;proto=https");
        assertFalse(net.contains(standard));

        MockHttpServletRequest internal = request("192.168.178.2", "spiekeroog.fritz.box");
        internal.addHeader("X-Forwarded-For", "192.168.178.20");
        assertTrue(net.contains(internal), "Proxy, aber Absender im Heimnetz");
    }

    @Test
    void echteGegenstelleVorDemForwardedFilter() {
        // Springs ForwardedHeaderFilter ersetzt getRemoteAddr() durch X-Forwarded-For
        MockHttpServletRequest raw = request("84.1.2.3", "spiekeroog.fritz.box");
        HttpServletRequest wrapped = new HttpServletRequestWrapper(raw) {
            @Override public String getRemoteAddr() { return "192.168.178.20"; }
        };
        assertFalse(net.contains(wrapped));
    }

    @Test
    void adressen() {
        assertEquals("fd00::1", HomeNetwork.stripPort("[fd00::1]:8080"));
        assertEquals("spiekeroog.fritz.box", HomeNetwork.stripPort("spiekeroog.fritz.box:8080"));
        assertEquals("::1", HomeNetwork.stripPort("::1"));
        assertTrue(HomeNetwork.internalAddress("172.20.0.3"));
        assertFalse(HomeNetwork.internalAddress("172.32.0.3"));
        assertFalse(HomeNetwork.internalAddress("100.64.1.1"), "CGNAT ist nicht das Heimnetz");
        assertFalse(HomeNetwork.internalAddress("computer.segieth.cologne"), "keine Namensauflösung");
        assertFalse(net.internalHost("computer.segieth.cologne"));
        assertFalse(net.internalHost("fritz.box.evil.com"));
    }

    private static MockHttpServletRequest request(String remote, String host) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/");
        request.setRemoteAddr(remote);
        request.addHeader("Host", host);
        return request;
    }
}
