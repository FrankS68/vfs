package consulting.segieth.vfs.ui.view;

import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid.SelectionMode;
import com.vaadin.flow.component.grid.contextmenu.GridContextMenu;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent.Alignment;
import com.vaadin.flow.component.orderedlayout.FlexComponent.JustifyContentMode;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.treegrid.TreeGrid;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.Menu;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.PreserveOnRefresh;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.theme.lumo.LumoUtility;

import consulting.segieth.vfs.ai.AiLock;
import consulting.segieth.vfs.ai.AiSuggestionService;
import consulting.segieth.vfs.autotag.AutoTagService;
import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.service.DuplicateService;
import consulting.segieth.vfs.service.FileSystemMergeService;
import consulting.segieth.vfs.service.FileSystemRemovalService;
import consulting.segieth.vfs.service.FileSystemService;
import consulting.segieth.vfs.service.FolderOpenService;
import consulting.segieth.vfs.service.HashService;
import consulting.segieth.vfs.service.ImageService;
import consulting.segieth.vfs.service.MoveService;
import consulting.segieth.vfs.service.ProcessLogger;
import consulting.segieth.vfs.service.ProcessLogger.ProcessType;
import consulting.segieth.vfs.service.TagService;
import consulting.segieth.vfs.service.TreeService;
import consulting.segieth.vfs.service.TreeStateService;
import consulting.segieth.vfs.service.VFSNode;
import de.witchcafe.auth.AppUserInfo;
import de.witchcafe.auth.CurrentUser;
import com.vaadin.flow.server.auth.AnonymousAllowed;

@Route("")
@PageTitle("FileSystem Tree")
@Menu(order = 1, icon = "vaadin:folder-open", title = "FileSystem Tree")
@PreserveOnRefresh
@AnonymousAllowed // lesen ohne Anmeldung, ändernde Aktionen nur angemeldet
public class FileSystemTreeView extends FileSystemView implements BeforeEnterObserver {

    /** Query-Parameter für „In VFS öffnen“ aus dem Windows-Explorer: {@code /?open=C:\Fotos} */
    public static final String OPEN_PARAM = "open";

    private final TreeService treeService;
    private final DuplicateService duplicateService;
    private final MoveService moveService;
    private final TagService tagService;
    private final CurrentUser currentUser;
    /** Ohne Anmeldung nur lesen: ändernde Aktionen werden nicht angezeigt */
    private final boolean canEdit;
    private final ProcessLogger processLogger;
    private final HashService hashService;
    private final HorizontalLayout multiActionBar;
    private final Span multiSelectionLabel;
    TreeGrid<VFSNode> fileSystemTree;
    private VFSNode selectedNode = null; // beliebiger selektierter Knoten für Scan

    private DuplicateDialogs duplicateDialogs;
    private final FolderOpenService folderOpenService;
    private final FileSystemRemovalService removalService;
    private final AutoTagService autoTagService;
    private final AiSuggestionService aiService;
    private final FileSystemMergeService mergeService;
    /** Alle KI-Sperren, für das 🔒 in der Liste und das Kontextmenü. */
    private List<AiLock> aiLocks;
    /** Ordner aus {@code ?open=}, der nach dem Anhängen an die UI geöffnet wird */
    private String pendingOpen;

    private static final VFSNode TAG_ROOT = FileSystemTreeDataProvider.TAG_ROOT;

