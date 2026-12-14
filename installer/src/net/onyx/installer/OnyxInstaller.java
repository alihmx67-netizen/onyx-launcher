package net.onyx.installer;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;

/**
 * ONYX Native installer — adds the ONYX Native loader to another Minecraft launcher.
 * Small Swing app, Java 8 bytecode, no external libraries.
 *
 * <p>Loader-only by default: the ONYX client mod (overlay/HUD) is optional.</p>
 */
public final class OnyxInstaller extends JFrame {

    private static final Color BG = new Color(0x0E, 0x0B, 0x14);
    private static final Color PANEL = new Color(0x1A, 0x13, 0x2B);
    private static final Color FIELD = new Color(0x0B, 0x07, 0x12);
    private static final Color ACCENT = new Color(0x7C, 0x3A, 0xED);
    private static final Color ACCENT2 = new Color(0x22, 0xD3, 0xEE);
    private static final Color TEXT = new Color(0xEE, 0xEB, 0xF7);
    private static final Color MUTED = new Color(0xA6, 0x9D, 0xBE);
    private static final Color BORDER = new Color(0x3A, 0x2A, 0x5A);

    /** Minecraft versions ONYX Native is verified against. */
    private static final String[] SUPPORTED_VERSIONS = {
        "1.21.4", "1.20.1", "1.19.4", "1.17.1", "1.16.5",
        "1.12.2", "1.8.9", "1.7.10", "1.6.4", "1.5.2"
    };

    private final ButtonGroup targets = new ButtonGroup();
    private final JTextField rootField = new JTextField(40);
    private final JComboBox<String> versionBox = new JComboBox<String>(SUPPORTED_VERSIONS);
    private final JCheckBox includeClient = new JCheckBox("Install the ONYX client mod (HUD, CPS, overlay)");
    private final JTextArea logArea = new JTextArea(14, 64);
    private final JLabel status = new JLabel(" ");

    private OnyxInstaller() {
        super("ONYX Native Installer");
        setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        buildUi();
        pack();
        setMinimumSize(new Dimension(860, 640));
        setLocationRelativeTo(null);
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBackground(BG);
        root.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        setContentPane(root);

        root.add(buildHeader(), BorderLayout.NORTH);
        root.add(buildForm(), BorderLayout.CENTER);
        root.add(buildLog(), BorderLayout.SOUTH);
    }

