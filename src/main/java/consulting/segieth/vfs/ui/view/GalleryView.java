package consulting.segieth.vfs.ui.view;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;

import com.vaadin.flow.component.ClientCallable;
import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.Shortcuts;
import com.vaadin.flow.component.UI;
import consulting.segieth.base.ui.MainLayout;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexLayout;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.Scroller;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.Menu;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.QueryParameters;
import com.vaadin.flow.router.Route;

import org.springframework.beans.factory.ObjectProvider;

import consulting.segieth.DesktopLauncher;
import consulting.segieth.vfs.ai.AiSuggestionService;
import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.domain.TagRepository;
import consulting.segieth.vfs.service.DuplicateService;
import consulting.segieth.vfs.service.ImageService;
import consulting.segieth.vfs.service.MoveService;
import consulting.segieth.vfs.service.ProcessLogger;
import consulting.segieth.vfs.service.TagService;
import consulting.segieth.vfs.service.TreeService;
import de.witchcafe.auth.AppUserInfo;
import de.witchcafe.auth.CurrentUser;
import com.vaadin.flow.server.auth.AnonymousAllowed;

@Route("gallery")
@PageTitle("Gallery")
@AnonymousAllowed // lesen ohne Anmeldung, ändernde Aktionen nur angemeldet
public class GalleryView extends VerticalLayout implements BeforeEnterObserver {

    private static final int PAGE_SIZE = 20;

    private final ImageService service;
    private final TagService tagService;
    private final CurrentUser currentUser;
    /** Ohne Anmeldung nur ansehen: Taggen und Verschieben werden nicht angezeigt */
    private final boolean canEdit;
    private final MoveService moveService;
    private final TreeService treeService;
    private final TagRepository tagRepository;
    private final AiSuggestionService aiService;
    private final ProcessLogger processLogger;
    /** „✨ Vorschläge prüfen (n)“, nur sichtbar, wenn es offene KI-Vorschläge gibt. */
    private final Button aiReviewBtn = new Button();
    /** Datei im Standardprogramm öffnen; nur im Desktop-Betrieb, sonst {@code null}. */
    private final java.util.function.Consumer<java.io.File> openExternally;

    private final FlexLayout imageContainer;
    private final TextField searchField;
    private final Span folderBanner;
    private final HorizontalLayout selectionBar;
    private final Span selectionLabel;

    private int currentPage = 0;
    private boolean loading = false;
    private boolean hasMore = true;
    private String currentQuery = "";
    private String folderFilter = null;
    private Long tagFilter = null;
    private List<Long> idsFilter = null;

    // Selektion
    /** Ausgewählte Dateien nach ID; auch solche, deren Karte noch nicht geladen ist („Alle auswählen“). */
    private final Map<Long, ImageFile> selected = new LinkedHashMap<>();
    /** Checkbox und Karte je geladener Datei, um die Auswahl anzuzeigen. */
    private final Map<Long, Checkbox> checkboxes = new HashMap<>();
    private final Map<Long, Div> cards = new HashMap<>();
    /** Zuletzt angeklickte Karte: Ausgangspunkt für Shift-Klick. */
    private int anchor = -1;
    private final Checkbox untaggedOnly = new Checkbox("Nur ohne Tags");
    // Alle bisher geladenen Bilder in Reihenfolge
    private final List<ImageFile> loadedImages = new ArrayList<>();

    public static void openForFolder(UI ui, String folderAddress) {
        ui.navigate("gallery", QueryParameters.of("folder",
                java.net.URLEncoder.encode(folderAddress, java.nio.charset.StandardCharsets.UTF_8)));
    }