    public FileSystemTreeView(FileSystemService fsService, TreeService treeService,
                               DuplicateService duplicateService, MoveService moveService,
                               TagService tagService, CurrentUser currentUser,
                               ProcessLogger processLogger,
                               ImageService imageService, HashService hashService,
                               FolderOpenService folderOpenService,
                               FileSystemRemovalService removalService,
                               AutoTagService autoTagService,
                               AiSuggestionService aiService,
                               FileSystemMergeService mergeService) {
        super(fsService);
        this.mergeService = mergeService;
        this.autoTagService = autoTagService;
        this.aiService = aiService;
        this.aiLocks = aiService.allLocks();
        this.folderOpenService = folderOpenService;
        this.removalService = removalService;
        this.treeService = treeService;
        this.duplicateService = duplicateService;
        this.moveService = moveService;
        this.tagService = tagService;
        this.currentUser = currentUser;
        this.canEdit = currentUser.get().isPresent();
        this.processLogger = processLogger;
        this.hashService = hashService;
        HorizontalLayout toolbar = createToolbar(imageService);

        // Multi-Aktionsleiste
        multiSelectionLabel = new Span();
        multiActionBar = createMultiActionBar();

        fileSystemTree = new TreeGrid<>();
        fileSystemTree.setDataProvider(new FileSystemTreeDataProvider(treeService, tagService, currentUser,
                // erst nach dem laufenden Datenabruf neu zeichnen, nicht mittendrin
                folder -> UI.getCurrent().access(() -> redraw(treeService.withAncestors(folder), false))));
        duplicateDialogs = new DuplicateDialogs(duplicateService, treeService, tagService, hashService, canEdit, fileSystemTree);

        // Name-Spalte
        fileSystemTree.addHierarchyColumn(VFSNode::getName).setHeader("Name").setFlexGrow(3);
        fileSystemTree.addColumn(node -> {
            if (node == TAG_ROOT || node instanceof TagNode) return "tag";
            if (node.getFileNode() == null) return "";
            if (TreeService.isLink(node)) return "Verknüpfung";
            return node.getFileNode().getType();
        }).setHeader("Typ").setFlexGrow(1);
        fileSystemTree.addColumn(VFSNode::getInfo).setHeader("Info").setFlexGrow(2);

        // Duplikat-Spalte
        fileSystemTree.addComponentColumn(node -> {
            if (node == TAG_ROOT || node instanceof TagNode) return new Span();
            if (node.getFileNode() == null) return new Span();
            if (!node.isHasDuplicate()) return new Span();
            Icon icon = VaadinIcon.COPY.create();
            icon.setColor("var(--lumo-error-color)");
            icon.setSize("1em");
            icon.getStyle().set("cursor", "pointer");
            icon.getElement().setAttribute("title", "Duplikat — klicken für Details");
            icon.addClickListener(e -> {
                if (node.getFileNode().getContentHash() != null) {
                    duplicateDialogs.showDuplicateDialog(node.getFileNode());
                } else {
                    duplicateDialogs.showDuplicatesForFolder(node.getFileNode().getSystem(), node.getFileNode().getAddress());
                }
            });
            return icon;
        }).setHeader("").setWidth("50px").setFlexGrow(0);

        // 🔒 = nie an KI senden (eigene Sperre kräftig, geerbte blass)
        fileSystemTree.addComponentColumn(node -> {
            if (node == TAG_ROOT || node instanceof TagNode || node.getFileNode() == null) return new Span();
            AiLock lock = lockFor(node.getFileNode());
            if (lock == null) return new Span();
            boolean own = lock.getAddress().equals(node.getFileNode().getAddress());
            Icon mark = VaadinIcon.LOCK.create();
            mark.setSize("1em");
            mark.setColor(own ? "var(--lumo-body-text-color)" : "var(--lumo-tertiary-text-color)");
            mark.getElement().setAttribute("title", own ? "Nie an KI senden"
                    : "Nie an KI senden (über „" + lastSegment(lock.getAddress()) + "“)");
            return mark;
        }).setHeader("").setWidth("50px").setFlexGrow(0);


        // Aktionsspalte
        TreeNodeActions nodeActions = new TreeNodeActions(tagService, currentUser, canEdit, fileSystemTree, duplicateDialogs,
                link -> openFolder(link.getAddress()));
        fileSystemTree.addComponentColumn(nodeActions::create).setHeader("Aktionen").setWidth("120px").setFlexGrow(0);

        fileSystemTree.setSizeFull();
        // Verknüpfung (eingehängtes Dateisystem): Doppelklick öffnet den Ordner
        fileSystemTree.addItemDoubleClickListener(e -> {
            if (TreeService.isLink(e.getItem())) openFolder(e.getItem().getFileNode().getAddress());
        });

        // Aufklapp-State speichern
        fileSystemTree.addExpandListener(event -> event.getItems().forEach(node -> {
            if (node == TAG_ROOT) TreeStateService.expand("__TAG_ROOT__");
            else if (node instanceof TagNode tn) TreeStateService.expand("__TAG__" + tn.getTag().getId());
            else if (node.getFileNode() != null) TreeStateService.expand(node.getFileNode().getAddress());
        }));
        fileSystemTree.addCollapseListener(event -> event.getItems().forEach(node -> {
            if (node == TAG_ROOT) TreeStateService.collapse("__TAG_ROOT__");
            else if (node instanceof TagNode tn) TreeStateService.collapse("__TAG__" + tn.getTag().getId());
            else if (node.getFileNode() != null) TreeStateService.collapse(node.getFileNode().getAddress());
        }));

        fileSystemTree.setSelectionMode(SelectionMode.MULTI);
        fileSystemTree.addSelectionListener(event -> {
            Set<VFSNode> sel = event.getAllSelectedItems();
            multiActionBar.setVisible(!sel.isEmpty());
            multiSelectionLabel.setText(sel.size() + " ausgewählt");
            if (sel.size() == 1) {
                sel.stream().findFirst().ifPresent(node -> {
                    selectedNode = node;
                    if (node.getFileNode() instanceof consulting.segieth.vfs.domain.FileSystem fs
                            && ("system".equals(fs.getType()) || TreeService.isLink(node))) {
                        selectedFileSystem = fs;
                    } else {
                        selectedFileSystem = null;
                    }
                });
            } else {
                selectedNode = null;
            }
        });

        createContextMenu();

        setSizeFull();
        addClassNames(LumoUtility.BoxSizing.BORDER, LumoUtility.Display.FLEX,
                LumoUtility.FlexDirection.COLUMN, LumoUtility.Padding.MEDIUM, LumoUtility.Gap.SMALL);
        add(toolbar, multiActionBar, fileSystemTree);
    }

    /** Werkzeugleiste oben: Neu laden; angemeldet zusätzlich Scan, Dateisystem anlegen/bearbeiten/löschen, Thumbnails, Hashes. */
    private HorizontalLayout createToolbar(ImageService imageService) {
        Button refreshBtn = new Button("Tree neu laden", new Icon(VaadinIcon.REFRESH));
        refreshBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        refreshBtn.getElement().setAttribute("title", "Tree aus der Datenbank neu laden (kein Dateisystem-Zugriff)");
        refreshBtn.addClickListener(e -> refreshAll());

        Button scanBtn = new Button("Verzeichnis scannen", new Icon(VaadinIcon.SEARCH));
        scanBtn.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        scanBtn.getElement().setAttribute("title", "Ausgewähltes Verzeichnis vom Dateisystem einlesen und DB aktualisieren");
        scanBtn.addClickListener(e -> scanSelected());

        Button newFsBtn = new Button(new Icon(VaadinIcon.PLUS));
        newFsBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        newFsBtn.getElement().setAttribute("title", "Neues Dateisystem anlegen");
        newFsBtn.addClickListener(e -> {
            FileSystemDialog[] dialog = new FileSystemDialog[1];
            dialog[0] = new FileSystemDialog(fsService, null, () -> {
                fileSystemTree.deselectAll();
                fileSystemTree.getDataProvider().refreshAll();
                if (dialog[0].created() != null) checkNesting(dialog[0].created());
            });
            dialog[0].open();
        });

        Button editFsBtn = new Button(new Icon(VaadinIcon.EDIT));
        editFsBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        editFsBtn.getElement().setAttribute("title", "Ausgewähltes Dateisystem bearbeiten");
        editFsBtn.addClickListener(e -> {
            if (selectedFileSystem != null && "system".equals(selectedFileSystem.getType())) {
                new FileSystemDialog(fsService, selectedFileSystem, () -> {
                    fileSystemTree.deselectAll();
                    selectedFileSystem = null;
                    selectedNode = null;
                    fileSystemTree.getDataProvider().refreshAll();
                }).open();
            } else {
                Notification.show("Bitte ein Root-Dateisystem auswählen", 2000, Notification.Position.BOTTOM_START);
            }
        });

        Button deleteFsBtn = new Button(new Icon(VaadinIcon.TRASH));
        deleteFsBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_ERROR);
        deleteFsBtn.getElement().setAttribute("title", "Ausgewähltes Dateisystem löschen");
        deleteFsBtn.addClickListener(e -> {
            if (selectedFileSystem != null && FileSystemMergeService.LINK.equals(selectedFileSystem.getType())) {
                removeLink(selectedFileSystem);
            } else if (selectedFileSystem != null && "system".equals(selectedFileSystem.getType())) {
                confirmRemoval(selectedFileSystem);
            } else {
                Notification.show("Bitte ein Root-Dateisystem auswählen", 2000, Notification.Position.BOTTOM_START);
            }
        });

