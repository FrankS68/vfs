package consulting.segieth.update;

import org.springframework.beans.factory.ObjectProvider;

import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouterLink;

import consulting.segieth.changelog.ChangelogView;
import de.witchcafe.auth.AppRoles;
import jakarta.annotation.security.RolesAllowed;

/**
 * Seite „Updates“: laufende Version, Kanal und Laden/Neustart ({@link UpdatePanel}).
 * Im Menü nur bei VFS.exe / VFS-java.cmd unter Windows, und nur für Admins.
 */
@Route(UpdateView.ROUTE)
@PageTitle("Updates")
@RolesAllowed(AppRoles.ADMIN)
public class UpdateView extends VerticalLayout {

    public static final String ROUTE = "updates";

    public UpdateView(ObjectProvider<UpdateService> updateService) {
        setMaxWidth("520px");
        add(new H2("Updates"));
        UpdateService updates = updateService.getIfAvailable();
        if (updates == null || !updates.isAvailable()) {
            add(new Paragraph("Updates gibt es nur für die Windows-App (VFS.exe oder VFS-java.cmd). "
                    + "Diese Installation aktualisiert sich nicht selbst."));
            return;
        }
        UpdatePanel panel = new UpdatePanel(updates);
        panel.setPadding(false);
        Paragraph channels = new Paragraph("Release: nur freigegebene Versionen. Snapshot: zusätzlich jeder neue "
                + "Stand, sobald er fertig gebaut ist. VFS sucht beim Start selbst; ↻ sucht erneut, auch wenn "
                + "schon ein Update geladen ist.");
        channels.getStyle().set("color", "var(--lumo-secondary-text-color)").set("font-size", "var(--lumo-font-size-s)");
        add(panel, channels, new RouterLink("Was ist neu? → Änderungen", ChangelogView.class));
    }
}
