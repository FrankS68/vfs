package consulting.segieth.base.security;

import java.util.Arrays;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinServiceInitListener;
import com.vaadin.flow.server.VaadinServletRequest;

import de.witchcafe.auth.oauth2.OAuthLoginView;

/**
 * Ohne Anmeldung nur aus dem Heimnetz ({@link HomeNetwork}): von draußen, etwa über
 * computer.segieth.cologne, führt jede Seite zur Anmeldung. Abschalten mit
 * {@code vfs.anonym.nur-heimnetz=false}, weitere interne Namen in {@code vfs.anonym.hosts}.
 * <p>
 * Bilder und Videos liefert VFS nur über die Seiten aus; wer keine Seite sieht, bekommt
 * auch keine Bilder.
 */
@Component
public class AnonymousAccessGuard implements VaadinServiceInitListener {

    private static final Logger log = LoggerFactory.getLogger(AnonymousAccessGuard.class);

    private final boolean homeNetworkOnly;
    private final HomeNetwork homeNetwork;

    public AnonymousAccessGuard(@Value("${vfs.anonym.nur-heimnetz:true}") boolean homeNetworkOnly,
            @Value("${vfs.anonym.hosts:}") String hosts) {
        this.homeNetworkOnly = homeNetworkOnly;
        this.homeNetwork = new HomeNetwork(Arrays.asList(hosts.split(",")));
    }

    @Override
    public void serviceInit(ServiceInitEvent event) {
        if (!homeNetworkOnly) return;
        event.getSource().addUIInitListener(ui -> ui.getUI().addBeforeEnterListener(this::check));
    }

    private void check(BeforeEnterEvent event) {
        if (OAuthLoginView.class.equals(event.getNavigationTarget()) || signedIn()) return;
        VaadinRequest request = VaadinRequest.getCurrent();
        if (request instanceof VaadinServletRequest servlet && homeNetwork.contains(servlet.getHttpServletRequest())) {
            return;
        }
        log.debug("Ohne Anmeldung von außerhalb des Heimnetzes: {} → Anmeldung", event.getLocation().getPath());
        event.forwardTo(OAuthLoginView.class);
    }

    private static boolean signedIn() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken);
    }
}