        // Thumbnails + Hashes
        Button thumbnailBtn = new Button(new Icon(VaadinIcon.PICTURE));
        thumbnailBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        thumbnailBtn.getElement().setAttribute("title", "Thumbnails generieren");
        thumbnailBtn.addClickListener(e -> {
            thumbnailBtn.setEnabled(false);
            UI ui = UI.getCurrent();
            Notification.show("Thumbnails werden generiert...", 2000, Notification.Position.TOP_END);
            Thread thread = new Thread(() -> {
                imageService.generateMissingThumbnails((done, total) -> {});
                ui.access(() -> {
                    thumbnailBtn.setEnabled(true);
                    Notification.show("Thumbnails fertig!", 3000, Notification.Position.TOP_END)
                            .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
                });
            });
            thread.start();
        });

        Button hashBtn = new Button(new Icon(VaadinIcon.HASH));
        hashBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        hashBtn.getElement().setAttribute("title", "Hashes berechnen (für Duplikat-Erkennung)");
        hashBtn.addClickListener(e -> {
            hashBtn.setEnabled(false);
            UI ui = UI.getCurrent();
            Notification.show("Hashes werden berechnet...", 2000, Notification.Position.TOP_END);
            Thread thread = new Thread(() -> {
                hashService.computeMissingHashes((done, total) -> {});
                ui.access(() -> {
                    hashBtn.setEnabled(true);
                    treeService.invalidateDuplicateCache();
                    fileSystemTree.getDataProvider().refreshAll();
                    Notification.show("Hashes fertig!", 3000, Notification.Position.TOP_END)
                            .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
                });
            });
            thread.start();
        });

