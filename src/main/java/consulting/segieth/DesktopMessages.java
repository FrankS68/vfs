package consulting.segieth;

import java.awt.GraphicsEnvironment;
import java.io.IOException;

import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;

/**
 * Meldungen von VFS.exe, bevor (oder statt dass) der Browser etwas zeigen kann:
 * Ersteinrichtung, Startfehler.
 * <p>
 * VFS.exe hat kein Konsolenfenster (Symbol im Infobereich, siehe {@link DesktopTray}),
 * die Meldung erscheint dann als Windows-Meldungsfenster. Mit Konsole
 * ({@code VFS-java.cmd}, Start aus der Eingabeaufforderung) steht sie dort.
 */
final class DesktopMessages {

    private DesktopMessages() {
    }

    static void info(String title, String text) {
        show(title, text, false);
    }

    static void error(String title, String text) {
        show(title, text, true);
    }

    private static void show(String title, String text, boolean error) {
        (error ? System.err : System.out).println(System.lineSeparator() + text);
        if (System.console() != null) {
            waitForEnter();
        } else if (!GraphicsEnvironment.isHeadless()) {
            try {
                showDialog(title, text, error);
            } catch (java.awt.AWTError | LinkageError | RuntimeException e) {
                // Anzeige nicht erreichbar: Text steht in der Ausgabe
            }
        }
    }

    private static void showDialog(String title, String text, boolean error) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            // Standard-Aussehen reicht
        }
        // Trennlinien aus ===== sind nur für die Konsole
        String plain = text.lines().filter(line -> !line.matches("=+"))
                .collect(java.util.stream.Collectors.joining("\n")).strip();
        JTextArea area = new JTextArea(plain);
        area.setEditable(false);
        area.setOpaque(false);
        area.setBorder(null);
        area.setFont(UIManager.getFont("Label.font"));
        // lange Fehlertexte umbrechen statt das Fenster über den Bildschirm zu ziehen
        area.setColumns(60);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setSize(area.getPreferredSize().width, 1);
        Object content = area;
        if (area.getLineCount() > 25) {
            JScrollPane scroll = new JScrollPane(area);
            scroll.setPreferredSize(new java.awt.Dimension(700, 400));
            content = scroll;
        }
        JOptionPane.showMessageDialog(null, content, title,
                error ? JOptionPane.ERROR_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
    }

    /**
     * Hält ein Konsolenfenster offen, damit die Meldung lesbar bleibt.
     * VFS-java.cmd ({@code vfs.launcher} gesetzt) wartet selbst mit {@code pause}.
     */
    private static void waitForEnter() {
        if (System.getProperty("vfs.launcher") != null) {
            return;
        }
        System.out.println("Enter drücken zum Schließen.");
        try {
            System.in.read();
        } catch (IOException e) {
            // Fenster schließt sich dann eben sofort
        }
    }
}
