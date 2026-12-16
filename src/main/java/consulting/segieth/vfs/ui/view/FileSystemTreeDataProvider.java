package consulting.segieth.vfs.ui.view;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import com.vaadin.flow.data.provider.hierarchy.AbstractBackEndHierarchicalDataProvider;
import com.vaadin.flow.data.provider.hierarchy.HierarchicalQuery;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.service.ImageNode;
import consulting.segieth.vfs.service.TagService;
import consulting.segieth.vfs.service.TreeService;
import consulting.segieth.vfs.service.VFSNode;
import de.witchcafe.auth.AppUserInfo;
import de.witchcafe.auth.CurrentUser;

/**
 * Daten für den FileSystem-Tree: oben die Dateisysteme (aus der DB, Kinder lazy),
 * dazu der virtuelle Knoten {@link #TAG_ROOT} mit Tags und getaggten Dateien.
 * Ohne Anmeldung nur öffentliche Tags.
 */
class FileSystemTreeDataProvider extends AbstractBackEndHierarchicalDataProvider<VFSNode, Void> {

    // Virtueller Tag-Root — einmalig erzeugt als Sentinel-Node
    static final VFSNode TAG_ROOT = new VFSNode(null) {
        @Override public String getName() { return "\uD83C\uDFF7 Tags"; }
        @Override public String getInfo() { return ""; }
        @Override public FileNode getFileNode() { return null; }
        @Override public boolean equals(Object o) { return this == o; }
        @Override public int hashCode() { return System.identityHashCode(this); }
    };

    private final TreeService treeService;
    private final TagService tagService;
    private final CurrentUser currentUser;
    /** Bekommt einen Ordner, unter dem das Aufklappen (Scan) erstmals Bilder gefunden hat. */
    private final Consumer<VFSNode> imagesFound;

    FileSystemTreeDataProvider(TreeService treeService, TagService tagService, CurrentUser currentUser) {
        this(treeService, tagService, currentUser, node -> { });
    }

    FileSystemTreeDataProvider(TreeService treeService, TagService tagService, CurrentUser currentUser,
            Consumer<VFSNode> imagesFound) {
        this.treeService = treeService;
        this.tagService = tagService;
        this.currentUser = currentUser;
        this.imagesFound = imagesFound;
    }

        @Override
        public int getChildCount(HierarchicalQuery<VFSNode, Void> query) {
            VFSNode parent = query.getParentOptional().orElse(null);
            if (parent == null) return treeService.getRoots().size() + 1; // +1 für TAG_ROOT
            if (parent == TAG_ROOT) return tagService.getRootTags(currentUser.get().orElse(null)).size();
            if (parent instanceof TagNode tn) return tagService.getChildren(tn.getTag(), currentUser.get().orElse(null)).size() + tagService.getFilesForTag(tn.getTag()).size();
            return (int) treeService.getChildren(parent).stream()
                    .skip(query.getOffset()).limit(query.getLimit()).count();
        }

        /** Elternknoten, z.B. für {@code scrollToItem} beim Öffnen eines Ordners aus dem Explorer. */
        @Override
        public VFSNode getParent(VFSNode node) {
            if (node == TAG_ROOT) return null;
            if (node instanceof TagNode tn) {
                return tn.getTag().getParent() != null ? new TagNode(tn.getTag().getParent()) : TAG_ROOT;
            }
            return treeService.getParent(node);
        }

        /** Position unter den Geschwistern, für {@code scrollToItem}; -1 wenn nicht (mehr) vorhanden. */
        @Override
        public int getItemIndex(VFSNode item, HierarchicalQuery<VFSNode, Void> query) {
            List<VFSNode> siblings = fetchChildrenFromBackEnd(
                    new HierarchicalQuery<>(null, query.getParentOptional().orElse(null))).toList();
            return siblings.indexOf(item);
        }

        @Override
        public boolean hasChildren(VFSNode node) {
            if (node == TAG_ROOT) return true;
            if (node instanceof TagNode tn) {
                return tagService.hasChildren(tn.getTag(), currentUser.get().orElse(null));
            }
            if (node.getFileNode() == null) return false;
            return treeService.hasChildren(node);
        }

        @Override
        protected Stream<VFSNode> fetchChildrenFromBackEnd(HierarchicalQuery<VFSNode, Void> query) {
            VFSNode parent = query.getParentOptional().orElse(null);

            if (parent == null) {
                // Root: FileSystems + TAG_ROOT
                List<VFSNode> roots = new ArrayList<>(treeService.getRoots());
                roots.add(TAG_ROOT);
                return roots.stream().skip(query.getOffset()).limit(query.getLimit());
            }

            if (parent == TAG_ROOT) {
                // Kinder von TAG_ROOT: Root-Tags als TagNode (ohne Anmeldung nur öffentliche)
                AppUserInfo user = currentUser.get().orElse(null);
                return tagService.getRootTags(user).stream()
                        .map(t -> (VFSNode) new TagNode(t))
                        .skip(query.getOffset()).limit(query.getLimit());
            }

            if (parent instanceof TagNode tn) {
                // Kinder eines Tags: Sub-Tags + getaggte Dateien
                AppUserInfo user = currentUser.get().orElse(null);
                List<VFSNode> children = new ArrayList<>();
                tagService.getChildren(tn.getTag(), user).stream()
                        .map(t -> (VFSNode) new TagNode(t)).forEach(children::add);
                tagService.getFilesForTag(tn.getTag()).stream()
                        .map(fn -> (VFSNode) new VFSNode<>(fn)).forEach(children::add);
                return children.stream().skip(query.getOffset()).limit(query.getLimit());
            }

            List<VFSNode> children = treeService.getChildren(parent); // scannt beim ersten Aufklappen
            if (!parent.isHasImages() && children.stream()
                    .anyMatch(child -> child instanceof ImageNode || child.isHasImages())) {
                // Die Zeile des Ordners wurde vor dem Scan ohne Galerie-Knopf gezeichnet
                parent.setHasImages(true);
                imagesFound.accept(parent);
            }
            return children.stream()
                    .skip(query.getOffset()).limit(query.getLimit());
        }
}
