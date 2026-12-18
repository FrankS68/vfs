package consulting.segieth.base.ui;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.ClientCallable;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.applayout.AppLayout;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.avatar.Avatar;
import com.vaadin.flow.component.avatar.AvatarVariant;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.Scroller;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.sidenav.SideNav;
import com.vaadin.flow.component.sidenav.SideNavItem;
import com.vaadin.flow.dom.Style;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.Layout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.QueryParameters;
import com.vaadin.flow.server.menu.MenuConfiguration;
import com.vaadin.flow.server.menu.MenuEntry;
import com.vaadin.flow.theme.lumo.LumoUtility;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;

import com.vaadin.flow.router.RouterLink;

import consulting.segieth.ExplorerIntegration;
import consulting.segieth.admin.AdminView;
import consulting.segieth.changelog.ChangelogView;
import consulting.segieth.feedback.WishDialog;
import consulting.segieth.feedback.WishService;
import consulting.segieth.help.Help;
import consulting.segieth.help.HelpDialog;
import consulting.segieth.update.UpdateService.State;
import consulting.segieth.update.UpdateView;
import consulting.segieth.vfs.ai.AiSuggestionService;
import consulting.segieth.vfs.ui.view.AiSettingsView;
import consulting.segieth.vfs.ui.view.SuggestionReviewView;
import consulting.segieth.vfs.ui.view.FileSystemTreeView;
import consulting.segieth.update.UpdateService;
import de.witchcafe.auth.CurrentUser;
import com.vaadin.flow.server.auth.AnonymousAllowed;

@Layout
@AnonymousAllowed // lesen ohne Anmeldung, ändernde Aktionen nur angemeldet
public final class MainLayout extends AppLayout implements AfterNavigationObserver {

    private final CurrentUser currentUser;
    private final UpdateService updates;
    private final AiSuggestionService aiService;
    private final WishService wishes;
    private final String version;
    private SideNavItem updatesItem;
    private SideNavItem suggestionsItem;

    MainLayout(CurrentUser currentUser, ObjectProvider<ExplorerIntegration> explorerIntegration,
            ObjectProvider<UpdateService> updateService, AiSuggestionService aiService, WishService wishes,
            ObjectProvider<BuildProperties> buildProperties) {
        this.currentUser = currentUser;
        this.aiService = aiService;
        this.wishes = wishes;
        this.version = UpdateService.installed(buildProperties.getIfAvailable()).label();
        UpdateService u = updateService.getIfAvailable();
        this.updates = u != null && u.isAvailable() ? u : null;
        setPrimarySection(Section.DRAWER);
        addToDrawer(createHeader(), new Scroller(createSideNav()));
        // nur in VFS.exe / VFS-java.cmd unter Windows (Profil desktop)
        explorerIntegration.ifAvailable(explorer -> {
            if (explorer.isAvailable()) {
                addToDrawer(createExplorerToggle(explorer));
            }
        });
        RouterLink changelog = createChangelogLink();
        // nur für Admins: Benutzer und OAuth-Provider (Bausteine aus witch-auth)
        RouterLink admin = currentUser.get().isPresent() && AdminView.isAdmin() ? createAdminLink() : null;
        RouterLink first = admin != null ? admin : changelog;
        if (explorerIntegration.getIfAvailable() == null || !explorerIntegration.getIfAvailable().isAvailable()) {
            // sonst schiebt schon der Explorer-Schalter alles Weitere nach unten
            first.getStyle().set("margin-top", "auto");
        }
        if (admin != null) addToDrawer(admin);
        addToDrawer(changelog);
        addToNavbar(createNavbar());
    }

