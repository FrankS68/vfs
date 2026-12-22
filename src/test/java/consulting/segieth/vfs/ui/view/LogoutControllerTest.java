package consulting.segieth.vfs.ui.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class LogoutControllerTest {

    @AfterEach
    void aufraeumen() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void abmeldenFuehrtAufDieStartseite() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("frank", null, List.of()));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/logout");
        MockHttpSession session = new MockHttpSession();
        request.setSession(session);

        String ziel = new LogoutController().logout(request, new MockHttpServletResponse());

        assertEquals("redirect:/", ziel);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals(true, session.isInvalid());
    }

    @Test
    void ohneAnmeldungAuchAufDieStartseite() {
        String ziel = new LogoutController().logout(
                new MockHttpServletRequest("GET", "/logout"), new MockHttpServletResponse());

        assertEquals("redirect:/", ziel);
    }
}