        HorizontalLayout toolbar = new HorizontalLayout(refreshBtn);
        if (canEdit) {
            toolbar.add(scanBtn,
                    new com.vaadin.flow.component.html.Span(" | "),
                    newFsBtn, editFsBtn, deleteFsBtn,
                    new com.vaadin.flow.component.html.Span(" | "),
                    thumbnailBtn, hashBtn);
        }
        toolbar.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        toolbar.setPadding(false);
        return toolbar;
    }

    /** Leiste für Aktionen auf mehreren ausgewählten Knoten (Taggen, Verschieben). */
    private HorizontalLayout createMultiActionBar() {
        multiSelectionLabel.getStyle().set("font-weight", "bold");

        Button tagMultiBtn = new Button("🏷 Taggen", e -> {
            Set<VFSNode> sel = fileSystemTree.getSelectedItems();
            if (sel.isEmpty()) return;
            AppUserInfo user = currentUser.require();
            List<FileNode> nodes = new ArrayList<>();
            for (VFSNode n : sel) {
                if (n instanceof TagNode tn) {
                    nodes.addAll(tagService.getFilesForTag(tn.getTag()));
                } else if (n.getFileNode() != null) {
                    nodes.add(n.getFileNode());
                }
            }
            if (!nodes.isEmpty()) new TagDialog(nodes, tagService, user, () -> {}).open();
        });
        tagMultiBtn.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_SMALL);

        Button moveMultiBtn = new Button("📁 Verschieben", e -> {
            Set<VFSNode> sel = fileSystemTree.getSelectedItems();
            if (sel.isEmpty()) return;
            new TreePickerDialog(treeService, targetDir -> {
                int ok = 0, fail = 0;
                for (VFSNode n : sel) {
                    if (n.getFileNode() == null) continue;
                    try { moveService.move(n.getFileNode(), targetDir); ok++; }
                    catch (Exception ex) { fail++; }
                }
                fileSystemTree.getDataProvider().refreshAll();
                String msg = ok + " verschoben" + (fail > 0 ? ", " + fail + " fehlgeschlagen" : "");
                Notification.show(msg, 3000, Notification.Position.BOTTOM_START)
                        .addThemeVariants(fail > 0 ? NotificationVariant.LUMO_WARNING : NotificationVariant.LUMO_SUCCESS);
            }).open();
        });
        moveMultiBtn.addThemeVariants(ButtonVariant.LUMO_SMALL);
        tagMultiBtn.setVisible(canEdit);
        moveMultiBtn.setVisible(canEdit);

        Button clearMultiBtn = new Button("✕", e -> fileSystemTree.deselectAll());
        clearMultiBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);

        HorizontalLayout multiActionBar = new HorizontalLayout(multiSelectionLabel, tagMultiBtn, moveMultiBtn, clearMultiBtn);
        multiActionBar.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        multiActionBar.getStyle()
                .set("background", "var(--lumo-primary-color-10pct)")
                .set("padding", "6px 12px")
                .set("border-radius", "6px");
        multiActionBar.setVisible(false);
        return multiActionBar;
    }

    private void createContextMenu() {
        GridContextMenu<VFSNode> contextMenu = fileSystemTree.addContextMenu();
        var selectChildrenItem = contextMenu.addItem("Alle Kinder auswählen", event ->
            event.getItem().ifPresent(node -> {
                List<VFSNode> children;
                if (node instanceof TagNode tn) {
                    children = tagService.getFilesForTag(tn.getTag()).stream()
                            .map(fn -> (VFSNode) new VFSNode<>(fn))
                            .collect(java.util.stream.Collectors.toList());
                } else if (node.getFileNode() != null) {
                    children = treeService.getChildren(node);
                } else return;
                children.forEach(child -> fileSystemTree.select(child));
                Notification.show(children.size() + " Einträge ausgewählt",
                        2000, Notification.Position.BOTTOM_START);
            }));

        var deselectChildrenItem = contextMenu.addItem("Alle Kinder abwählen", event ->
            event.getItem().ifPresent(node -> {
                List<VFSNode> children;
                if (node instanceof TagNode tn) {
                    children = tagService.getFilesForTag(tn.getTag()).stream()
                            .map(fn -> (VFSNode) new VFSNode<>(fn))
                            .collect(java.util.stream.Collectors.toList());
                } else if (node.getFileNode() != null) {
                    children = treeService.getChildren(node);
                } else return;
                children.forEach(child -> fileSystemTree.deselect(child));
                Notification.show(children.size() + " Einträge abgewählt",
                        2000, Notification.Position.BOTTOM_START);
            }));

        var scanItem = contextMenu.addItem("Vom Dateisystem scannen", event -> event.getItem().ifPresent(node -> {
            if (node == TAG_ROOT || node instanceof TagNode || node.getFileNode() == null) return;
            if (!(node.getFileNode() instanceof ImageFile)) {
                UI ui = UI.getCurrent();
                String loc = node.getFileNode().getAddress();
                ProcessLogger.ProcessHandle handle = processLogger.start(ui, ProcessType.SCAN, loc);
                Thread thread = new Thread(() -> {
                    try {
                        fsService.scanSync(node.getFileNode());
                        ui.access(() -> {
                            fileSystemTree.getDataProvider().refreshItem(node, true);
                            handle.success("Scan abgeschlossen");
                        });
                    } catch (NoSuchFileException e) {
                        handle.error("Verzeichnis nicht gefunden");
                    } catch (Exception e) {
                        handle.error(e.getMessage());
                    }
                });
                thread.start();
            }
        }));

        var duplicatesItem = contextMenu.addItem("Duplikate anzeigen", event ->
            event.getItem().filter(n -> n != TAG_ROOT && !(n instanceof TagNode) && n.isHasDuplicate())
                 .ifPresent(n -> {
                     if (n.getFileNode().getContentHash() != null) {
                         duplicateDialogs.showDuplicateDialog(n.getFileNode());
                     } else {
                         duplicateDialogs.showDuplicatesForFolder(n.getFileNode().getSystem(), n.getFileNode().getAddress());
                     }
                 }));

        var tagItem = contextMenu.addItem("Tags bearbeiten", event ->
            event.getItem().filter(n -> n != TAG_ROOT && !(n instanceof TagNode) && n.getFileNode() != null)
                 .ifPresent(n -> {
                    AppUserInfo user = currentUser.require();
                    new TagDialog(List.of(n.getFileNode()), tagService, user, () -> {}).open();
                }));

        var moveItem = contextMenu.addItem("Verschieben nach...", event ->
            event.getItem().filter(n -> n != TAG_ROOT && !(n instanceof TagNode) && n.getFileNode() != null)
                 .ifPresent(n -> {
                TreePickerDialog picker = new TreePickerDialog(treeService, targetDir -> {
                    UI ui = UI.getCurrent();
                    ProcessLogger.ProcessHandle handle = processLogger.start(ui, ProcessType.MOVE,
                            n.getFileNode().getAddress() + " → " + targetDir.getAddress());
                    Thread thread = new Thread(() -> {
                        try {
                            moveService.move(n.getFileNode(), targetDir);
                            treeService.invalidateDuplicateCache();
                            ui.access(() -> {
                                fileSystemTree.getDataProvider().refreshAll();
                                handle.success(n.getName() + " verschoben");
                            });
                        } catch (Exception ex) {
                            handle.error(ex.getMessage());
                        }
                    });
                    thread.start();
                });
                picker.open();
            }));

        var autoTagItem = contextMenu.addItem("Automatisch verschlagworten …", event ->
            event.getItem().filter(n -> n != TAG_ROOT && !(n instanceof TagNode) && n.getFileNode() != null)
                 .ifPresent(n -> autoTag(n.getFileNode())));

        var aiItem = contextMenu.addItem("✨ KI-Vorschläge holen …", event ->
            event.getItem().filter(n -> n != TAG_ROOT && !(n instanceof TagNode) && n.getFileNode() != null)
                 .ifPresent(n -> suggest(n.getFileNode())));

        var openLinkItem = contextMenu.addItem("🔗 Ordner öffnen", event ->
            event.getItem().filter(TreeService::isLink).ifPresent(n -> openFolder(n.getFileNode().getAddress())));
        var removeLinkItem = contextMenu.addItem("Verknüpfung entfernen", event ->
            event.getItem().filter(TreeService::isLink).ifPresent(n -> removeLink((FileSystem) n.getFileNode())));
        var mergeItem = contextMenu.addItem("🔗 Einhängen …", event ->
            event.getItem().filter(n -> n.getFileNode() instanceof FileSystem fs && "system".equals(fs.getType()))
                 .ifPresent(n -> checkNesting((FileSystem) n.getFileNode())));

        var lockItem = contextMenu.addItem("🔒 Nie an KI senden", event ->
            event.getItem().filter(n -> n != TAG_ROOT && !(n instanceof TagNode) && n.getFileNode() != null)
                 .ifPresent(n -> toggleLock(n.getFileNode())));
        // Text je nach Zeile: sperren, eigene Sperre aufheben oder gesperrt über einen Ordner darüber
        contextMenu.setDynamicContentHandler(node -> {
            FileNode file = node == null || node == TAG_ROOT || node instanceof TagNode ? null : node.getFileNode();
            AiLock lock = file == null ? null : lockFor(file);
            lockItem.setEnabled(file != null && (lock == null || lock.getAddress().equals(file.getAddress())));
            lockItem.setText(lock == null ? "🔒 Nie an KI senden"
                    : lock.getAddress().equals(file.getAddress()) ? "🔓 KI-Sperre aufheben"
                    : "🔒 Gesperrt über „" + lastSegment(lock.getAddress()) + "“");

            // Verknüpfung: nur öffnen und entfernen, alles andere gilt dem Ordner im äußeren Dateisystem
            boolean link = TreeService.isLink(node);
            openLinkItem.setVisible(link);
            removeLinkItem.setVisible(link && canEdit);
            selectChildrenItem.setVisible(!link);
            deselectChildrenItem.setVisible(!link);
            duplicatesItem.setVisible(!link);
            for (var item : List.of(scanItem, aiItem, lockItem, tagItem, autoTagItem, moveItem)) {
                item.setVisible(canEdit && !link);
            }
            // Dateisystem in einem anderen (oder mit anderen darin): einhängen anbieten
            String mergeText = null;
            if (canEdit && file instanceof FileSystem fs && "system".equals(fs.getType())) {
                FileSystem outer = mergeService.container(fs).orElse(null);
                if (outer != null) {
                    mergeText = "🔗 In „" + outer.getName() + "“ einhängen …";
                } else {
                    List<FileSystem> inner = mergeService.contained(fs);
                    if (!inner.isEmpty()) mergeText = "🔗 " + names(inner) + " hier einhängen …";
                }
            }
            mergeItem.setVisible(mergeText != null);
            if (mergeText != null) mergeItem.setText(mergeText);
            return true;
        });
    }

    /** Tags aus Metadaten und Ordnernamen für einen Ordner samt Unterordnern (oder eine Datei). */
    private void autoTag(FileNode target) {
        if (!(target instanceof ImageFile) && "file".equals(target.getType())) {
            Notification.show("Nur für Ordner, Bilder, Videos und Musik", 3000, Notification.Position.BOTTOM_START);
            return;
        }
        if (autoTagService.isRunning()) {
            Notification.show("Es läuft schon eine automatische Verschlagwortung", 3000, Notification.Position.MIDDLE);
            return;
        }
        String owner = currentUser.require().getUserId().toString();
        new AutoTagDialog(target, isPublic -> {
            UI ui = UI.getCurrent();
            ProcessLogger.ProcessHandle handle = processLogger.start(ui, ProcessType.AUTOTAG, target.getAddress());
            Thread thread = new Thread(() -> {
                try {
                    AutoTagService.Result result = autoTagService.tag(target, owner, isPublic,
                            r -> handle.progress(r.files() + " Dateien angesehen …"));
                    ui.access(() -> {
                        fileSystemTree.getDataProvider().refreshAll();
                        handle.success(result.summary());
                    });
                } catch (Exception e) {
                    handle.error(e.getMessage());
                }
            }, "vfs-autotag");
            thread.setDaemon(true);
            thread.start();
        }).open();
    }

    /** Sperre aus dem Zwischenspeicher (der wird bei jeder Änderung neu geladen). */
    private AiLock lockFor(FileNode node) {
        return aiLocks.stream()
                .filter(l -> l.covers(node.getSystem(), node.getAddress()))
                .min(java.util.Comparator.comparingInt(l -> l.getAddress().length()))
                .orElse(null);
    }

    private static String lastSegment(String address) {
        String a = address.replaceAll("[\\\\/]+$", "");
        int i = Math.max(a.lastIndexOf('/'), a.lastIndexOf('\\'));
        return i < 0 ? a : a.substring(i + 1);
    }

    /** „🔒 Nie an KI senden“ an- oder ausschalten; gilt für alle Benutzer. */
    private void toggleLock(FileNode target) {
        String text;
        if (aiService.unlock(target)) {
            text = "🔓 „" + target.getName() + "“ darf wieder an die KI";
        } else {
            aiService.lock(target, currentUser.require().getUserId().toString());
            text = "🔒 „" + target.getName() + "“" + (target instanceof ImageFile ? "" : " samt Unterordnern")
                    + " geht nie an eine KI";
        }
        aiLocks = aiService.allLocks();
        fileSystemTree.getDataProvider().refreshAll();
        Notification.show(text, 3000, Notification.Position.BOTTOM_START);
    }

    /** KI-Vorschläge für die Bilder in einem Ordner (auch tiefer) oder ein einzelnes Bild. */
    private void suggest(FileNode target) {
        if (target instanceof ImageFile image ? !image.isPicture() : "file".equals(target.getType())) {
            Notification.show("Nur für Ordner und Bilder", 3000, Notification.Position.BOTTOM_START);
            return;
        }
        AiLock lock = lockFor(target);
        if (lock != null) {
            Notification.show("🔒 „" + target.getName() + "“ ist gesperrt: nie an KI senden"
                    + (lock.getAddress().equals(target.getAddress()) ? "" : " (über „" + lastSegment(lock.getAddress()) + "“)"),
                    4000, Notification.Position.MIDDLE);
            return;
        }
        String user = currentUser.require().getUserId().toString();
        String what = target instanceof ImageFile ? "„" + target.getName() + "“" : "„" + target.getName() + "“ und Unterordnern";
        AiRuns.start(aiService, processLogger, user, what, target.getAddress(), again -> aiService.candidates(target, user, again), () -> {});
    }

    private void scanSelected() {
        if (TreeService.isLink(selectedNode)) {
            openFolder(selectedNode.getFileNode().getAddress());
            return;
        }
        FileNode target = selectedNode != null ? selectedNode.getFileNode() : null;
        if (target != null && !target.getType().equals("file") && !(target instanceof ImageFile)) {
            UI ui = UI.getCurrent();
            ProcessLogger.ProcessHandle handle = processLogger.start(ui, ProcessType.SCAN, target.getAddress());
            Thread thread = new Thread(() -> {
                try {
                    fsService.scanSync(target);
                    // Ordner und Vorfahren neu berechnen: Galerie-Knopf, wenn jetzt Bilder da sind
                    List<VFSNode> fresh = treeService.withAncestors(new VFSNode<>(target));
                    ui.access(() -> {
                        redraw(fresh, true);
                        handle.success("Scan abgeschlossen");
                    });
                } catch (NoSuchFileException e) {
                    handle.error("Verzeichnis nicht gefunden");
                } catch (Exception e) {
                    handle.error(e.getMessage());
                }
            });
            thread.start();
        } else {
            Notification.show("Bitte ein Verzeichnis auswählen", 2000, Notification.Position.BOTTOM_START);
        }
    }

    /**
     * Zeilen mit frisch berechneten Knoten neu zeichnen (gleiche Id, also dieselben
     * Zeilen); beim ersten auf Wunsch auch die Kinder neu laden.
     */
    private void redraw(List<VFSNode> nodes, boolean withChildrenOfFirst) {
        for (int i = 0; i < nodes.size(); i++) {
            VFSNode node = nodes.get(i);
            fileSystemTree.getDataProvider().refreshItem(node, i == 0 && withChildrenOfFirst);
            if (selectedNode != null && selectedNode.equals(node)) {
                selectedNode = node;
            }
        }
    }

    @Override
    public void refreshAll() {
        UI ui = UI.getCurrent();
        ProcessLogger.ProcessHandle handle = processLogger.start(ui, ProcessType.REFRESH, "Alle Dateisysteme");
        treeService.invalidateDuplicateCache();
        fileSystemTree.getDataProvider().refreshAll();
        handle.success("Tree aktualisiert");
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        event.getLocation().getQueryParameters().getSingleParameter(OPEN_PARAM)
                .filter(path -> !path.isBlank())
                .ifPresent(path -> {
                    if (isAttached()) {
                        openFolder(path);
                    } else {
                        pendingOpen = path; // onAttach öffnet ihn
                    }
                });
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        restoreExpansion();
        if (pendingOpen != null) {
            String path = pendingOpen;
            pendingOpen = null;
            openFolder(path);
        }
    }

    /**
     * „In VFS öffnen“: Ordner im Hintergrund zuordnen (scannt fehlende Ebenen),
     * dann den Baum bis dorthin aufklappen und den Ordner markieren.
     */
    private void openFolder(String path) {
        UI ui = UI.getCurrent();
        // ?open= aus der Adresszeile nehmen, sonst öffnet jedes Neuladen den Ordner erneut
        ui.getPage().getHistory().replaceState(null, "");
        ProcessLogger.ProcessHandle handle = processLogger.start(ui, ProcessType.OPEN, path);
        Thread thread = new Thread(() -> {
            FolderOpenService.Result result;
            try {
                result = folderOpenService.locate(path);
                if (result instanceof FolderOpenService.Found found) {
                    // Inhalt jetzt im Hintergrund scannen: sonst scannt expand() in
                    // showOpenResult unter der Session-Sperre, und die Seite (auch der
                    // gerade geschlossene Dialog) hängt, bis ein großer Ordner fertig ist.
                    treeService.getChildren(new VFSNode<>(found.target()));
                }
            } catch (RuntimeException e) {
                handle.error(e.getMessage());
                return;
            }
            try {
                ui.access(() -> showOpenResult(result, handle));
            } catch (UIDetachedException e) {
                // Browser-Tab schon zu
            }
        }, "vfs-open-folder");
        thread.setDaemon(true);
        thread.start();
    }

    private void showOpenResult(FolderOpenService.Result result, ProcessLogger.ProcessHandle handle) {
        switch (result) {
            case FolderOpenService.Found found -> {
                found.addresses().forEach(TreeStateService::expand);
                VFSNode target = new VFSNode<>(found.target());
                fileSystemTree.scrollToItem(target); // klappt dabei die Vorfahren auf
                fileSystemTree.expand(target);       // Inhalt des Ordners zeigen
                fileSystemTree.deselectAll();
                fileSystemTree.select(target);
                handle.success(found.target().getAddress());
            }
            case FolderOpenService.NotInVfs notInVfs -> {
                handle.success("gehört noch zu keinem Dateisystem");
                offerNewFileSystem(notInVfs.folder());
            }
            case FolderOpenService.NotFound notFound ->
                handle.error("Ordner nicht gefunden: " + notFound.path());
        }
    }

    /** Ordner außerhalb aller Dateisysteme: als neues Dateisystem aufnehmen (nur angemeldet). */
    private void offerNewFileSystem(java.nio.file.Path folder) {
        if (!canEdit) {
            Notification n = Notification.show(folder + " gehört zu keinem Dateisystem in VFS. "
                    + "Zum Aufnehmen bitte anmelden und den Ordner erneut öffnen.",
                    8000, Notification.Position.TOP_END);
            n.addThemeVariants(NotificationVariant.LUMO_CONTRAST);
            return;
        }
        Dialog dialog = new Dialog();
        dialog.setHeaderTitle("Ordner in VFS aufnehmen?");
        Span text = new Span(folder + " gehört zu keinem Dateisystem in VFS. "
                + "Als neues Dateisystem aufnehmen?");
        text.getStyle().set("max-width", "420px").set("display", "block");
        Button add = new Button("Aufnehmen", e -> {
            dialog.close();
            FileSystem added = folderOpenService.addFileSystem(folder);
            fileSystemTree.getDataProvider().refreshAll(); // neue Wurzel anzeigen
            openFolder(folder.toString());
            checkNesting(added); // enthält es schon aufgenommene Ordner?
        });
        add.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        add.setDisableOnClick(true); // ein zweiter Klick würde den Ordner noch mal aufnehmen
        Button cancel = new Button("Abbrechen", e -> dialog.close());
        cancel.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        HorizontalLayout buttons = new HorizontalLayout(cancel, add);
        buttons.setJustifyContentMode(JustifyContentMode.END);
        buttons.setWidthFull();
        VerticalLayout layout = new VerticalLayout(text, buttons);
        layout.setPadding(false);
        dialog.add(layout);
        dialog.open();
    }

    /**
     * Liegt das Dateisystem in einem anderen (oder liegen andere darin), steht derselbe
     * Ordner zweimal in VFS. Dann anbieten, es einzuhängen: zusammenführen und als
     * Verknüpfung stehen lassen.
     */
    private void checkNesting(FileSystem fs) {
        if (!canEdit) return;
        FileSystem outer = mergeService.container(fs).orElse(null);
        if (outer != null) {
            confirmMerge(List.of(fs), outer, "„" + fs.getName() + "“ liegt in „" + outer.getName()
                    + "“ und steht deshalb zweimal in VFS.");
            return;
        }
        List<FileSystem> inner = mergeService.contained(fs);
        if (!inner.isEmpty()) {
            confirmMerge(inner, fs, "„" + fs.getName() + "“ enthält " + (inner.size() == 1 ? "das Dateisystem " : "die Dateisysteme ")
                    + names(inner) + "; " + (inner.size() == 1 ? "es steht" : "sie stehen") + " deshalb zweimal in VFS.");
        }
    }

    private static String names(List<FileSystem> systems) {
        return String.join(", ", systems.stream().map(s -> "„" + s.getName() + "“").toList());
    }

    /** Erst im Hintergrund zählen, was zusammengeführt wird, dann nachfragen. */
    private void confirmMerge(List<FileSystem> inner, FileSystem outer, String why) {
        UI ui = UI.getCurrent();
        Thread thread = new Thread(() -> {
            long entries = 0, tagLinks = 0, votes = 0;
            try {
                for (FileSystem fs : inner) {
                    FileSystemRemovalService.Summary s = removalService.preview(fs);
                    entries += s.entries();
                    tagLinks += s.tagLinks();
                    votes += s.votes();
                }
            } catch (RuntimeException e) {
                access(ui, () -> Notification.show("Zählen fehlgeschlagen: " + e.getMessage(), 5000,
                        Notification.Position.TOP_END).addThemeVariants(NotificationVariant.LUMO_ERROR));
                return;
            }
            String counts = mergeCounts(entries, tagLinks, votes);
            access(ui, () -> openMergeDialog(inner, outer, why, counts));
        }, "vfs-merge-preview");
        thread.setDaemon(true);
        thread.start();
    }

    static String mergeCounts(long entries, long tagLinks, long votes) {
        if (entries == 0) {
            return "Darunter ist noch nichts gescannt.";
        }
        StringBuilder text = new StringBuilder(String.format(java.util.Locale.GERMANY, "%,d", entries))
                .append(entries == 1 ? " Ordner bzw. Datei" : " Ordner und Dateien");
        if (tagLinks > 0) {
            text.append(", ").append(tagLinks).append(tagLinks == 1 ? " Tag-Zuordnung" : " Tag-Zuordnungen");
        }
        if (votes > 0) {
            text.append(", ").append(votes).append(votes == 1 ? " Bewertung" : " Bewertungen");
        }
        return text.append(entries == 1 && tagLinks == 0 && votes == 0 ? " kommt mit." : " kommen mit.").toString();
    }

    private void openMergeDialog(List<FileSystem> inner, FileSystem outer, String why, String counts) {
        Dialog dialog = new Dialog();
        dialog.setHeaderTitle(inner.size() == 1 ? "„" + inner.get(0).getName() + "“ in „" + outer.getName() + "“ einhängen?"
                : names(inner) + " in „" + outer.getName() + "“ einhängen?");
        Span how = new Span("VFS führt die Einträge mit denen in „" + outer.getName() + "“ zusammen: Tags, Bewertungen, "
                + "KI-Vorschläge, Gesichtsprüfung und KI-Sperren gehen mit, die doppelten Einträge fallen weg. "
                + names(inner) + (inner.size() == 1 ? " bleibt" : " bleiben")
                + " als Verknüpfung 🔗 oben im Baum und " + (inner.size() == 1 ? "öffnet" : "öffnen")
                + " den Ordner in „" + outer.getName() + "“.");
        Span disk = new Span("Die Dateien auf der Platte bleiben unberührt.");
        VerticalLayout text = new VerticalLayout(new Span(why), new Span(counts), how, disk);
        text.setPadding(false);
        text.setSpacing(true);
        text.getStyle().set("max-width", "480px");

        Button merge = new Button("Einhängen", e -> {
            dialog.close();
            merge(inner, outer);
        });
        merge.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        merge.setDisableOnClick(true);
        Button later = new Button("Später", e -> dialog.close());
        later.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        HorizontalLayout buttons = new HorizontalLayout(later, merge);
        buttons.setJustifyContentMode(JustifyContentMode.END);
        buttons.setWidthFull();
        VerticalLayout layout = new VerticalLayout(text, buttons);
        layout.setPadding(false);
        dialog.add(layout);
        dialog.open();
    }

    private void merge(List<FileSystem> inner, FileSystem outer) {
        UI ui = UI.getCurrent();
        ProcessLogger.ProcessHandle handle = processLogger.start(ui, ProcessType.MERGE,
                names(inner) + " → „" + outer.getName() + "“");
        Thread thread = new Thread(() -> {
            List<String> summaries = new ArrayList<>();
            try {
                for (FileSystem fs : inner) {
                    summaries.add(mergeService.merge(fs, outer,
                            n -> handle.progress(fs.getName() + ": " + n + " Einträge übernommen …")).summary());
                }
            } catch (RuntimeException e) {
                handle.error(e.getMessage());
                return;
            }
            access(ui, () -> {
                aiLocks = aiService.allLocks();
                treeService.invalidateDuplicateCache();
                fileSystemTree.deselectAll();
                selectedFileSystem = null;
                selectedNode = null;
                fileSystemTree.getDataProvider().refreshAll();
                handle.success(String.join(" ", summaries));
                // gleich dorthin, wo der Ordner jetzt steht
                openFolder(inner.size() == 1 ? inner.get(0).getAddress() : outer.getAddress());
            });
        }, "vfs-merge");
        thread.setDaemon(true);
        thread.start();
    }

    /** Verknüpfung oben im Baum entfernen; der Ordner im äußeren Dateisystem bleibt. */
    private void removeLink(FileSystem link) {
        fsService.delete(link);
        fileSystemTree.deselectAll();
        selectedFileSystem = null;
        selectedNode = null;
        fileSystemTree.getDataProvider().refreshAll();
        Notification.show("Verknüpfung „" + link.getName() + "“ entfernt", 3000, Notification.Position.BOTTOM_START);
    }

    /**
     * Dateisystem samt virtuellem Zwilling entfernen: erst im Hintergrund zählen,
     * was wegfällt, dann nachfragen, dann im Hintergrund löschen. Beides kann bei
     * großen Dateisystemen dauern und soll die Seite nicht sperren.
     */
    private void confirmRemoval(FileSystem fs) {
        UI ui = UI.getCurrent();
        Thread thread = new Thread(() -> {
            FileSystemRemovalService.Summary summary;
            try {
                summary = removalService.preview(fs);
            } catch (RuntimeException e) {
                access(ui, () -> Notification.show("Zählen fehlgeschlagen: " + e.getMessage(), 5000,
                        Notification.Position.TOP_END).addThemeVariants(NotificationVariant.LUMO_ERROR));
                return;
            }
            access(ui, () -> openRemovalDialog(fs, summary));
        }, "vfs-remove-preview");
        thread.setDaemon(true);
        thread.start();
    }

    private void openRemovalDialog(FileSystem fs, FileSystemRemovalService.Summary summary) {
        Dialog dialog = new Dialog();
        dialog.setHeaderTitle("Dateisystem „" + fs.getName() + "“ aus VFS entfernen?");
        Span what = new Span(fs.getAddress());
        what.getStyle().set("font-family", "monospace");
        Span details = new Span(removalText(summary));
        Span disk = new Span("Die Dateien auf der Platte bleiben unberührt, die Tags selbst auch.");
        VerticalLayout text = new VerticalLayout(what, details, disk);
        text.setPadding(false);
        text.setSpacing(true);
        text.getStyle().set("max-width", "480px");

        Button remove = new Button("Entfernen", e -> {
            dialog.close();
            remove(fs);
        });
        remove.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_ERROR);
        remove.setDisableOnClick(true);
        Button cancel = new Button("Abbrechen", e -> dialog.close());
        cancel.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        HorizontalLayout buttons = new HorizontalLayout(cancel, remove);
        buttons.setJustifyContentMode(JustifyContentMode.END);
        buttons.setWidthFull();
        VerticalLayout layout = new VerticalLayout(text, buttons);
        layout.setPadding(false);
        dialog.add(layout);
        dialog.open();
        cancel.focus(); // Enter bricht ab, löscht nicht
    }

    static String removalText(FileSystemRemovalService.Summary s) {
        if (s.entries() == 0) {
            return "Darunter ist noch nichts gescannt, es wird nur der Eintrag des Dateisystems entfernt.";
        }
        StringBuilder text = new StringBuilder("Mit entfernt werden ")
                .append(String.format(java.util.Locale.GERMANY, "%,d", s.entries()))
                .append(s.entries() == 1 ? " Ordner bzw. Datei" : " Ordner und Dateien");
        if (s.images() > 0) {
            text.append(", davon ").append(String.format(java.util.Locale.GERMANY, "%,d", s.images()))
                    .append(s.images() == 1 ? " Bild" : " Bilder").append(" mit Vorschau");
        }
        if (s.tagLinks() > 0) {
            text.append(", ").append(s.tagLinks()).append(s.tagLinks() == 1 ? " Tag-Zuordnung" : " Tag-Zuordnungen");
        }
        if (s.votes() > 0) {
            text.append(", ").append(s.votes()).append(s.votes() == 1 ? " Bewertung" : " Bewertungen");
        }
        return text.append(".").toString();
    }

    private void remove(FileSystem fs) {
        UI ui = UI.getCurrent();
        ProcessLogger.ProcessHandle handle = processLogger.start(ui, ProcessType.REMOVE, fs.getName());
        Thread thread = new Thread(() -> {
            try {
                removalService.remove(fs);
            } catch (RuntimeException e) {
                handle.error(e.getMessage());
                return;
            }
            access(ui, () -> {
                fileSystemTree.deselectAll();
                selectedFileSystem = null;
                selectedNode = null;
                fileSystemTree.getDataProvider().refreshAll();
                handle.success(fs.getAddress());
            });
        }, "vfs-remove");
        thread.setDaemon(true);
        thread.start();
    }

    private static void access(UI ui, com.vaadin.flow.server.Command command) {
        try {
            ui.access(command);
        } catch (UIDetachedException e) {
            // Browser-Tab schon zu
        }
    }

    /** Aufklapp-Zustand aus der Session ({@link TreeStateService}) auf den Baum übertragen. */
    private void restoreExpansion() {
        Set<String> expanded = TreeStateService.getExpandedAddresses();
        if (expanded.isEmpty()) return;

        List<VFSNode> roots = new ArrayList<>(treeService.getRoots());
        roots.add(TAG_ROOT);

        for (VFSNode root : roots) {
            String addr = root == TAG_ROOT ? "__TAG_ROOT__"
                    : root.getFileNode() != null ? root.getFileNode().getAddress() : null;
            if (addr != null && expanded.contains(addr)) {
                fileSystemTree.expand(root);
                expandChildrenRecursive(root, expanded);
            }
        }
    }

    private void expandChildrenRecursive(VFSNode parent, Set<String> expanded) {
        List<VFSNode> children;

        if (parent == TAG_ROOT) {
            // Kinder von TAG_ROOT sind TagNodes
            children = tagService.getRootTags(currentUser.get().orElse(null)).stream()
                    .map(t -> (VFSNode) new TagNode(t))
                    .collect(java.util.stream.Collectors.toList());
        } else if (parent instanceof TagNode tn) {
            // Kinder eines TagNode: Sub-Tags
            children = tagService.getChildren(tn.getTag(), currentUser.get().orElse(null)).stream()
                    .map(t -> (VFSNode) new TagNode(t))
                    .collect(java.util.stream.Collectors.toList());
        } else if (parent.getFileNode() != null) {
            // Normale Verzeichnis-Kinder
            try {
                children = treeService.getChildren(parent);
            } catch (Exception e) {
                return;
            }
        } else {
            return;
        }

        for (VFSNode child : children) {
            String addr;
            if (child instanceof TagNode tn) {
                addr = "__TAG__" + tn.getTag().getId();
            } else if (child.getFileNode() != null) {
                addr = child.getFileNode().getAddress();
            } else {
                continue;
            }
            if (expanded.contains(addr)) {
                fileSystemTree.expand(child);
                expandChildrenRecursive(child, expanded);
            }
        }
    }
}