    /**
     * Jeder VFS-Tab meldet sich auf dem BroadcastChannel der {@link TabHandoverView}:
     * Fragt ein neuer Tab „wer ist da?“, antwortet er mit dem Zeitpunkt seiner
     * letzten Benutzung; wird er ausgewählt, öffnet er den Ordner und blinkt im
     * Tab-Titel, bis man zu ihm wechselt.
     */
    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        getElement().executeJs("""
                const layout = this;
                window.__vfsOpenFolder = folder => layout.$server.openFromOtherTab(folder);
                if (window.__vfsTabs || !('BroadcastChannel' in window)) return;
                window.__vfsTabs = true;
                const tab = Math.random().toString(36).slice(2);
                let lastActive = document.hasFocus() ? Date.now() : 1;
                const mark = () => { lastActive = Date.now(); };
                window.addEventListener('focus', mark);
                document.addEventListener('visibilitychange', () => { if (!document.hidden) mark(); });
                document.addEventListener('pointerdown', mark, true);
                const ch = new BroadcastChannel($0);
                ch.onmessage = e => {
                  const m = e.data || {};
                  if (m.type === 'who') {
                    ch.postMessage({ type: 'here', request: m.request, tab, lastActive });
                  } else if (m.type === 'open' && m.tab === tab) {
                    window.__vfsOpenFolder(m.folder || '');
                    // im Tab-Titel bemerkbar machen, bis man herwechselt
                    let n = 0;
                    const blink = setInterval(() => {
                      const base = document.title.replace(/^📂 /, '');
                      document.title = (n++ % 2 === 0) ? '📂 ' + base : base;
                      if ((n > 1 && !document.hidden && document.hasFocus()) || n > 60) {
                        clearInterval(blink);
                        document.title = '📂 ' + base;
                        setTimeout(() => { document.title = document.title.replace(/^📂 /, ''); }, 3000);
                      }
                    }, 800);
                  }
                };
                """, TabHandoverView.CHANNEL);
    }

    /** Ordner, den ein neuer Tab (Explorer „In VFS öffnen“) hierher übergeben hat. */
    @ClientCallable
    private void openFromOtherTab(String folder) {
        if (folder == null || folder.isBlank()) {
            return;
        }
        UI.getCurrent().navigate(FileSystemTreeView.class,
                QueryParameters.of(FileSystemTreeView.OPEN_PARAM, folder));
    }

    /** Schalter für „In VFS öffnen“ im Kontextmenü des Windows-Explorers. */
    private Component createExplorerToggle(ExplorerIntegration explorer) {
        Checkbox toggle = new Checkbox("„In VFS öffnen“ im Explorer", explorer.isRegistered());
        toggle.setTooltipText("Rechtsklick auf einen Ordner im Windows-Explorer öffnet ihn in VFS");
        toggle.addValueChangeListener(e -> {
            if (!e.isFromClient()) {
                return;
            }
            try {
                if (e.getValue()) {
                    explorer.register();
                    Notification.show("Explorer: Rechtsklick auf einen Ordner → „In VFS öffnen“", 4000,
                            Notification.Position.BOTTOM_START).addThemeVariants(NotificationVariant.LUMO_SUCCESS);
                } else {
                    explorer.unregister();
                    Notification.show("Explorer-Eintrag entfernt", 3000, Notification.Position.BOTTOM_START);
                }
            } catch (java.io.IOException ex) {
                toggle.setValue(e.getOldValue());
                Notification.show(ex.getMessage(), 6000, Notification.Position.BOTTOM_START)
                        .addThemeVariants(NotificationVariant.LUMO_ERROR);
            }
        });
        toggle.getStyle().set("padding", "var(--lumo-space-m)").set("margin-top", "auto");
        return toggle;
    }

    /** Klein unten im Menü: Änderungen je Version (ChangelogView). */
    private RouterLink createChangelogLink() {
        RouterLink link = new RouterLink("Änderungen", ChangelogView.class);
        link.getStyle()
                .set("font-size", "var(--lumo-font-size-s)")
                .set("padding", "var(--lumo-space-s) var(--lumo-space-m) var(--lumo-space-m)");
        return link;
    }

    /** Klein unten im Menü, über „Änderungen“: Administration (nur Admins). */
    private RouterLink createAdminLink() {
        RouterLink link = new RouterLink("⚙ Administration", AdminView.class);
        link.getStyle()
                .set("font-size", "var(--lumo-font-size-s)")
                .set("padding", "var(--lumo-space-s) var(--lumo-space-m) 0");
        return link;
    }

    private Component createNavbar() {
        Button backBtn = new Button(new Icon(VaadinIcon.ARROW_LEFT));
        backBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        backBtn.getElement().setAttribute("title", "Zurück");
        backBtn.addClickListener(e ->
            UI.getCurrent().getPage().executeJs("window.history.back()"));

        HorizontalLayout left = new HorizontalLayout(backBtn);
        left.setDefaultVerticalComponentAlignment(FlexComponent.Alignment.CENTER);
        left.setPadding(false);
        left.getStyle().set("padding-left", "12px");

        // User-Info rechts
        HorizontalLayout right = new HorizontalLayout();
        right.setDefaultVerticalComponentAlignment(FlexComponent.Alignment.CENTER);
        right.setSpacing(true);
        right.getStyle().set("padding-right", "12px");

        // für alle: Hilfe zur aktuellen Seite und Wünsche an Vikunja
        Button helpBtn = new Button("Wie geht das?", new Icon(VaadinIcon.QUESTION_CIRCLE_O));
        helpBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        helpBtn.getElement().setAttribute("title", "Hilfe zu dieser Seite und zu allem anderen");
        helpBtn.addClickListener(e -> new HelpDialog(Help.bundled(), currentRoute()).open());
        Button wishBtn = new Button("Das ist doof", new Icon(VaadinIcon.THUMBS_DOWN_O));
        wishBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        wishBtn.getElement().setAttribute("title", "Was stört oder fehlt? Landet als Wunsch in Vikunja.");
        wishBtn.addClickListener(e -> new WishDialog(wishes, wishContext()).open());
        right.add(helpBtn, wishBtn);

        currentUser.get().ifPresent(user -> {
            // Avatar
            // Initialen, darüber das Profilbild, das VFS selbst holt: direkt vom Browser
            // aus liefert Google es an localhost oft nicht aus (kaputtes Bild mit Alt-Text)
            Avatar avatar = new Avatar(user.getPreferredUsername());
            String pictureUrl = user.getPictureUrl();
            if (pictureUrl != null && !pictureUrl.isBlank()) {
                avatar.setImageHandler(AvatarImages.handler(pictureUrl));
            }
            avatar.addThemeVariants(AvatarVariant.LUMO_SMALL);
            right.add(avatar);

            Span userName = new Span(user.getPreferredUsername());
            userName.getStyle()
                    .set("font-size", "0.9em")
                    .set("font-weight", "500")
                    .set("color", "var(--lumo-body-text-color)");
            right.add(userName);

            Button logoutBtn = new Button("Abmelden", new Icon(VaadinIcon.SIGN_OUT));
            logoutBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            logoutBtn.addClickListener(e ->
                UI.getCurrent().getPage().executeJs("window.location.href='/logout'"));
            right.add(logoutBtn);
        });

        if (currentUser.get().isEmpty()) {
            Button loginBtn = new Button("Anmelden", new Icon(VaadinIcon.SIGN_IN));
            loginBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            loginBtn.getElement().setAttribute("title", "Anmelden, um zu taggen, zu verschieben und aufzuräumen");
            loginBtn.addClickListener(e -> UI.getCurrent().navigate("login"));
            right.add(loginBtn);
        }

        HorizontalLayout navbar = new HorizontalLayout(left, right);
        navbar.setWidthFull();
        navbar.setJustifyContentMode(FlexComponent.JustifyContentMode.BETWEEN);
        navbar.setDefaultVerticalComponentAlignment(FlexComponent.Alignment.CENTER);
        navbar.setPadding(false);
        return navbar;
    }

    /** Route der angezeigten Seite, z. B. {@code gallery}; {@code ""} ist der Tree. */
    private static String currentRoute() {
        return UI.getCurrent().getInternals().getActiveViewLocation().getPath();
    }

    /** Woher ein Wunsch kommt: Seite samt Parametern, Benutzer, Version. */
    private WishService.Context wishContext() {
        String page = "/" + UI.getCurrent().getInternals().getActiveViewLocation().getPathWithQueryParameters();
        String user = currentUser.get().map(u -> u.getPreferredUsername()).orElse("nicht angemeldet");
        return new WishService.Context(page, user, version);
    }

    private Component createHeader() {
        // dasselbe Symbol wie auf der Login-Seite (witch-auth.app-icon); als Escape,
        // damit es unabhängig von der Datei-Kodierung der IDE ankommt
        var appLogo = new Span("🗂");
        appLogo.getStyle().set("font-size", "48px").set("line-height", "1");

        var appName = new Span("VFS");
        appName.getStyle().setFontWeight(Style.FontWeight.BOLD).set("font-size", "1.4em");

        var subtitle = new Span("Virtual File System");
        subtitle.getStyle()
                .set("font-size", "0.8em")
                .set("color", "var(--lumo-secondary-text-color)");

        var header = new VerticalLayout(appLogo, appName, subtitle);
        header.setAlignItems(FlexComponent.Alignment.CENTER);
        header.setSpacing(false);
        // Klick auf Logo/Name führt zur Startseite (FileSystem Tree)
        header.getStyle().set("cursor", "pointer");
        header.addClickListener(e -> UI.getCurrent().navigate(""));
        return header;
    }

    private SideNav createSideNav() {
        var nav = new SideNav();
        nav.addClassNames(LumoUtility.Margin.Horizontal.MEDIUM);
        MenuConfiguration.getMenuEntries().forEach(entry -> nav.addItem(createSideNavItem(entry)));
        if (currentUser.get().isPresent()) {
            suggestionsItem = new SideNavItem("KI-Vorschläge", SuggestionReviewView.class, new Icon(VaadinIcon.LIGHTBULB));
            nav.addItem(suggestionsItem);
            nav.addItem(new SideNavItem("KI-Einstellungen", AiSettingsView.class, new Icon(VaadinIcon.MAGIC)));
        }
        // nur für Admins: wer Updates lädt und VFS neu startet, entscheidet der Admin
        if (updates != null && currentUser.get().isPresent() && AdminView.isAdmin()) {
            updatesItem = new SideNavItem("Updates", UpdateView.class, new Icon(VaadinIcon.DOWNLOAD));
            nav.addItem(updatesItem);
        }
        return nav;
    }

    @Override
    public void afterNavigation(AfterNavigationEvent event) {
        refreshBadges();
    }

    /** Abzeichen im Menü der aktuellen Seite auffrischen (z. B. nach dem Übernehmen eines Vorschlags). */
    public static void refreshBadges(UI ui) {
        ui.getInternals().getActiveRouterTargetsChain().stream()
                .filter(MainLayout.class::isInstance).map(MainLayout.class::cast)
                .findFirst().ifPresent(MainLayout::refreshBadges);
    }

    /** Abzeichen im Menü auffrischen: offene KI-Vorschläge, bereitliegendes Update. */
    public void refreshBadges() {
        if (suggestionsItem != null) {
            currentUser.get().ifPresent(user -> {
                long open = aiService.countOpen(user.getUserId().toString());
                Span badge = new Span(String.valueOf(open));
                badge.getElement().getThemeList().add("badge contrast small pill");
                badge.getElement().setAttribute("title", open + " offene Vorschläge");
                suggestionsItem.setSuffixComponent(open > 0 ? badge : null);
            });
        }
        if (updatesItem == null) return;
        // die Prüfung beim Start läuft im Hintergrund
        State state = updates.status().state();
        if (state == State.VERFUEGBAR || state == State.BEREIT) {
            Span badge = new Span(state == State.BEREIT ? "Neustart" : "neu");
            badge.getElement().getThemeList().add("badge success small pill");
            updatesItem.setSuffixComponent(badge);
        } else {
            updatesItem.setSuffixComponent(null);
        }
    }

    private SideNavItem createSideNavItem(MenuEntry menuEntry) {
        if (menuEntry.icon() != null) {
            return new SideNavItem(menuEntry.title(), menuEntry.path(), new Icon(menuEntry.icon()));
        } else {
            return new SideNavItem(menuEntry.title(), menuEntry.path());
        }
    }
}
