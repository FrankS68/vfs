package consulting.segieth.update;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.server.auth.AnonymousAllowed;

import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;

/** Updates laden und VFS neu starten darf nur der Admin. */
class UpdateViewTest {

    @Test
    void nurFuerAdmins() {
        assertArrayEquals(new String[] {"ADMIN"}, UpdateView.class.getAnnotation(RolesAllowed.class).value());
        assertNull(UpdateView.class.getAnnotation(AnonymousAllowed.class));
        assertNull(UpdateView.class.getAnnotation(PermitAll.class));
    }
}
