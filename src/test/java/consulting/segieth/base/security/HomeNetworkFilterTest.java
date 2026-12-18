package consulting.segieth.base.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.Filter;

/** Von draußen „Kein Zugriff“ – auch auf die Anmeldung; im Heimnetz geht alles durch. */
class HomeNetworkFilterTest {

    private final Filter filter = HomeNetworkFilter.filter(new HomeNetwork(List.of()));

    @Test
    void vonDraussenKeinZugriffAuchNichtAufDieAnmeldung() throws Exception {
        for (String path : List.of("/", "/login", "/oauth2/authorization/google", "/admin")) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request("84.1.2.3", "computer.segieth.cologne", path), response, chain);
            assertEquals(403, response.getStatus(), path);
            assertNull(chain.getRequest(), path + " darf nicht weiterlaufen");
            assertTrue(response.getContentAsString().contains("Kein Zugriff"), path);
        }
    }

    @Test
    void imHeimnetzGehtEsWeiter() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("192.168.178.20", "spiekeroog.fritz.box:8080", "/login"), response, chain);
        assertEquals(200, response.getStatus());
        assertNotNull(chain.getRequest());
    }

    private static MockHttpServletRequest request(String remote, String host, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRemoteAddr(remote);
        request.addHeader("Host", host);
        return request;
    }
}
