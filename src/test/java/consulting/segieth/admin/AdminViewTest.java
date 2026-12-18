package consulting.segieth.admin;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.context.ActiveProfiles;

import com.vaadin.flow.component.tabs.TabSheet;

import consulting.segieth.feedback.VikunjaPanel;
import consulting.segieth.feedback.WishService;
import de.witchcafe.auth.domain.UserManagementService;
import de.witchcafe.auth.ui.UserAdminPanel;
import jakarta.annotation.security.RolesAllowed;

/** Administration: Bausteine aus witch-auth, nur für Admins. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
class AdminViewTest {

    @Autowired UserManagementService users;
    @Autowired ObjectProvider<ClientRegistrationRepository> registrations;
    @Autowired WishService wishes;

    @AfterEach
    void abmelden() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void nurFuerAdmins() {
        assertArrayEquals(new String[] {"ADMIN"}, AdminView.class.getAnnotation(RolesAllowed.class).value());

        assertFalse(AdminView.isAdmin(), "nicht angemeldet");
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("u", null, "ROLE_USER"));
        assertFalse(AdminView.isAdmin());
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("a", null, "ROLE_ADMIN"));
        assertTrue(AdminView.isAdmin());
    }

    @Test
    void benutzerUndProvider() {
        AdminView view = new AdminView(users, registrations, wishes);
        TabSheet tabs = (TabSheet) view.getChildren().filter(TabSheet.class::isInstance).findFirst().orElseThrow();
        assertEquals(3, tabs.getTabCount());
        tabs.setSelectedIndex(2);
        assertEquals("💡 Wünsche (Vikunja)", tabs.getSelectedTab().getLabel());
        assertTrue(tabs.getComponent(tabs.getSelectedTab()) instanceof VikunjaPanel);
        tabs.setSelectedIndex(1);
        assertEquals("🔑 Anmeldung (OAuth-Provider)", tabs.getSelectedTab().getLabel());
        tabs.setSelectedIndex(0);
        assertEquals("👥 Benutzer", tabs.getSelectedTab().getLabel());
        assertTrue(tabs.getComponent(tabs.getSelectedTab()) instanceof UserAdminPanel);
    }
}