    private JPanel buildHeader() {
        JPanel header = new JPanel(new BorderLayout(16, 0)) {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setPaint(new GradientPaint(0, 0, new Color(0x2A, 0x12, 0x52),
                        getWidth(), getHeight(), new Color(0x08, 0x2E, 0x3C)));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
                // onyx diamond mark
                int cx = 42;
                int cy = getHeight() / 2;
                int[] xs = {cx, cx + 17, cx, cx - 17};
                int[] ys = {cy - 24, cy, cy + 24, cy};
                g2.setColor(new Color(0x22, 0xD3, 0xEE));
                g2.setStroke(new BasicStroke(2.4f));
                g2.drawPolygon(xs, ys, 4);
                g2.setColor(new Color(0x7C, 0x3A, 0xED, 170));
                g2.fillPolygon(xs, ys, 4);
                g2.dispose();
            }
        };
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(20, 86, 20, 22));

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        JLabel title = label("ONYX Native", 24, true);
        title.setForeground(TEXT);
        JLabel sub = label("Loader for launchers you already use — Fabric-style, no Fabric required.", 12, false);
        sub.setForeground(MUTED);
        JLabel badge = label("PLATFORM 2.0.0  ·  JAVA 8 → 25", 10, true);
        badge.setForeground(ACCENT2);
        badge.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        text.add(title);
        text.add(sub);
        text.add(badge);
        header.add(text, BorderLayout.CENTER);
        return header;
    }

    private JPanel buildForm() {
        JPanel form = panel("Setup");
        form.setLayout(new GridLayout(0, 1, 4, 4));

        form.add(label("1 · Choose your launcher", 12, true));
        String appdata = System.getenv("APPDATA");
        addTarget(form, "official", "Official Minecraft Launcher", appdata != null ? appdata + "\\.minecraft" : null);
        addTarget(form, "prism", "Prism Launcher", appdata != null ? appdata + "\\PrismLauncher" : null);
        addTarget(form, "multimc", "MultiMC", appdata != null ? appdata + "\\MultiMC" : null);
        addTarget(form, "custom", "Another launcher folder (contains versions + libraries)", null);

        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        row.setOpaque(false);
        rootField.setBackground(FIELD);
        rootField.setForeground(TEXT);
        rootField.setCaretColor(TEXT);
        rootField.setText(appdata != null ? appdata + "\\.minecraft" : "");
        row.add(label("Launcher folder", 12, false));
        row.add(rootField);
        JButton browse = button("Browse…");
        browse.addActionListener(e -> chooseFolder());
        row.add(browse);
        form.add(row);

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        row2.setOpaque(false);
        row2.add(label("2 · Minecraft version (installed in that launcher)", 12, true));
        versionBox.setEditable(true);
        versionBox.setBackground(FIELD);
        versionBox.setForeground(TEXT);
        versionBox.setPreferredSize(new Dimension(130, 26));
        row2.add(versionBox);
        JButton detect = button("Detect installed");
        detect.addActionListener(e -> detectVersions());
        row2.add(detect);
        form.add(row2);

        JPanel row3 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        row3.setOpaque(false);
        includeClient.setOpaque(false);
        includeClient.setForeground(TEXT);
        includeClient.setSelected(false);
        includeClient.setToolTipText("Loader-only is the default. The client mod adds the in-game overlay and HUD.");
        row3.add(includeClient);
        row3.add(label("optional — loader-only install by default", 11, false));
        form.add(row3);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 8));
        actions.setOpaque(false);
        JButton install = button("Install ONYX Native");
        install.setBackground(ACCENT);
        install.setForeground(Color.WHITE);
        install.setFont(install.getFont().deriveFont(Font.BOLD, 14f));
        install.addActionListener(e -> run(true));
        JButton uninstall = button("Uninstall");
        uninstall.addActionListener(e -> run(false));
        actions.add(install);
        actions.add(uninstall);
        actions.add(status);
        form.add(actions);
        return form;
    }

    private JScrollPane buildLog() {
        logArea.setEditable(false);
        logArea.setBackground(FIELD);
        logArea.setForeground(new Color(0xC4, 0xB5, 0xFD));
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setPreferredSize(new Dimension(820, 190));
        scroll.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder(BorderFactory.createLineBorder(BORDER), "Log"),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        return scroll;
    }

    private void addTarget(JPanel form, String id, String text, String suggested) {
        JRadioButton radio = new JRadioButton(text, "official".equals(id));
        radio.setForeground(TEXT);
        radio.setOpaque(false);
        radio.setActionCommand(id);
        if (suggested != null) {
            radio.addActionListener(e -> rootField.setText(suggested));
        } else {
            radio.addActionListener(e -> rootField.setText(""));
        }
        targets.add(radio);
        form.add(radio);
    }

    private JPanel panel(String title) {
        JPanel p = new JPanel();
        p.setBackground(PANEL);
        p.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder(BorderFactory.createLineBorder(BORDER), title),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));
        return p;
    }

    private static JLabel label(String text, float size, boolean bold) {
        JLabel l = new JLabel(text);
        l.setForeground(MUTED);
        Font base = UIManager.getFont("Label.font");
        Font f = base == null ? new Font(Font.SANS_SERIF, Font.PLAIN, 12) : base;
        int style = bold ? Font.BOLD : Font.PLAIN;
        l.setFont(f.deriveFont(style, size));
        return l;
    }

    private static JButton button(String text) {
        JButton b = new JButton(text);
        b.setBackground(new Color(0x2C, 0x1A, 0x4D));
        b.setForeground(TEXT);
        b.setFocusPainted(false);
        b.setMargin(new Insets(6, 14, 6, 14));
        return b;
    }

    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            rootField.setText(chooser.getSelectedFile().getAbsolutePath());
            if (targets.getSelection() != null) {
                targets.getSelection().setActionCommand("custom");
            }
        }
    }

    /** Merge supported versions with versions actually installed in the target folder. */
    private void detectVersions() {
        Path versions = Paths.get(rootField.getText().trim()).resolve("versions");
        List<String> installed = new ArrayList<String>();
        if (Files.isDirectory(versions)) {
            File[] dirs = versions.toFile().listFiles(File::isDirectory);
            if (dirs != null) {
                for (File d : dirs) {
                    if (!d.getName().startsWith("onyx-")) {
                        installed.add(d.getName());
                    }
                }
            }
        }
        java.util.Collections.sort(installed);
        if (installed.isEmpty()) {
            log("No installed versions found under " + versions);
            return;
        }
        versionBox.removeAllItems();
        // Installed versions first (what the user can actually select today).
        for (String v : installed) {
            versionBox.addItem(v);
        }
        for (String v : SUPPORTED_VERSIONS) {
            if (!installed.contains(v)) {
                versionBox.addItem(v);
            }
        }
        versionBox.setSelectedItem(installed.get(installed.size() - 1));
        log("Detected " + installed.size() + " installed version(s); newest: "
                + installed.get(installed.size() - 1));
    }

    private void run(boolean install) {
        logArea.setText("");
        status.setText(" ");
        String id = targets.getSelection() == null ? "custom" : targets.getSelection().getActionCommand();
        ProfileInstaller.Target target = ProfileInstaller.Target.of(id);
        String rootText = rootField.getText().trim();
        if (rootText.isEmpty()) {
            warn("Choose the launcher folder first.");
            return;
        }
        Path root = Paths.get(rootText);
        String mc = String.valueOf(versionBox.getEditor().getItem()).trim();
        if (mc.isEmpty()) {
            warn("Pick or type the Minecraft version.");
            return;
        }
        try {
            Path dist = distFolder();
            Path fatJar = dist.resolve("onyx-loader-fat.jar");
            Path clientJar = dist.resolve("onyx-client.jar");
            List<String> steps;
            if (install) {
                steps = ProfileInstaller.install(target, root, mc, fatJar, clientJar, includeClient.isSelected());
            } else {
                steps = ProfileInstaller.uninstall(target, root, mc);
            }
            for (String s : steps) {
                log(s);
            }
            status.setForeground(ACCENT2);
            if (install) {
                status.setText(includeClient.isSelected()
                        ? "Done ✔ — client mod included"
                        : "Done ✔ — loader only");
                log("Select 'ONYX Native " + mc + "' in your launcher to play.");
                log("ONYX Native is Java 8 bytecode: it runs on the same Java the game needs.");
                if (!includeClient.isSelected()) {
                    log("Client mod skipped (loader-only). Re-run with the checkbox to add the HUD/overlay.");
                }
            } else {
                status.setText("Removed ✔");
                log("Only ONYX files were removed.");
            }
        } catch (Exception e) {
            status.setForeground(new Color(0xF8, 0x71, 0x71));
            status.setText("Failed");
            log("ERROR: " + e.getMessage());
        }
    }

    /** Loader jars sit next to the installer jar (dist folder). */
    private static Path distFolder() {
        Path here = Paths.get(OnyxInstaller.class.getProtectionDomain().getCodeSource().getLocation().getPath().replace("%20", " "));
        if (Files.exists(here.resolve("onyx-loader-fat.jar"))) {
            return here;
        }
        // dev fallback: the packaged platform inside the ONYX launcher data
        String appdata = System.getenv("APPDATA");
        if (appdata != null) {
            Path packaged = Paths.get(appdata, "onyx", "runtimes", "onyx-loader");
            if (Files.exists(packaged.resolve("onyx-loader-fat.jar"))) {
                return packaged;
            }
        }
        return here;
    }

    private void warn(String message) {
        JOptionPane.showMessageDialog(this, message, "ONYX installer", JOptionPane.WARNING_MESSAGE);
    }

    private void log(String line) {
        logArea.append(line + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new OnyxInstaller().setVisible(true));
    }
}
