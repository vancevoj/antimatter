package ee.vance.antimatter.install;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/** Double-click the jar: choose nothing, press Install. Written for old Java versions, so it opens everywhere. */
public final class Installer {
    private static final Color BACK = new Color(0x111111), BOX = new Color(0x1E1E1E), LINE = new Color(0x3A3A3A), DIM = new Color(0xA8A8A8);

    private Installer() {
    }

    private static Path addOn;

    /** Without a window: --install [folder]. An add-on's own jar opens this one with --addon jar in front. */
    public static void main(String[] a) throws Exception {
        if (a.length > 1 && a[0].equals("--addon")) {
            addOn = Paths.get(a[1]);
            a = java.util.Arrays.copyOfRange(a, 2, a.length);
        }
        final Properties about = new Properties();
        InputStream in = Installer.class.getResourceAsStream("/antimatter-install.properties");
        about.load(in);
        in.close();
        final Path self = Paths.get(Installer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (a.length > 0 && a[0].equals("--install")) {
            try {
                Setup setup = new Setup(a.length > 1 ? destination(Paths.get(a[1]).toAbsolutePath().normalize()) : Places.find().get(0), self, about, new Setup.Progress() {
                    private String last = "";
                    @Override public void step(String text, int percent) {
                        if (!text.equals(last)) System.out.println(last = text);
                    }
                });
                setup.addOn = addOn;
                setup.run();
            } catch (Setup.Problem p) {
                System.err.println(p.getMessage());
                System.exit(1);
            }
            return;
        }
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() { window(about, self); }
        });
    }

    private static JLabel label(String text, float size, Color c) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(size >= 20 ? Font.BOLD : Font.PLAIN, size));
        l.setForeground(c);
        l.setAlignmentX(0);
        return l;
    }

    private static JButton button(String text, boolean main) {
        JButton b = new JButton(text);
        b.setFont(b.getFont().deriveFont(Font.PLAIN, 14f));
        b.setBackground(main ? Color.WHITE : BOX);
        b.setForeground(main ? Color.BLACK : Color.WHITE);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(main ? Color.WHITE : LINE), BorderFactory.createEmptyBorder(8, 18, 8, 18)));
        return b;
    }

    private static Place destination(Path folder) {
        // A launcher can own the parent of an existing folder. Never guess it from a typo.
        if (!Files.isDirectory(folder)) return new Place(Place.Kind.MOJANG, "Minecraft Launcher", folder, 0, null, null);
        return Places.at(folder);
    }

    private static Place chosen(JTextField field, java.util.List<Place> found) {
        Path folder = Paths.get(field.getText().trim()).toAbsolutePath().normalize();
        for (Place p : found) if (p.folder.equals(folder)) return p;
        return destination(folder);
    }

    private static void window(final Properties about, final Path self) {
        final String name = "Antimatter " + about.getProperty("minecraft");
        final JFrame f = new JFrame(name);
        f.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        JPanel p = new JPanel();
        p.setBackground(BACK);
        p.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        try {
            Image icon = ImageIO.read(Installer.class.getResource("/antimatter-icon-128.png"));
            f.setIconImage(icon);
            JLabel logo = new JLabel(new ImageIcon(icon.getScaledInstance(64, 64, Image.SCALE_SMOOTH)));
            logo.setAlignmentX(0);
            p.add(logo);
            p.add(Box.createVerticalStrut(14));
        } catch (Exception withoutIcon) {
            // the text is enough
        }
        p.add(label(addOn == null ? name : "Antimatter Shaders for " + about.getProperty("minecraft"), 22f, Color.WHITE));
        p.add(Box.createVerticalStrut(4));
        p.add(label(addOn == null ? "Version " + about.getProperty("version") + ". No mod loader needed." : "Adds shader packs to " + name + ".", 14f, DIM));
        p.add(Box.createVerticalStrut(20));
        final java.util.List<Place> places = Places.find();
        UIManager.put("ComboBox.disabledBackground", BOX);
        UIManager.put("ComboBox.disabledForeground", DIM);
        final JComboBox<String> launchers = new JComboBox<String>();
        for (Place x : places) launchers.addItem(x.name);
        if (places.size() > 1) {
            p.add(label("Launcher", 13f, DIM));
            p.add(Box.createVerticalStrut(6));
            launchers.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
                @Override protected JButton createArrowButton() {
                    JButton b = new javax.swing.plaf.basic.BasicArrowButton(SwingConstants.SOUTH, BOX, BOX, DIM, BOX);
                    b.setBorder(null);
                    return b;
                }
                @Override public void paintCurrentValueBackground(Graphics g, Rectangle r, boolean focus) {
                    g.setColor(BOX);
                    g.fillRect(r.x, r.y, r.width, r.height);
                }
            });
            launchers.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean chosen, boolean focus) {
                    super.getListCellRendererComponent(l, v, i, chosen, false);
                    setBackground(chosen && i >= 0 ? LINE : BOX);
                    setForeground(Color.WHITE);
                    setBorder(BorderFactory.createEmptyBorder(6, 9, 6, 9));
                    return this;
                }
            });
            launchers.setBorder(BorderFactory.createLineBorder(LINE));
            launchers.setFocusable(true);
            launchers.setBackground(BOX);
            launchers.setForeground(Color.WHITE);
            launchers.setFont(p.getFont().deriveFont(14f));
            launchers.setMaximumSize(new Dimension(Integer.MAX_VALUE, launchers.getPreferredSize().height));
            launchers.setAlignmentX(0);
            p.add(launchers);
            p.add(Box.createVerticalStrut(14));
        }
        p.add(label("Folder", 13f, DIM));
        p.add(Box.createVerticalStrut(6));
        final JTextField folder = new JTextField(places.get(0).folder.toString(), 34);
        folder.setBackground(BOX);
        folder.setForeground(Color.WHITE);
        folder.setCaretColor(Color.WHITE);
        folder.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), BorderFactory.createEmptyBorder(7, 9, 7, 9)));
        final JButton change = button("Change", false), install = button("Install", true);
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.setAlignmentX(0);
        row.add(folder);
        row.add(change, BorderLayout.EAST);
        p.add(row);
        p.add(Box.createVerticalStrut(20));
        final JProgressBar bar = new JProgressBar();
        bar.setUI(new javax.swing.plaf.basic.BasicProgressBarUI());
        bar.setBackground(new Color(0x333333));
        bar.setForeground(Color.WHITE);
        bar.setBorder(null);
        bar.setPreferredSize(new Dimension(10, 10));
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 10));
        bar.setAlignmentX(0);
        bar.setVisible(false);
        final JTextArea status = new JTextArea("Close the Minecraft Launcher first, so it sees the new version afterwards.");
        status.setEditable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setOpaque(false);
        status.setForeground(DIM);
        status.setFont(p.getFont().deriveFont(14f));
        status.setBorder(null);
        status.setAlignmentX(0);
        status.setRows(3);
        p.add(status);
        p.add(Box.createVerticalStrut(10));
        p.add(bar);
        p.add(Box.createVerticalStrut(16));
        install.setAlignmentX(0);
        p.add(install);
        final String minecraft = about.getProperty("minecraft");
        launchers.addActionListener(e -> folder.setText(places.get(launchers.getSelectedIndex()).folder.toString()));
        final Runnable refresh = () -> {
            try {
                Place chosen = chosen(folder, places);
                status.setText(chosen.advice(minecraft));
                install.setEnabled(chosen.kind != Place.Kind.NO_WAY && !folder.getText().trim().isEmpty());
            } catch (java.nio.file.InvalidPathException invalid) {
                status.setText("Choose a valid folder.");
                install.setEnabled(false);
            }
        };
        folder.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { refresh.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { refresh.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { refresh.run(); }
        });
        refresh.run();
        change.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                JFileChooser c = new JFileChooser(folder.getText());
                c.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                c.setFileHidingEnabled(false);
                if (c.showOpenDialog(f) == JFileChooser.APPROVE_OPTION) folder.setText(c.getSelectedFile().getPath());
            }
        });
        install.addActionListener(new ActionListener() {
            private boolean done;
            @Override public void actionPerformed(ActionEvent e) {
                if (done) {
                    f.dispose();
                    System.exit(0);
                }
                final Place destination = chosen(folder, places);
                install.setEnabled(false);
                launchers.setEnabled(false);
                change.setEnabled(false);
                folder.setEnabled(false);
                bar.setVisible(true);
                new Thread("install") {
                    @Override public void run() {
                        String end;
                        try {
                            Setup setup = new Setup(destination, self, about, new Setup.Progress() {
                                @Override public void step(final String text, final int percent) {
                                    SwingUtilities.invokeLater(new Runnable() {
                                        @Override public void run() { bar.setValue(percent); if (percent < 100) status.setText(text); }
                                    });
                                }
                            });
                            setup.addOn = addOn;
                            setup.run();
                            done = true;
                            end = destination.kind == Place.Kind.INSTANCES
                                    ? "Installed. Open " + destination.name + " and start " + name + "."
                                    : "Installed. Open the Minecraft Launcher, choose " + name + " next to Play and start it.";
                        } catch (Setup.Problem known) {
                            end = known.getMessage();
                        } catch (Throwable t) {
                            t.printStackTrace();
                            end = "Something unexpected went wrong: " + t;
                        }
                        final String text = end;
                        SwingUtilities.invokeLater(new Runnable() {
                            @Override public void run() {
                                status.setForeground(Color.WHITE);
                                status.setText(text);
                                bar.setVisible(false);
                                install.setText(done ? "Close" : "Try again");
                                install.setEnabled(true);
                                launchers.setEnabled(!done);
                                change.setEnabled(!done);
                                folder.setEnabled(!done);
                            }
                        });
                    }
                }.start();
            }
        });
        f.setContentPane(p);
        f.pack();
        f.setResizable(false);
        f.setLocationRelativeTo(null);
        f.setVisible(true);
    }
}