    /** Öffnet die Gallery mit einer festen Liste von Bild-IDs (z.B. "nur hier"/"nur dort" beim Ordner-Vergleich). */
    public static void openForIds(UI ui, List<Long> ids, String label) {
        String idsParam = ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
        ui.navigate("gallery", QueryParameters.simple(java.util.Map.of(
                "ids", idsParam,
                "label", java.net.URLEncoder.encode(label, java.nio.charset.StandardCharsets.UTF_8))));
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        var params = event.getLocation().getQueryParameters().getParameters();
        if (params.containsKey("ids") && !params.get("ids").isEmpty()) {
            idsFilter = java.util.Arrays.stream(params.get("ids").get(0).split(","))
                    .filter(s -> !s.isBlank())
                    .map(Long::parseLong)
                    .collect(java.util.stream.Collectors.toList());
            folderFilter = null;
            tagFilter = null;
            String label = params.containsKey("label") && !params.get("label").isEmpty()
                    ? java.net.URLDecoder.decode(params.get("label").get(0), java.nio.charset.StandardCharsets.UTF_8)
                    : "Auswahl";
            folderBanner.setText(label + " (" + idsFilter.size() + " Dateien)");
            folderBanner.setVisible(true);
        } else if (params.containsKey("folder") && !params.get("folder").isEmpty()) {
            folderFilter = java.net.URLDecoder.decode(
                    params.get("folder").get(0), java.nio.charset.StandardCharsets.UTF_8);
            tagFilter = null;
            idsFilter = null;
            folderBanner.setText("Ordner: " + folderFilter);
            folderBanner.setVisible(true);
        } else if (params.containsKey("tag") && !params.get("tag").isEmpty()
                && isVisibleTag(Long.parseLong(params.get("tag").get(0)))) {
            tagFilter = Long.parseLong(params.get("tag").get(0));
            folderFilter = null;
            idsFilter = null;
            String tagName = tagRepository.findById(tagFilter)
                    .map(t -> t.getFullPath())
                    .orElse("#" + tagFilter);
            folderBanner.setText("Tag: " + tagName);
            folderBanner.setVisible(true);
        } else {
            folderFilter = null;
            tagFilter = null;
            idsFilter = null;
            folderBanner.setVisible(false);
        }
        startSearch();
    }

    public GalleryView(ImageService service, TagService tagService, CurrentUser currentUser,
                       MoveService moveService, TreeService treeService, TagRepository tagRepository,
                       ObjectProvider<DesktopLauncher> desktopLauncher,
                       AiSuggestionService aiService, ProcessLogger processLogger) {
        this.service = service;
        this.aiService = aiService;
        this.processLogger = processLogger;
        DesktopLauncher launcher = desktopLauncher.getIfAvailable();
        this.openExternally = launcher == null ? null : file -> launcher.openWithSystem(file.toPath());
        this.tagService = tagService;
        this.currentUser = currentUser;
        this.canEdit = currentUser.get().isPresent();
        this.moveService = moveService;
        this.treeService = treeService;
        this.tagRepository = tagRepository;

        // Folder-Banner
        folderBanner = new Span();
        folderBanner.getStyle()
                .set("background", "var(--lumo-primary-color-10pct)")
                .set("color", "var(--lumo-primary-text-color)")
                .set("padding", "4px 12px")
                .set("border-radius", "4px")
                .set("font-size", "0.85em");
        folderBanner.setVisible(false);
        Button clearFolderBtn = new Button(new Icon(VaadinIcon.CLOSE_SMALL), e -> {
            folderFilter = null;
            idsFilter = null;
            folderBanner.setVisible(false);
            startSearch();
        });
        clearFolderBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        HorizontalLayout bannerRow = new HorizontalLayout(folderBanner, clearFolderBtn);
        bannerRow.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        bannerRow.setVisible(false);
        folderBanner.addAttachListener(ev -> bannerRow.setVisible(folderBanner.isVisible()));

        // Suchfeld
        searchField = new TextField();
        searchField.setPlaceholder("Bilder suchen... (Name, Pfad, Beschreibung)");
        searchField.setPrefixComponent(new Icon(VaadinIcon.SEARCH));
        searchField.setClearButtonVisible(true);
        searchField.setWidthFull();

        Button searchButton = new Button("Suchen", event -> startSearch());
        // nur im Suchfeld: sonst löste Enter im Tag-Dialog auch die Suche aus (und leerte die Auswahl)
        searchButton.addClickShortcut(com.vaadin.flow.component.Key.ENTER).listenOn(searchField);

        untaggedOnly.getElement().setAttribute("title",
                "Nur Dateien ohne Tag, auch ohne einen geerbten vom Ordner");
        untaggedOnly.addValueChangeListener(e -> startSearch());
        untaggedOnly.getStyle().set("white-space", "nowrap").set("flex-shrink", "0");

        Button selectAllBtn = new Button("Alle auswählen", e -> selectAll());
        selectAllBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        selectAllBtn.getElement().setAttribute("title",
                "Alle Treffer auswählen, auch die noch nicht geladenen. Einzeln: Strg+Klick, Bereich: Shift+Klick");
        selectAllBtn.setVisible(canEdit);

        aiReviewBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        aiReviewBtn.getElement().setAttribute("title", "Tag-Vorschläge der KI ansehen und übernehmen");
        aiReviewBtn.addClickListener(e -> UI.getCurrent().navigate(SuggestionReviewView.class));
        aiReviewBtn.setVisible(false);

        HorizontalLayout searchBar = new HorizontalLayout(searchField, searchButton, untaggedOnly, selectAllBtn, aiReviewBtn);
        searchBar.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        searchBar.setWidthFull();

        // Selektions-Aktionsleiste (anfangs versteckt)
        selectionLabel = new Span("0 ausgewählt");
        selectionLabel.getStyle().set("font-weight", "bold");

        Button tagSelectedBtn = new Button("🏷 Taggen", e -> tagSelected());
        tagSelectedBtn.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_SMALL);

