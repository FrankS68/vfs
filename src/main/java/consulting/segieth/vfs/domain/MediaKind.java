package consulting.segieth.vfs.domain;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Art einer Mediendatei, erkannt an der Dateiendung (schnell, ohne die Datei zu lesen).
 * Videos und Musik werden wie Bilder als {@link ImageFile} gespeichert, nur mit
 * Typ {@code "video"} bzw. {@code "audio"} und ohne Thumbnail.
 */
public enum MediaKind {
    PICTURE("image"),
    VIDEO("video"),
    AUDIO("audio");

    private static final Map<String, String> VIDEO_TYPES = Map.ofEntries(
            Map.entry("mp4", "video/mp4"),
            Map.entry("m4v", "video/mp4"),
            Map.entry("mov", "video/quicktime"),
            Map.entry("webm", "video/webm"),
            Map.entry("ogv", "video/ogg"),
            Map.entry("mkv", "video/x-matroska"),
            Map.entry("avi", "video/x-msvideo"),
            Map.entry("wmv", "video/x-ms-wmv"),
            Map.entry("mpg", "video/mpeg"),
            Map.entry("mpeg", "video/mpeg"),
            Map.entry("3gp", "video/3gpp"),
            Map.entry("mts", "video/mp2t"),
            Map.entry("m2ts", "video/mp2t"));

    private static final Map<String, String> AUDIO_TYPES = Map.ofEntries(
            Map.entry("mp3", "audio/mpeg"),
            Map.entry("m4a", "audio/mp4"),
            Map.entry("aac", "audio/aac"),
            Map.entry("wav", "audio/wav"),
            Map.entry("ogg", "audio/ogg"),
            Map.entry("oga", "audio/ogg"),
            Map.entry("opus", "audio/ogg"),
            Map.entry("flac", "audio/flac"),
            Map.entry("wma", "audio/x-ms-wma"));

    /** Formate, die gängige Browser (Chrome/Edge/Firefox) selbst abspielen. */
    private static final Set<String> BROWSER_PLAYABLE = Set.of(
            "mp4", "m4v", "mov", "webm", "ogv",
            "mp3", "m4a", "aac", "wav", "ogg", "oga", "opus", "flac");

    private final String type;

    MediaKind(String type) {
        this.type = type;
    }

    /** Wert für {@link FileNode#getType()}. */
    public String type() {
        return type;
    }

    /** Video oder Musik anhand der Endung; {@code null} für alles andere (auch Bilder). */
    public static MediaKind ofFileName(String fileName) {
        String ext = extension(fileName);
        if (VIDEO_TYPES.containsKey(ext)) return VIDEO;
        if (AUDIO_TYPES.containsKey(ext)) return AUDIO;
        return null;
    }

    /** Art eines gespeicherten Knotens nach seinem Typ; Bilder und Unbekanntes sind {@link #PICTURE}. */
    public static MediaKind ofType(String type) {
        if (VIDEO.type.equals(type)) return VIDEO;
        if (AUDIO.type.equals(type)) return AUDIO;
        return PICTURE;
    }

    /** MIME-Typ für Video/Musik, sonst {@code application/octet-stream}. */
    public static String mimeType(String fileName) {
        String ext = extension(fileName);
        String mime = VIDEO_TYPES.get(ext);
        if (mime == null) mime = AUDIO_TYPES.get(ext);
        return mime != null ? mime : "application/octet-stream";
    }

    /** Kann der Browser die Datei selbst abspielen? Sonst nur Symbol und „Mit Windows öffnen“. */
    public static boolean playableInBrowser(String fileName) {
        return BROWSER_PLAYABLE.contains(extension(fileName));
    }

    /** Dateiendungen (klein, ohne Punkt) dieser Art; leer für {@link #PICTURE}. */
    public Set<String> extensions() {
        return switch (this) {
            case VIDEO -> VIDEO_TYPES.keySet();
            case AUDIO -> AUDIO_TYPES.keySet();
            case PICTURE -> Set.of();
        };
    }

    static String extension(String fileName) {
        if (fileName == null) return "";
        int slash = Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\'));
        int dot = fileName.lastIndexOf('.');
        if (dot <= slash) return "";
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
