package consulting.segieth.vfs.ui.view;

import java.util.List;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.treegrid.TreeGrid;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.service.TagService;
import consulting.segieth.vfs.service.TreeService;
import consulting.segieth.vfs.service.VFSNode;
import de.witchcafe.auth.AppUserInfo;
import de.witchcafe.auth.CurrentUser;

/**
 * Aktionsspalte im FileSystem-Tree: Gallery, Triage, Duplikate und Tag-Verwaltung
 * je nach Knotentyp. Ohne Anmeldung nur lesende Aktionen.
 */
class TreeNodeActions {

    private static final VFSNode TAG_ROOT = FileSystemTreeDataProvider.TAG_ROOT;

    private final TagService tagService;
    private final CurrentUser currentUser;
    private final boolean canEdit;
    private final TreeGrid<VFSNode> fileSystemTree;
    private final DuplicateDialogs duplicateDialogs;
    /** Öffnet den Ordner, auf den eine Verknüpfung zeigt. */
    private final java.util.function.Consumer<FileNode> openLink;

    TreeNodeActions(TagService tagService, CurrentUser currentUser, boolean canEdit,
                    TreeGrid<VFSNode> fileSystemTree, DuplicateDialogs duplicateDialogs,
                    java.util.function.Consumer<FileNode> openLink) {
        this.openLink = openLink;
        this.tagService = tagService;
        this.currentUser = currentUser;
        this.canEdit = canEdit;
        this.fileSystemTree = fileSystemTree;
        this.duplicateDialogs = duplicateDialogs;
    }

    HorizontalLayout create(VFSNode node) {
        HorizontalLayout actions = new HorizontalLayout();
        actions.setPadding(false);
        actions.setSpacing(false);

        if (node == TAG_ROOT) return actions;

        // Tag-Manager Aktionen für TagNode
        if (node instanceof TagNode tn) {
            // Gallery für getaggte Bilder
            Button galleryBtn = new Button(VaadinIcon.PICTURE.create());
            galleryBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            galleryBtn.getElement().setAttribute("title", "Gallery für diesen Tag");
            galleryBtn.addClickListener(e ->
                e.getSource().getUI().ifPresent(ui ->
                    ui.navigate("gallery", com.vaadin.flow.router.QueryParameters.of(
                            "tag", String.valueOf(tn.getTag().getId())))));
            actions.add(galleryBtn);

            // Triage für getaggte Bilder
            Button triageBtn = new Button(VaadinIcon.FLAG.create());
            triageBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            triageBtn.getElement().setAttribute("title", "Triage für diesen Tag");
            triageBtn.addClickListener(e ->
                e.getSource().getUI().ifPresent(ui ->
                    ui.navigate("triage", com.vaadin.flow.router.QueryParameters.of(
                            "tag", String.valueOf(tn.getTag().getId())))));
            if (canEdit) actions.add(triageBtn);

            // Duplikate unter diesem Tag
            Button dupBtn = new Button(VaadinIcon.COPY.create());
            dupBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            dupBtn.getElement().setAttribute("title", "Duplikate unter diesem Tag");
            dupBtn.addClickListener(e -> duplicateDialogs.showDuplicatesForTag(tn));
            actions.add(dupBtn);
            if (!canEdit) return actions;

            Button newSubTagBtn = new Button(VaadinIcon.PLUS.create());
            newSubTagBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            newSubTagBtn.getElement().setAttribute("title", "Unter-Tag erstellen");
            newSubTagBtn.addClickListener(e -> {
                AppUserInfo user = currentUser.require();
                com.vaadin.flow.component.textfield.TextField nameField =
                        new com.vaadin.flow.component.textfield.TextField("Name des neuen Tags");
                com.vaadin.flow.component.checkbox.Checkbox publicCb =
                        new com.vaadin.flow.component.checkbox.Checkbox("Öffentlich");
                Dialog d = new Dialog();
                Button ok = new Button("Erstellen", ev -> {
                    tagService.createTag(nameField.getValue().trim(), tn.getTag(), user, publicCb.getValue());
                    d.close();
                    fileSystemTree.getDataProvider().refreshItem(node, true);
                });
                ok.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
                d.add(new VerticalLayout(nameField, publicCb, ok));
                d.open();
            });
            actions.add(newSubTagBtn);

            // Öffentlich/Privat Toggle
            boolean isPublic = tn.getTag().isPublic();
            Button visibilityBtn = new Button(isPublic ? VaadinIcon.GLOBE.create() : VaadinIcon.LOCK.create());
            visibilityBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            visibilityBtn.getElement().setAttribute("title", isPublic ? "Auf privat setzen" : "Veröffentlichen");
            visibilityBtn.addClickListener(e -> {
                tagService.setPublic(tn.getTag(), !tn.getTag().isPublic());
                fileSystemTree.getDataProvider().refreshAll();
            });
            actions.add(visibilityBtn);

            Button deleteTagBtn = new Button(VaadinIcon.TRASH.create());
            deleteTagBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_SMALL);
            deleteTagBtn.getElement().setAttribute("title", "Tag löschen");
            deleteTagBtn.addClickListener(e -> {
                tagService.deleteTag(tn.getTag());
                fileSystemTree.getDataProvider().refreshAll();
            });
            actions.add(deleteTagBtn);
            return actions;
        }

        if (node.getFileNode() == null) return actions;

        String type = node.getFileNode().getType();
        if (TreeService.isLink(node)) {
            Button open = new Button(VaadinIcon.ARROW_FORWARD.create());
            open.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            open.getElement().setAttribute("title", "Ordner öffnen");
            open.addClickListener(e -> openLink.accept(node.getFileNode()));
            actions.add(open);
            return actions;
        }
        boolean isDir = type.equals("directory") || type.equals("system");

        if (node.isHasImages() && isDir) {
            Button galleryBtn = new Button(VaadinIcon.PICTURE.create());
            galleryBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            galleryBtn.getElement().setAttribute("title", "Gallery für diesen Ordner");
            galleryBtn.addClickListener(e ->
                GalleryView.openForFolder(e.getSource().getUI().orElseThrow(), node.getFileNode().getAddress()));
            actions.add(galleryBtn);

            Button triageBtn = new Button(VaadinIcon.FLAG.create());
            triageBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            triageBtn.getElement().setAttribute("title", "Triage für diesen Ordner");
            triageBtn.addClickListener(e ->
                TriageView.openForFolder(e.getSource().getUI().orElseThrow(), node.getFileNode().getAddress()));
            if (canEdit) actions.add(triageBtn);
        }

        if (canEdit && !type.equals("system")) {
            Button tagBtn = new Button(VaadinIcon.TAG.create());
            tagBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            tagBtn.getElement().setAttribute("title", "Tags bearbeiten");
            tagBtn.addClickListener(e -> {
                AppUserInfo user = currentUser.require();
                new TagDialog(List.of(node.getFileNode()), tagService, user, () -> {}).open();
            });
            actions.add(tagBtn);
        }

        return actions;
    }
}
