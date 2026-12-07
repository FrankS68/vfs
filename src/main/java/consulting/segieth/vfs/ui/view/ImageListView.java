package consulting.segieth.vfs.ui.view;

import java.util.Set;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.contextmenu.GridContextMenu;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.provider.Query;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import com.vaadin.flow.spring.data.VaadinSpringDataHelpers;
import com.vaadin.flow.theme.lumo.LumoUtility;

import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.service.ImageService;

/**
 * Tabelle aller Bilder. Lädt lazy: das Grid holt nur die gerade sichtbaren
 * Seiten aus der Datenbank; Suche und Sortierung laufen in der Datenbank.
 * Kein Menüeintrag, nur über /imagelist erreichbar.
 */
@Route("imagelist")
@PageTitle("Image List")
@AnonymousAllowed // lesen ohne Anmeldung, ändernde Aktionen nur angemeldet
public class ImageListView extends VerticalLayout {

    /** Sortierung, wenn der Benutzer keine Spalte gewählt hat (stabile Seiten). */
    private static final Sort DEFAULT_SORT = Sort.by("name");

    private final ImageService service;
    final Grid<ImageFile> fileSystemGrid;
    private final TextField searchField;
    private final Span countLabel = new Span();
    private Set<ImageFile> selected;
    private ImageFile selectedFileSystem;

    public ImageListView(ImageService service) {
        this.service = service;

        searchField = new TextField();
        searchField.setPlaceholder("Suche nach Name, Pfad oder Beschreibung, z.B. Urlaub 2024");
        searchField.setPrefixComponent(new Icon(VaadinIcon.SEARCH));
        searchField.setClearButtonVisible(true);
        searchField.setWidthFull();
        // LAZY: sucht erst, wenn kurz nicht mehr getippt wird - nicht bei jedem Tastendruck
        searchField.setValueChangeMode(ValueChangeMode.LAZY);
        searchField.addValueChangeListener(e -> refresh());

        Button searchButton = new Button("Suchen", e -> refresh());
        searchButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);

        countLabel.getStyle().set("white-space", "nowrap");

        HorizontalLayout searchBar = new HorizontalLayout(searchField, searchButton, countLabel);
        searchBar.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        searchBar.setWidthFull();

        fileSystemGrid = new Grid<>(ImageFile.class, false);
        fileSystemGrid.addColumn(ImageFile::getName).setHeader("Name")
                .setSortProperty("name").setAutoWidth(true).setFlexGrow(1);
        fileSystemGrid.addColumn(ImageFile::getAddress).setHeader("Pfad")
                .setSortProperty("address").setFlexGrow(3);
        fileSystemGrid.addColumn(ImageFile::getSystem).setHeader("System")
                .setSortProperty("system").setAutoWidth(true).setFlexGrow(0);
        fileSystemGrid.addColumn(ImageFile::getDescription).setHeader("Beschreibung")
                .setSortProperty("description").setAutoWidth(true).setFlexGrow(0);
        fileSystemGrid.addColumn(ImageFile::getFileSize).setHeader("Größe (Bytes)")
                .setSortProperty("fileSize").setAutoWidth(true).setFlexGrow(0);
        fileSystemGrid.addColumn(ImageFile::getModifiedDate).setHeader("Geändert")
                .setSortProperty("modifiedDate").setAutoWidth(true).setFlexGrow(0);
        fileSystemGrid.setSizeFull();

        // Lazy: fetch holt eine Seite, count liefert die Trefferzahl für die Scrollleiste
        fileSystemGrid.setItems(
                query -> service.findImages(searchTerm(), toPageable(query)).stream(),
                query -> (int) Math.min(Integer.MAX_VALUE, service.countImages(searchTerm())));

        GridContextMenu<ImageFile> contextMenu = fileSystemGrid.addContextMenu();
        contextMenu.addItem("Bearbeiten", event -> event.getItem().ifPresent(image -> {
            // Logik zum Bearbeiten
            System.out.println("Edit: " + image.getName());
        }));

        fileSystemGrid.addSelectionListener(event -> {
            selected = event.getAllSelectedItems();
            selectedFileSystem = selected.isEmpty() ? null : selected.iterator().next();
        });

        setSizeFull();
        addClassNames(LumoUtility.BoxSizing.BORDER, LumoUtility.Display.FLEX, LumoUtility.FlexDirection.COLUMN,
                LumoUtility.Padding.MEDIUM, LumoUtility.Gap.SMALL);

        add(searchBar);
        add(fileSystemGrid);
        updateCount();
    }

    private void refresh() {
        fileSystemGrid.getDataProvider().refreshAll();
        updateCount();
    }

    private void updateCount() {
        String term = searchTerm();
        long hits = service.countImages(term);
        countLabel.setText(term.isEmpty()
                ? hits + " Bilder"
                : hits + " von " + service.count() + " Bildern");
    }

    private String searchTerm() {
        return searchField.getValue() == null ? "" : searchField.getValue().trim();
    }

    /** Grid-Abfrage in eine Spring-Seite übersetzen; id als zweite Sortierung hält die Seiten stabil. */
    static Pageable toPageable(Query<ImageFile, ?> query) {
        Sort sort = VaadinSpringDataHelpers.toSpringDataSort(query);
        if (sort.isUnsorted()) {
            sort = DEFAULT_SORT;
        }
        return PageRequest.of(query.getPage(), query.getPageSize(), sort.and(Sort.by("id")));
    }
}
