package consulting.segieth.vfs.service;

import java.nio.file.NoSuchFileException;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.domain.FileSystemRepository;
import consulting.segieth.vfs.domain.ImageFile;

@Service
public class TreeService {

    private final FileNodeRepository fileNodeRepository;
    private final FileSystemRepository fileSystemRepository;
    private final FileSystemService fileSystemService;
    private final DuplicateService duplicateService;
    private final ImageService imageService;

    // Cache der Hashes die Duplikate haben — wird beim ersten Zugriff geladen
    private Set<String> duplicateHashes = null;

    public TreeService(FileNodeRepository fileNodeRepository,
                       FileSystemRepository fileSystemRepository,
                       FileSystemService fileSystemService,
                       DuplicateService duplicateService,
                       ImageService imageService) {
        this.fileNodeRepository = fileNodeRepository;
        this.fileSystemRepository = fileSystemRepository;
        this.fileSystemService = fileSystemService;
        this.duplicateService = duplicateService;
        this.imageService = imageService;
    }

    /** Cache invalidieren — nach moveToTrash aufrufen */
    public void invalidateDuplicateCache() {
        duplicateHashes = null;
    }

    private Set<String> getDuplicateHashes() {
        if (duplicateHashes == null) {
            duplicateHashes = duplicateService.findDuplicateGroups().keySet();
        }
        return duplicateHashes;
    }

    /** Root-Knoten: alle registrierten FileSystems */
    public List<VFSNode> getRoots() {
        List<FileSystem> roots = new ArrayList<>(fileSystemRepository.findAllByType("system"));
        roots.addAll(fileSystemRepository.findAllByType(FileSystemMergeService.LINK));
        return roots.stream()
                .map(this::toNode)
                .collect(Collectors.toList());
    }

    /** Verknüpfung oben im Baum (eingehängtes Dateisystem): keine eigenen Kinder. */
    public static boolean isLink(VFSNode node) {
        return node != null && node.getFileNode() != null
                && FileSystemMergeService.LINK.equals(node.getFileNode().getType());
    }

    /** Direkte Kinder eines Knotens aus der DB, ggf. on-demand scannen */
    public List<VFSNode> getChildren(VFSNode parent) {
        FileNode node = parent.getFileNode();
        if (isLink(parent)) return List.of();
        String address = normalizeAddress(node.getAddress());

        int count = fileNodeRepository.countDirectChildren(node.getSystem(), address);

        // Noch nicht gescannt — on-demand scannen (synchron, da wir das Ergebnis sofort brauchen)
        if (count == 0 && !node.getType().equals("file") && !(node instanceof ImageFile)) {
            try {
                fileSystemService.scanSync(node);
            } catch (NoSuchFileException e) {
                System.err.println("Verzeichnis nicht gefunden: " + node.getAddress());
            }
        }

        List<FileNode> children = fileNodeRepository.findDirectChildren(node.getSystem(), address);
        return children.stream()
                .sorted(java.util.Comparator
                        .comparing((FileNode n) -> n.getType().equals("directory") ? 0 : 1)
                        .thenComparing(n -> n.getName().toLowerCase()))
                .map(this::toNode)
                .collect(Collectors.toList());
    }

    /** Elternknoten im Dateibaum; {@code null} für Dateisysteme (Wurzeln). */
    public VFSNode getParent(VFSNode child) {
        FileNode node = child.getFileNode();
        if (node == null || "system".equals(node.getType()) || FileSystemMergeService.LINK.equals(node.getType())) {
            return null;
        }
        java.nio.file.Path parent = java.nio.file.Paths.get(node.getAddress()).getParent();
        if (parent == null) {
            return null;
        }
        FileNode parentNode = fileNodeRepository.findBySystemAndAddress(node.getSystem(), parent.toString());
        return parentNode == null ? null : toNode(parentNode);
    }

    /**
     * Knoten und alle Vorfahren bis zum Dateisystem, frisch aus der DB berechnet
     * (Galerie-, Duplikat-Markierung). Nach einem Scan, damit der Baum diese
     * Zeilen neu zeichnen kann.
     */
    public List<VFSNode> withAncestors(VFSNode node) {
        List<VFSNode> chain = new ArrayList<>();
        if (node == null || node.getFileNode() == null) {
            return chain;
        }
        VFSNode current = toNode(node.getFileNode());
        while (current != null && chain.size() < 1000) {
            chain.add(current);
            current = getParent(current);
        }
        return chain;
    }

    /** Hat ein Knoten (potentiell) Kinder? */
    public boolean hasChildren(VFSNode node) {
        FileNode fn = node.getFileNode();
        if (fn.getType().equals("file")) return false;
        if (fn instanceof ImageFile) return false;
        // Verzeichnis: entweder schon Kinder in DB, oder noch nicht gescannt
        int count = fileNodeRepository.countDirectChildren(fn.getSystem(), normalizeAddress(fn.getAddress()));
        return count > 0 || fn.getType().equals("directory") || fn.getType().equals("system");
    }

    private VFSNode toNode(FileNode fn) {
        if (FileSystemMergeService.LINK.equals(fn.getType())) {
            return new VFSNode(fn) {
                @Override public String getName() { return "🔗 " + super.getName(); }
                @Override public String getInfo() { return "→ " + fn.getAddress(); }
            };
        }
        VFSNode node = fn instanceof ImageFile ? new ImageNode((ImageFile) fn) : new VFSNode(fn) {
            @Override
            public String getInfo() {
                String addr = normalizeAddress(fn.getAddress());
                if (fn.getType().equals("system")) {
                    // Speicherplatz vom Dateisystem
                    try {
                        java.nio.file.FileStore store = java.nio.file.Files.getFileStore(
                                java.nio.file.Paths.get(fn.getAddress()));
                        long total = store.getTotalSpace();
                        long free  = store.getUsableSpace();
                        long used  = total - free;
                        return formatBytes(used) + " / " + formatBytes(total)
                                + " (" + formatBytes(free) + " frei)";
                    } catch (Exception e) {
                        return "#" + fn.getId();
                    }
                } else if (fn.getType().equals("directory")) {
                    long direct = fileNodeRepository.countDirectFiles(fn.getSystem(), addr);
                    long total  = fileNodeRepository.countFilesUnder(fn.getSystem(), addr);
                    if (total == 0) return "leer";
                    if (direct == total) return direct + " Dateien";
                    return direct + " / " + total + " Dateien (inkl. Unterordner)";
                }
                return "#" + fn.getId();
            }
        };
        // Direkt Duplikat
        if (fn.getContentHash() != null && getDuplicateHashes().contains(fn.getContentHash())) {
            node.setHasDuplicate(true);
        }
        // Oder Nachfahre hat Duplikat
        else if (!fn.getType().equals("file") && !(fn instanceof ImageFile)) {
            String addr = normalizeAddress(fn.getAddress());
            if (fileNodeRepository.hasDescendantWithDuplicate(fn.getSystem(), addr)) {
                node.setHasDuplicate(true);
            }
        }
        // Hat Bilder darunter (nur für Verzeichnisse)
        if (fn.getType().equals("directory") || fn.getType().equals("system")) {
            String addr = normalizeAddress(fn.getAddress());
            if (imageService.hasImagesUnder(addr)) {
                node.setHasImages(true);
            }
        }
        return node;
    }

    /** Stellt sicher dass der Pfad mit dem richtigen Separator endet */
    private String normalizeAddress(String address) {
        if (address == null) return "";
        if (address.endsWith("\\") || address.endsWith("/")) return address;
        // Windows oder Unix?
        return address.contains("\\") ? address + "\\" : address + "/";
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
