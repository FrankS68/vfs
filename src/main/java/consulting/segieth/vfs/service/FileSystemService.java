package consulting.segieth.vfs.service;

import consulting.segieth.vfs.drive.DriveInfoChanges;
import consulting.segieth.vfs.drive.DriveInfoFile;
import consulting.segieth.vfs.drive.DriveInfoService;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.Notification.Position;
import com.vaadin.flow.component.notification.NotificationVariant;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.domain.FileSystemRepository;
import consulting.segieth.vfs.ui.view.FileSystemView;


@Service
public class FileSystemService {

    private static final Logger log = LoggerFactory.getLogger(FileSystemService.class);

    /** Ergebnis eines Scans: wie viele Verzeichnisse und Dateien neu in die DB kamen. */
    public record ScanResult(int newDirectories, int newFiles) {}

    private final FileSystemRepository fileSystemRepository;
    private final FileNodeRepository fileNodeRepository;
    private final ImageService imageService;
    private final TaskExecutor taskExecutor;
    private final DriveInfoChanges driveInfoChanges;

    protected FileSystemService(
    		FileSystemRepository fileSystemRepository,
    		FileNodeRepository fileNodeRepository,
    		ImageService imageService,
    		@Qualifier("applicationTaskExecutor") TaskExecutor taskExecutor,
    		DriveInfoChanges driveInfoChanges) {
        this.driveInfoChanges = driveInfoChanges;
        this.fileSystemRepository = fileSystemRepository;
        this.fileNodeRepository = fileNodeRepository;
        this.imageService = imageService;
        this.taskExecutor = taskExecutor;
        // Keine fest verdrahteten Dateisysteme mehr: bei leerer DB (z.B. erster Start
        // der VFS.exe) gab es sonst eine NPE, weil P:\ bzw. der Pfad nicht existiert.
        // Dateisysteme werden in der Oberflaeche angelegt.
    }

