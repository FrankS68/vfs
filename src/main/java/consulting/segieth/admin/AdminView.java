package consulting.segieth.admin;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.tabs.TabSheet;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import consulting.segieth.feedback.VikunjaPanel;
import consulting.segieth.feedback.WishService;
import de.witchcafe.auth.AppRoles;
import de.witchcafe.auth.domain.UserManagementService;
import de.witchcafe.auth.ui.ProviderCredentialsPanel;
import de.witchcafe.auth.ui.UserAdminPanel;
import jakarta.annotation.security.RolesAllowed;

/**
 * Seite „Administration“, nur für Admins: die Bausteine aus witch-auth für Benutzer
 * (sperren, Rolle) und die Anmeldung über OAuth-Provider (Client-ID und Secret
 * eintragen; gespeichert in der lokalen Credentials-Datei, nie in git), dazu das
 * Vikunja-Projekt für „Das ist doof“.
 */
@Route(AdminView.ROUTE)
@PageTitle("Administration")
@RolesAllowed(AppRoles.ADMIN)
public class AdminView extends VerticalLayout {

    public static final String ROUTE = "admin";

    public AdminView(UserManagementService users, ObjectProvider<ClientRegistrationRepository> registrations,
            WishService wishes) {
        setSizeFull();
        TabSheet tabs = new TabSheet();
        tabs.setSizeFull();
        tabs.add("👥 Benutzer", new UserAdminPanel(users));
        ClientRegistrationRepository repository = registrations.getIfAvailable();
        tabs.add("🔑 Anmeldung (OAuth-Provider)", repository != null ? new ProviderCredentialsPanel(repository)
                : new Paragraph("Keine OAuth-Anmeldung eingerichtet."));
        // wohin „Das ist doof“ die Wünsche schickt
        tabs.add("💡 Wünsche (Vikunja)", new VikunjaPanel(wishes));
        add(new H2("Administration"), tabs);
    }

    /** Ist der angemeldete Benutzer Admin? Für den Menüpunkt. */
    public static boolean isAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> ("ROLE_" + AppRoles.ADMIN).equals(a.getAuthority()));
    }
}