        Button moveSelectedBtn = new Button("📁 Verschieben", e -> moveSelected());
        moveSelectedBtn.addThemeVariants(ButtonVariant.LUMO_SMALL);
        tagSelectedBtn.setVisible(canEdit);
        moveSelectedBtn.setVisible(canEdit);

        Button aiSelectedBtn = new Button("✨ KI-Vorschläge holen", e -> suggestForSelected());
        aiSelectedBtn.addThemeVariants(ButtonVariant.LUMO_SMALL);
        aiSelectedBtn.getElement().setAttribute("title", "Die KI schlägt Tags für die ausgewählten Bilder vor");
        aiSelectedBtn.setVisible(canEdit);

        Button lockSelectedBtn = new Button("🔒 Nie an KI senden", e -> lockSelected());
        lockSelectedBtn.addThemeVariants(ButtonVariant.LUMO_SMALL);
        lockSelectedBtn.getElement().setAttribute("title",
                "Die ausgewählten Bilder gehen nie an eine KI (für alle Benutzer; aufheben in den KI-Einstellungen)");
        lockSelectedBtn.setVisible(canEdit);

        Button clearSelectionBtn = new Button("✕ Auswahl aufheben", e -> clearSelection());
        clearSelectionBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);

        selectionBar = new HorizontalLayout(selectionLabel, tagSelectedBtn, aiSelectedBtn, lockSelectedBtn, moveSelectedBtn, clearSelectionBtn);
        selectionBar.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        selectionBar.getStyle()
                .set("background", "var(--lumo-primary-color-10pct)")
                .set("padding", "8px 12px")
                .set("border-radius", "6px");
        selectionBar.setVisible(false);

        // Bild-Container
        imageContainer = new FlexLayout();
        imageContainer.setFlexWrap(FlexLayout.FlexWrap.WRAP);
        imageContainer.setJustifyContentMode(JustifyContentMode.START);
        imageContainer.getStyle().set("gap", "15px").set("padding", "10px");
        imageContainer.setWidthFull();

        Scroller scroller = new Scroller(imageContainer);
        scroller.setSizeFull();
        scroller.getElement().executeJs(
            "this.addEventListener('scroll', () => {" +
            "  if (this.scrollTop + this.clientHeight >= this.scrollHeight - 100) {" +
            "    $0.$server.loadNextPage();" +
            "  }" +
            "});", getElement());

        add(searchBar, bannerRow, selectionBar, scroller);
        setSizeFull();
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        refreshAiButton();
        startSearch();
    }

    private void startSearch() {
        currentQuery = searchField.getValue();
        currentPage = 0;
        hasMore = true;
        selected.clear();
        loadedImages.clear();
        checkboxes.clear();
        cards.clear();
        anchor = -1;
        untaggedOnly.setVisible(tagFilter == null && idsFilter == null);
        updateSelectionBar();
        imageContainer.removeAll();
        loadNextPage();
    }

    @ClientCallable
    public void loadNextPage() {
        if (loading || !hasMore) return;
        loading = true;
        UI ui = UI.getCurrent();
        String query = currentQuery;
        String folder = folderFilter;
        List<Long> ids = idsFilter;
        int page = currentPage;

        Thread thread = new Thread(() -> {
            if (ids != null) {
                List<ImageFile> images = page == 0 ? service.findByIds(ids) : List.of();
                ui.access(() -> {
                    images.forEach(image -> {
                        loadedImages.add(image);
                        imageContainer.add(createImageCard(image));
                    });
                    hasMore = false;
                    currentPage++;
                    loading = false;
                });
                return;
            }
            Slice<ImageFile> slice = find(query, folder, PageRequest.of(page, PAGE_SIZE));
            ui.access(() -> {
                slice.getContent().forEach(image -> {
                    loadedImages.add(image);
                    imageContainer.add(createImageCard(image));
                });
                hasMore = slice.hasNext();
                currentPage++;
                loading = false;
            });
        });
        thread.start();
    }

    /** Treffer zu den aktuellen Filtern (Tag, Ordner oder Suche; wahlweise nur ohne Tags). */
    private Slice<ImageFile> find(String query, String folder, Pageable pageable) {
        boolean untagged = untaggedOnly.getValue();
        if (tagFilter != null) return service.findByTag(tagFilter, pageable);
        if (folder != null) {
            return untagged ? service.findUntaggedByFolder(folder, pageable) : service.findByFolder(folder, pageable);
        }
        return untagged ? service.findUntaggedImages(query, pageable) : service.findImages(query, pageable);
    }

    private Component createImageCard(ImageFile image) {
        // Wrapper mit relativer Position für überlagerte Elemente
        Div card = new Div();
        card.getStyle()
                .set("width", "200px")
                .set("position", "relative")
                .set("border", "1px solid #e2e2e2")
                .set("border-radius", "8px")
                .set("overflow", "hidden")
                .set("cursor", "pointer")
                .set("transition", "box-shadow 0.15s");

        // Checkbox oben links — erscheint beim Hover oder wenn bereits selektiert
        Checkbox selectCb = new Checkbox();
        selectCb.setValue(selected.containsKey(image.getId()));
        selectCb.getStyle()
                .set("position", "absolute")
                .set("top", "6px")
                .set("left", "6px")
                .set("z-index", "2")
                .set("background", "rgba(255,255,255,0.85)")
                .set("border-radius", "4px")
                .set("padding", "2px");
        checkboxes.put(image.getId(), selectCb);
        cards.put(image.getId(), card);
        highlight(card, selectCb.getValue());
        selectCb.addValueChangeListener(e -> {
            if (!e.isFromClient()) return;
            select(image, e.getValue());
            anchor = loadedImages.indexOf(image);
            updateSelectionBar();
        });

        // Tag-Button oben rechts
        Button tagBtn = new Button(new Icon(VaadinIcon.TAG));
        tagBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        tagBtn.getStyle()
                .set("position", "absolute")
                .set("top", "4px")
                .set("right", "4px")
                .set("z-index", "2")
                .set("background", "rgba(255,255,255,0.85)")
                .set("border-radius", "4px");
        tagBtn.addClickListener(e -> {
            e.getSource().getUI().ifPresent(ui -> {
                AppUserInfo user = currentUser.require();
                List<consulting.segieth.vfs.domain.FileNode> targets = selected.containsKey(image.getId()) && selected.size() > 1
                        ? new ArrayList<>(selected.values())
                        : List.of(image);
                new TagDialog(targets, tagService, user, () -> {}).open();
            });
        });

        // Bild, Video-Vorschau oder Musik-Symbol
        Component img = MediaViews.tile(image, "200px", "150px");

        Span label = new Span(image.getName());
        label.getStyle()
                .set("font-size", "0.8em")
                .set("padding", "5px")
                .set("display", "block")
                .set("white-space", "nowrap")
                .set("overflow", "hidden")
                .set("text-overflow", "ellipsis");

        // Klick auf Bild öffnet Dialog; Strg/⌘+Klick wählt aus, Shift+Klick einen Bereich
        img.getElement().addEventListener("click", e -> {
            boolean shift = e.getEventData().path("event.shiftKey").asBoolean(false);
            boolean toggle = e.getEventData().path("event.ctrlKey").asBoolean(false) || e.getEventData().path("event.metaKey").asBoolean(false);
            if (canEdit && shift) {
                selectRange(image);
            } else if (canEdit && toggle) {
                select(image, !selected.containsKey(image.getId()));
                anchor = loadedImages.indexOf(image);
                updateSelectionBar();
            } else {
                showImageDialog(image, getCurrentImages());
            }
        }).addEventData("event.shiftKey").addEventData("event.ctrlKey").addEventData("event.metaKey");
        label.addClickListener(e -> showImageDialog(image, getCurrentImages()));

        tagBtn.setVisible(canEdit);
        card.add(selectCb, tagBtn, img, label);
        return card;
    }

    /** Private Tags nur für ihren Besitzer — sonst wird der Tag-Filter aus der URL ignoriert */
    private boolean isVisibleTag(Long tagId) {
        String userId = currentUser.get().map(u -> u.getUserId().toString()).orElse(null);
        return tagRepository.findById(tagId)
                .map(t -> t.isPublic() || (userId != null && userId.equals(t.getOwnerUserId())))
                .orElse(false);
    }

    /** Auswahl einer Datei setzen und an Checkbox und Karte zeigen. */
    private void select(ImageFile image, boolean on) {
        if (on) selected.put(image.getId(), image);
        else selected.remove(image.getId());
        Checkbox cb = checkboxes.get(image.getId());
        if (cb != null && cb.getValue() != on) cb.setValue(on);
        Div card = cards.get(image.getId());
        if (card != null) highlight(card, on);
    }

    private static void highlight(Div card, boolean on) {
        if (on) card.getStyle().set("box-shadow", "0 0 0 3px var(--lumo-primary-color)");
        else card.getStyle().remove("box-shadow");
    }

    /** Shift+Klick: alles zwischen der zuletzt angeklickten Karte und dieser auswählen. */
    private void selectRange(ImageFile image) {
        int to = loadedImages.indexOf(image);
        if (to < 0) return;
        int from = anchor < 0 ? to : anchor;
        for (int i = Math.min(from, to); i <= Math.max(from, to); i++) {
            select(loadedImages.get(i), true);
        }
        anchor = to;
        updateSelectionBar();
    }

    /** Alle Treffer der aktuellen Filter auswählen, auch die noch nicht geladenen. */
    private void selectAll() {
        List<ImageFile> all;
        if (idsFilter != null) {
            all = loadedImages;
        } else {
            all = find(currentQuery, folderFilter, Pageable.unpaged()).getContent();
        }
        all.forEach(image -> select(image, true));
        updateSelectionBar();
    }

    private void updateSelectionBar() {
        selectionBar.setVisible(!selected.isEmpty());
        selectionLabel.setText(selected.size() + " ausgewählt");
    }

    private void clearSelection() {
        new ArrayList<>(selected.values()).forEach(image -> select(image, false));
        anchor = -1;
        updateSelectionBar();
    }

    private void tagSelected() {
        if (selected.isEmpty()) return;
        AppUserInfo user = currentUser.require();
        List<consulting.segieth.vfs.domain.FileNode> nodes = new ArrayList<>(selected.values());
        new TagDialog(nodes, tagService, user, () -> {
            // „Nur ohne Tags“: getaggte Dateien fallen aus der Liste
            if (untaggedOnly.getValue()) startSearch();
        }).open();
    }

    private String userId() {
        return currentUser.require().getUserId().toString();
    }

    /** Knopf „✨ Vorschläge prüfen (n)“ auf den Stand der Datenbank bringen. */
    private void refreshAiButton() {
        if (!canEdit) return;
        long open = aiService.countOpen(userId());
        aiReviewBtn.setText("✨ Vorschläge prüfen (" + open + ")");
        aiReviewBtn.setVisible(open > 0);
        getUI().ifPresent(MainLayout::refreshBadges);
    }

    private void suggestForSelected() {
        if (selected.isEmpty()) return;
        List<ImageFile> nodes = new ArrayList<>(selected.values());
        String what = nodes.size() == 1 ? "„" + nodes.get(0).getName() + "“" : "der Auswahl";
        String label = nodes.size() == 1 ? nodes.get(0).getAddress() : nodes.size() + " ausgewählte Dateien";
        String user = userId();
        AiRuns.start(aiService, processLogger, user, what, label,
                again -> aiService.candidates(nodes, user, again), this::refreshAiButton);
    }

    private void lockSelected() {
        if (selected.isEmpty()) return;
        String user = userId();
        selected.values().forEach(img -> aiService.lock(img, user));
        int n = selected.size();
        Notification.show("🔒 " + (n == 1 ? "1 Bild geht" : n + " Bilder gehen") + " nie an eine KI", 3000,
                Notification.Position.BOTTOM_START).addThemeVariants(NotificationVariant.LUMO_SUCCESS);
    }

    private void moveSelected() {
        if (selected.isEmpty()) return;
        new TreePickerDialog(treeService, targetDir -> {
            int success = 0, failed = 0;
            for (ImageFile img : selected.values()) {
                try {
                    moveService.move(img, targetDir);
                    success++;
                } catch (Exception ex) {
                    failed++;
                    System.err.println("Verschieben fehlgeschlagen: " + ex.getMessage());
                }
            }
            startSearch();
            String msg = success + " Dateien verschoben nach " + targetDir.getName();
            if (failed > 0) msg += ", " + failed + " fehlgeschlagen";
            Notification n = Notification.show(msg, 3000, Notification.Position.BOTTOM_START);
            n.addThemeVariants(failed > 0 ? NotificationVariant.LUMO_WARNING : NotificationVariant.LUMO_SUCCESS);
        }).open();
    }

    /** Taste 1–9: den Schnell-Tag an der Datei setzen oder wieder entfernen. */
    private void toggleQuickTag(ImageFile file, List<Tag> quick, int key, Runnable refresh) {
        if (key > quick.size()) return;
        Tag tag = quick.get(key - 1);
        boolean has = tagService.getTagsForNode(file).stream().anyMatch(t -> t.getId().equals(tag.getId()));
        if (has) tagService.removeTagFromAll(List.of(file), tag);
        else tagService.addTagToAll(List.of(file), tag);
        refresh.run();
    }

    /** KI-Vorschlag im Bild-Dialog: Klick übernimmt, ✕ verwirft. */
    private static Component suggestionChip(String path, Runnable accept, Runnable reject, Runnable refresh) {
        Button take = new Button("✨ " + path, e -> { accept.run(); refresh.run(); });
        take.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_CONTRAST, ButtonVariant.LUMO_TERTIARY);
        take.getElement().setAttribute("title", "KI-Vorschlag: klicken zum Übernehmen");
        Button drop = new Button("✕", e -> { reject.run(); refresh.run(); });
        drop.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_TERTIARY);
        drop.getElement().setAttribute("aria-label", "Vorschlag " + path + " verwerfen");
        Span chip = new Span(take, drop);
        chip.getStyle().set("border", "1px dashed var(--lumo-contrast-30pct)").set("border-radius", "12px")
                .set("display", "inline-flex").set("align-items", "center");
        return chip;
    }

    private static Span tagChip(String text, boolean own) {
        Span chip = new Span(text);
        chip.getStyle()
                .set("background", own ? "var(--lumo-primary-color-10pct)" : "var(--lumo-contrast-10pct)")
                .set("color", own ? "var(--lumo-primary-text-color)" : "var(--lumo-body-text-color)")
                .set("padding", "2px 8px")
                .set("border-radius", "12px")
                .set("font-size", "0.8em");
        return chip;
    }

    private List<ImageFile> getCurrentImages() {
        return new ArrayList<>(loadedImages);
    }

    private void showImageDialog(ImageFile image, List<ImageFile> images) {
        int idx = images.indexOf(image);
        showImageDialogAt(images, idx < 0 ? 0 : idx);
    }

    private void showImageDialogAt(List<ImageFile> images, int startIndex) {
        // Wrapper damit Lambda den Index ändern kann
        int[] currentIdx = {startIndex};

        Dialog dialog = new Dialog();
        dialog.setWidth("90vw");
        dialog.setHeight("90vh");
        dialog.setDraggable(true);
        dialog.setResizable(true);

        // Bild
        Image fullImg = new Image();
        fullImg.setMaxWidth("100%");
        fullImg.setMaxHeight("calc(90vh - 140px)");
        fullImg.getStyle().set("object-fit", "contain").set("display", "block").set("margin", "auto");

        Span titleSpan = new Span();
        titleSpan.getStyle().set("font-weight", "bold").set("font-size", "1.1em");

        Span counterSpan = new Span();
        counterSpan.getStyle().set("color", "gray").set("font-size", "0.85em");

        Span pathInfo = new Span();
        pathInfo.getStyle().set("font-size", "0.8em").set("color", "gray");

        HorizontalLayout tagRow = new HorizontalLayout();
        tagRow.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        tagRow.getStyle().set("flex-wrap", "wrap").set("gap", "6px");

        Button closeBtn = new Button(new Icon(VaadinIcon.CLOSE), e -> dialog.close());
        closeBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);

        Button prevBtn = new Button(new Icon(VaadinIcon.ARROW_LEFT));
        prevBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        // Kürzel nur im Bilddialog, nicht beim Tippen im Tag-Dialog darüber
        prevBtn.addClickShortcut(com.vaadin.flow.component.Key.ARROW_LEFT).listenOn(dialog);

        Button nextBtn = new Button(new Icon(VaadinIcon.ARROW_RIGHT));
        nextBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        nextBtn.addClickShortcut(com.vaadin.flow.component.Key.ARROW_RIGHT).listenOn(dialog);

        HorizontalLayout header = new HorizontalLayout(prevBtn, titleSpan, counterSpan, nextBtn, closeBtn);
        header.setWidthFull();
        header.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        header.expand(titleSpan);

        Div imgWrapper = new Div(fullImg);
        imgWrapper.setWidthFull();
        imgWrapper.getStyle().set("text-align", "center");

        HorizontalLayout quickRow = new HorizontalLayout();
        quickRow.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        quickRow.getStyle().set("flex-wrap", "wrap").set("gap", "6px");

        VerticalLayout content = new VerticalLayout(header, imgWrapper, pathInfo, tagRow, quickRow);
        content.setSizeFull();
        content.setPadding(false);
        content.setSpacing(false);
        content.expand(imgWrapper);
        dialog.add(content);

        // Tags der Datei, geerbte vom Ordner und die Schnell-Tags auf 1–9
        @SuppressWarnings("unchecked")
        List<Tag>[] quick = new List[] { List.of() };
        Runnable[] showTags = new Runnable[1];
        showTags[0] = () -> {
            ImageFile current = images.get(currentIdx[0]);
            AppUserInfo user = currentUser.get().orElse(null);
            List<Tag> own = tagService.getVisibleTagsForNode(current, user);
            tagRow.removeAll();
            own.forEach(tag -> tagRow.add(tagChip(tag.getFullPath(), true)));
            tagService.getInheritedTags(current, user).forEach(tag -> {
                Span chip = tagChip(tag.getFullPath() + " (Ordner)", false);
                chip.getElement().setAttribute("title", "Vom Ordner geerbt");
                tagRow.add(chip);
            });
            quickRow.removeAll();
            if (!canEdit || user == null) return;
            Button editTagsBtn = new Button("🏷 Tags bearbeiten", ev ->
                new TagDialog(List.<consulting.segieth.vfs.domain.FileNode>of(current), tagService, user, showTags[0]).open());
            editTagsBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            tagRow.add(editTagsBtn);
            String uid = user.getUserId().toString();
            for (String path : aiService.openFor(current.getId(), uid)) {
                tagRow.add(suggestionChip(path,
                        () -> aiService.accept(uid, path, List.of(current.getId()), false),
                        () -> aiService.reject(uid, path, List.of(current.getId())),
                        () -> { showTags[0].run(); refreshAiButton(); }));
            }

            quick[0] = RecentTags.current().from(tagService.getAllTags(user));
            if (quick[0].isEmpty()) {
                Span hint = new Span("Tasten 1–9 belegen sich mit den zuletzt vergebenen Tags.");
                hint.getStyle().set("font-size", "0.8em").set("color", "var(--lumo-secondary-text-color)");
                quickRow.add(hint);
                return;
            }
            Span keysLabel = new Span("Tasten:");
            keysLabel.getStyle().set("font-size", "0.8em").set("color", "var(--lumo-secondary-text-color)");
            quickRow.add(keysLabel);
            for (int i = 0; i < quick[0].size(); i++) {
                Tag tag = quick[0].get(i);
                boolean on = own.stream().anyMatch(t -> t.getId().equals(tag.getId()));
                int key = i + 1;
                Button b = new Button(key + "  " + tag.getFullPath(), ev -> toggleQuickTag(images.get(currentIdx[0]), quick[0], key, showTags[0]));
                b.addThemeVariants(ButtonVariant.LUMO_SMALL);
                if (on) b.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
                b.getElement().setAttribute("title", (on ? "Taste " + key + ": entfernen" : "Taste " + key + ": zuweisen"));
                quickRow.add(b);
            }
        };
        if (canEdit) {
            Key[] digits = { Key.DIGIT_1, Key.DIGIT_2, Key.DIGIT_3, Key.DIGIT_4, Key.DIGIT_5,
                    Key.DIGIT_6, Key.DIGIT_7, Key.DIGIT_8, Key.DIGIT_9 };
            Key[] numpad = { Key.NUMPAD_1, Key.NUMPAD_2, Key.NUMPAD_3, Key.NUMPAD_4, Key.NUMPAD_5,
                    Key.NUMPAD_6, Key.NUMPAD_7, Key.NUMPAD_8, Key.NUMPAD_9 };
            for (int i = 0; i < 9; i++) {
                int key = i + 1;
                for (Key k : new Key[] { digits[i], numpad[i] }) {
                    Shortcuts.addShortcutListener(dialog,
                            () -> toggleQuickTag(images.get(currentIdx[0]), quick[0], key, showTags[0]), k)
                            .listenOn(dialog);
                }
            }
        }

        // Bild laden
        Runnable loadImage = () -> {
            ImageFile current = images.get(currentIdx[0]);
            titleSpan.setText(current.getName());
            counterSpan.setText((currentIdx[0] + 1) + " / " + images.size());
            pathInfo.setText(current.getAddress());
            prevBtn.setEnabled(currentIdx[0] > 0);
            nextBtn.setEnabled(currentIdx[0] < images.size() - 1);

            imgWrapper.removeAll();
            if (!current.isPicture()) {
                // Video/Musik: Player statt Bild
                imgWrapper.add(MediaViews.player(current, "calc(90vh - 140px)", openExternally));
            } else {
                imgWrapper.add(fullImg);
                // Thumbnail sofort
                if (current.hasThumbnail()) {
                    fullImg.setSrc(ImageSources.thumbnail(current));
                } else {
                    fullImg.setSrc("icons/icon.png");
                }

                // Original asynchron
                UI ui = UI.getCurrent();
                Thread t = new Thread(() -> {
                    try {
                        java.io.File file = current.getPath().toFile();
                        if (file.exists() && file.canRead()) {
                            ui.access(() -> {
                                // inzwischen weitergeblättert? Dann nicht mehr setzen
                                if (images.get(currentIdx[0]) == current) {
                                    fullImg.setSrc(ImageSources.original(file));
                                }
                            });
                        }
                    } catch (Exception ignored) {}
                });
                t.start();
            }

            showTags[0].run();

            // Navigation zu nächster Seite wenn am Ende
            if (currentIdx[0] == images.size() - 1 && hasMore) {
                loadNextPage();
            }
        };

        prevBtn.addClickListener(e -> {
            if (currentIdx[0] > 0) { currentIdx[0]--; loadImage.run(); }
        });
        nextBtn.addClickListener(e -> {
            if (currentIdx[0] < images.size() - 1) { currentIdx[0]++; loadImage.run(); }
        });

        loadImage.run();
        dialog.open();
    }
}