    // Keine eigene Transaktion: das neue Dateisystem muss committet sein,
    // bevor der Scan im Hintergrund startet.
    public void createSystem(FileSystemView view,String name, String address, String description, @Nullable LocalDate synchDate) {
    	Path path = Paths.get(address);
    	FileSystem fs = null;
    	if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
    		fs = create(name,name, "system", path.normalize().toString(), description, synchDate);
    	}
    	if (fs == null) {
    		Notification.show("Pfad nicht gefunden: " + address, 3000, Position.TOP_END);
    		return;
    	}
    	try {
			scan(UI.getCurrent(), view, fs);
		} catch (NoSuchFileException e) {
			Notification.show(e.getMessage(), 3000, Position.TOP_END);
		}
    }


    public FileNode getDirectory(String name, String system, String address, String description, @Nullable LocalDate synchDate) {
    	return fileNodeRepository.findBySystemAndAddress(system, address);
    }

    public FileNode getBySystemAndAddress(String system, String address) {
    	return fileNodeRepository.findBySystemAndAddress(system, address);
    }

    @Transactional
    public FileNode createDirectory(String name, String system, String address, String description, @Nullable LocalDate synchDate) {
    	Path path = Paths.get(address);
    	return create(name, system, "directory", path.normalize().toString(), description, synchDate);
    }

    @Transactional
    public FileNode createFile(String name, String system, String address, String description, @Nullable LocalDate synchDate) {
    	Path path = Paths.get(address);
    	FileNode fileNode = imageService.createImage(name, system, path.normalize().toString(), description, synchDate);
    	if (fileNode == null) {
    		fileNode = create(name, system, "file", path.normalize().toString(), description, synchDate);
    	}
		return fileNode;
    }

    @Transactional
    public FileSystem create(String name, String system, String type, String address, String description, @Nullable LocalDate synchDate) {
        if ("fail".equals(description)) {
            throw new RuntimeException("This is for testing the error handler");
        }
        var fileSystem = new FileSystem(system,address,name);
        fileSystem.setType(type);
        fileSystem.setDescription(description);
        fileSystem.setSynchDate(LocalDate.now());
        if ("system".equals(type) && DriveInfoService.hasDriveInfo(Paths.get(address))) {
            // ein anderer Rechner gleicht das Laufwerk schon ab: mitmachen
            fileSystem.setDriveInfo(true);
        }
        fileSystemRepository.saveAndFlush(fileSystem);
        return fileSystem;
    }

    @Transactional
    public void save(Long id, String name, String system, String address, String description, String trashPath, @Nullable LocalDate synchDate) {
        save(id, name, system, address, description, trashPath, synchDate, null);
    }

    /** @param driveInfo Abgleich über das Laufwerk ein/aus, {@code null}: unverändert */
    @Transactional
    public void save(Long id, String name, String system, String address, String description, String trashPath,
            @Nullable LocalDate synchDate, @Nullable Boolean driveInfo) {
        if ("fail".equals(description)) {
            throw new RuntimeException("This is for testing the error handler");
        }
        var fileSystem = fileSystemRepository.findById(id).orElse(new FileSystem(system, address, name));
        fileSystem.setName(name);
        fileSystem.setAddress(address);
        fileSystem.setDescription(description != null ? description : "");
        fileSystem.setTrashPath(trashPath != null && !trashPath.isBlank() ? trashPath : null);
        fileSystem.setSynchDate(LocalDate.now());
        if (fileSystem.getType() == null) fileSystem.setType("system");
        if (driveInfo != null) fileSystem.setDriveInfo(driveInfo);
        fileSystemRepository.saveAndFlush(fileSystem);
    }

    @Transactional
    public void delete(FileSystem fileSystem) {
        fileSystemRepository.delete(fileSystem);
    }

    @Transactional(readOnly = true)
    public List<FileSystem> list(Pageable pageable) {
        return fileSystemRepository.findAllBy(pageable).toList();
    }

    @Transactional(readOnly = true)
    public FileSystem getFileSystemByAddress(String address) {
        return fileSystemRepository.findByAddress(address);
    }
    
    @Transactional(readOnly = true)
    public FileSystem getFileSystemById(Long id) {
        return fileSystemRepository.findById(id).get();
    }
    
    /**
     * Scannt die oberste Ebene eines Dateisystems im Hintergrund: neue Verzeichnisse
     * und Dateien kommen in die DB (Bilder mit Thumbnail), vorhandene bleiben.
     * Tiefere Ebenen lädt der Tree beim Aufklappen ({@link #scanSync}).
     * <p>
     * Kehrt sofort zurück. Am Ende erscheint eine Notification im Browser und
     * {@code view.refreshAll()} wird aufgerufen; ohne UI wird nur geloggt.
     *
     * @throws NoSuchFileException sofort, wenn das Verzeichnis nicht existiert
     */
    public CompletableFuture<ScanResult> scan(@Nullable UI ui, @Nullable FileSystemView view, FileSystem fileSystem)
    		throws NoSuchFileException {
    	String address = fileSystem.getAddress();
    	if (!Files.isDirectory(Paths.get(address))) {
    		throw new NoSuchFileException(address);
    	}
    	CompletableFuture<ScanResult> future = new CompletableFuture<>();
    	taskExecutor.execute(() -> {
    		try {
    			ScanResult result = scanOneLevel(fileSystem);
    			log.info("Scan für {} fertig: {} Verzeichnisse, {} Dateien neu",
    					address, result.newDirectories(), result.newFiles());
    			notifyUi(ui, view, String.format("Scan für %s abgeschlossen: %d Verzeichnisse und %d Dateien neu",
    					address, result.newDirectories(), result.newFiles()), true);
    			future.complete(result);
    		} catch (Exception e) {
    			log.warn("Scan für {} fehlgeschlagen", address, e);
    			notifyUi(ui, view, "Scan für " + address + " fehlgeschlagen: " + e.getMessage(), false);
    			future.completeExceptionally(e);
    		}
    	});
    	return future;
    }

    private static void notifyUi(@Nullable UI ui, @Nullable FileSystemView view, String message, boolean success) {
    	if (ui == null) {
    		return;
    	}
    	try {
    		ui.access(() -> {
    			Notification.show(message, 5000, Position.MIDDLE)
    					.addThemeVariants(success ? NotificationVariant.LUMO_SUCCESS : NotificationVariant.LUMO_ERROR);
    			if (view != null) {
    				view.refreshAll();
    			}
    		});
    	} catch (UIDetachedException e) {
    		// Browser-Tab wurde inzwischen geschlossen - Ergebnis steht im Log
    	}
    }

    
    public List<FileSystem> list() {
    	return fileSystemRepository.findAll();
    }


	public void countExtension(FileNode fs,String extension) {
		
	}
	
	public Set<String> listFilesUsingDirectoryStream(String dir) throws IOException {
	    Set<String> fileSet = new HashSet<String>();
	    try (DirectoryStream<Path> stream = Files.newDirectoryStream(Paths.get(dir))) {
	        for (Path path : stream) {
	            if (!Files.isDirectory(path)) {
	                fileSet.add(path.getFileName()
	                    .toString());
	            }
	        }
	    }
	    return fileSet;
	}

	public Set<String> getDirectoryNames(String dir) {
		return getFilteredFileNames(dir, FILE_FILTER_DIRECTORIES);
	}
	
    public static Predicate<File> FILE_FILTER_DIRECTORIES = new Predicate<File>() {
		@Override
		public boolean test(File file) {
			return file.isDirectory();
		}
    };

    public static Predicate<Path> PATH_FILTER_DIRECTORIES = new Predicate<Path>() {
		@Override
		public boolean test(Path path) {
			return path.toFile().isDirectory();
		}
    };

    public static Predicate<File> FILTER_PDF = new Predicate<File>() {
		@Override
		public boolean test(File file) {
			return file.getName().toLowerCase().endsWith(".pdf");
		}
    };

    public static Predicate<File> FILTER_IMAGES = new Predicate<File>() {
    	private ArrayList<String> fileextensions;
		private ArrayList<String> getFileextensions() {
			if (fileextensions == null) {
		    	String[] extensions = {".gif",".png",".jpg",".jpeg"};
		    	fileextensions = new ArrayList<String>();
	    		for(String extension : extensions){
	    			fileextensions.add(extension);
	    		}
			}
			return fileextensions;
		}
		@Override
		public boolean test(File file) {
			String filename = file.getName().toLowerCase();
			String fileextension = filename.lastIndexOf(".") == -1 ? "" : filename.substring(filename.lastIndexOf("."));
			return getFileextensions().contains(fileextension);
		}
    };


	public Set<String> getFilteredFileNames(String dir, Predicate<File> filter) {
		return Stream.of(new File(dir).listFiles())
	      .filter(filter )
	      .map(File::getName)
	      .collect(Collectors.toSet());
	}
	
	public Integer countDirectories(FileNode fs) {
		return getDirectoryNames(fs.getAddress()).size();
	}

	/** Synchroner Scan eines einzelnen Verzeichnisses (für Lazy Loading im Tree) */
	public void scanSync(FileNode node) throws NoSuchFileException {
		try {
			scanOneLevel(node);
		} catch (NoSuchFileException e) {
			throw e;
		} catch (IOException e) {
			log.warn("Scan für {} fehlgeschlagen", node.getAddress(), e);
		}
	}

	/** Legt die direkten Kinder eines Verzeichnisses in der DB an, soweit noch nicht vorhanden. */
	private ScanResult scanOneLevel(FileNode node) throws IOException {
		if (FileSystemMergeService.LINK.equals(node.getType())) {
			// Verknüpfung: der Inhalt gehört dem Dateisystem, in dem der Ordner liegt
			return new ScanResult(0, 0);
		}
		String system = node.getSystem();
		Path dir = Paths.get(node.getAddress());
		int newDirectories;
		int newFiles;
		try (Stream<Path> entries = Files.list(dir)) {
			newDirectories = scanForDirectories(system, entries);
		}
		try (Stream<Path> entries = Files.list(dir)) {
			newFiles = scanForFiles(system, entries);
		}
		if (newDirectories + newFiles > 0) {
			// Änderungen anderer Rechner an den neuen Dateien übernehmen
			driveInfoChanges.scanned(system, node.getAddress());
		}
		return new ScanResult(newDirectories, newFiles);
	}

	private int scanForDirectories(String system, Stream<Path> entries) {
		int[] created = {0};
		entries.filter(Files::isDirectory)
				.filter(d -> !DriveInfoFile.DIR.equals(String.valueOf(d.getFileName())))
				.forEach(directory -> {
			String address = directory.normalize().toString();
			if (getBySystemAndAddress(system, address) == null) {
				createDirectory(directory.getFileName().toString(), system, address, "", LocalDate.now());
				created[0]++;
			}
		});
		return created[0];
	}

	private int scanForFiles(String system, Stream<Path> entries) {
		int[] created = {0};
		entries.filter(f -> !Files.isDirectory(f)).forEach(file -> {
			String address = file.normalize().toString();
			if (getBySystemAndAddress(system, address) != null) {
				return;
			}
			FileNode node = createFile(file.getFileName().toString(), system, address, "", LocalDate.now());
			if (node == null) {
				return;
			}
			created[0]++;
			try {
				BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
				node.setFileSize(attrs.size());
				node.setCreatedDate(attrs.creationTime().toInstant().atZone(ZoneId.systemDefault()).toLocalDate());
				node.setModifiedDate(attrs.lastModifiedTime().toInstant().atZone(ZoneId.systemDefault()).toLocalDate());
				fileNodeRepository.save(node);
			} catch (Exception e) {
				// Dateiattribute nicht verfügbar - kein Problem
			}
		});
		return created[0];
	}


	public void countDoublettes(FileNode system) {
		new RuntimeException("not yet implemented");
	}
}