package consulting.segieth.base.ui;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.auth.AnonymousAllowed;

/**
 * Übergabe für „In VFS öffnen“ aus dem Explorer, wenn VFS schon läuft:
 * {@code /uebergabe?open=C:\Fotos}.
 * <p>
 * Windows öffnet dafür immer einen neuen Browser-Tab. Diese Seite fragt über
 * einen {@code BroadcastChannel}, ob schon ein VFS-Tab offen ist. Wenn ja,
 * öffnet der zuletzt benutzte den Ordner (siehe {@link MainLayout}) und macht
 * sich im Tab-Titel bemerkbar; dieser Tab schließt sich wieder. Antwortet keiner,
 * wird dieser Tab selbst zu VFS und öffnet den Ordner.
 */
@Route(value = TabHandoverView.ROUTE, autoLayout = false)
@PageTitle("VFS")
@AnonymousAllowed
public class TabHandoverView extends Div implements BeforeEnterObserver {

    public static final String ROUTE = "uebergabe";
    /** Name des BroadcastChannels, über den sich die VFS-Tabs abstimmen. */
    static final String CHANNEL = "vfs-tabs";
    /** So lange wartet der neue Tab auf Antwort eines vorhandenen. */
    static final int ANSWER_WAIT_MS = 700;

    private String folder = "";

    public TabHandoverView() {
        setText("VFS wird geöffnet …");
        getStyle()
                .set("font-family", "var(--lumo-font-family, sans-serif)")
                .set("padding", "2em")
                .set("color", "var(--lumo-secondary-text-color, #555)");
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        folder = event.getLocation().getQueryParameters().getSingleParameter("open").orElse("");
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        String here = "./?open=" + URLEncoder.encode(folder, StandardCharsets.UTF_8).replace("+", "%20");
        getElement().executeJs("""
                const host = this, folder = $0, here = $1;
                if (!('BroadcastChannel' in window)) { location.replace(here); return; }
                const ch = new BroadcastChannel($2);
                const request = Math.random().toString(36).slice(2);
                const answers = [];
                ch.onmessage = e => {
                  const m = e.data || {};
                  if (m.type === 'here' && m.request === request) answers.push(m);
                };
                ch.postMessage({ type: 'who', request });
                setTimeout(() => {
                  if (answers.length === 0) { ch.close(); location.replace(here); return; }
                  answers.sort((a, b) => b.lastActive - a.lastActive);
                  ch.postMessage({ type: 'open', tab: answers[0].tab, folder });
                  ch.close();
                  host.textContent = 'Der Ordner wird in deinem VFS-Tab geöffnet (Titel „📂 VFS“). '
                    + 'Dieser Tab schließt sich gleich.';
                  setTimeout(() => {
                    window.close();
                    // Schließen kann der Browser verweigern: dann Hinweis und Ausweg
                    setTimeout(() => {
                      host.textContent = 'Der Ordner ist in deinem VFS-Tab (Titel „📂 VFS“) geöffnet. '
                        + 'Diesen Tab kannst du schließen. ';
                      const a = document.createElement('a');
                      a.href = here;
                      a.textContent = 'Lieber hier weiterarbeiten';
                      host.appendChild(a);
                    }, 400);
                  }, 1200);
                }, $3);
                """, folder, here, CHANNEL, ANSWER_WAIT_MS);
    }
}
