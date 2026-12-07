package consulting.segieth.vfs.ui.view;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.service.VFSNode;

/** VFSNode-Subtyp für einen Tag im FileSystem-Tree */
class TagNode extends VFSNode<FileNode> {
    private final Tag tag;
    TagNode(Tag tag) {
        super(null);
        this.tag = tag;
    }
    public Tag getTag() { return tag; }
    @Override public String getName() { return (tag.isPublic() ? "🌐 " : "🔒 ") + tag.getName(); }
    @Override public String getInfo() { return tag.getFullPath(); }
    @Override public FileNode getFileNode() { return null; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TagNode other)) return false;
        return tag.getId() != null && tag.getId().equals(other.tag.getId());
    }

    @Override
    public int hashCode() {
        return tag.getId() != null ? tag.getId().hashCode() : System.identityHashCode(this);
    }
}
