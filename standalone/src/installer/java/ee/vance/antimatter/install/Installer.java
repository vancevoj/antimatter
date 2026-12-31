package ee.vance.antimatter.install;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/** Double-click the jar: choose nothing, press Install. Written for old Java versions, so it opens everywhere. */
public final class Installer {
    private static final Color BACK = new Color(0x111111), BOX = new Color(0x1E1E1E), LINE = new Color(0x3A3A3A), DIM = new Color(0xA8A8A8);

    private Installer() {
    }

    private static Path addOn;

    /** Without a window: --install [folder] or --remove [folder]. An add-on's own jar opens this one with --addon jar in front. */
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
        System.setProperty("java.net.useSystemProxies", "true"); // school and office networks
        boolean remove = a.length > 0 && a[0].equals("--remove"), asked = remove || a.length > 0 && a[0].equals("--install");
        if (asked || NoWindow.needed()) {
            try {
                Setup setup = new Setup(asked && a.length > 1 ? Places.at(Paths.get(a[1]).toAbsolutePath().normalize()) : Places.find().get(0), self, about, new Setup.Progress() {
                    private String last = "";
                    @Override public void step(String text, int percent) {
                        if (!text.equals(last)) System.out.println(last = text);
                    }
                });
                setup.addOn = addOn;
                if (remove) setup.remove();
                else setup.run();
                String end = remove ? "Antimatter is removed. Your worlds and settings are still there." : setup.afterwards();
                if (asked) System.out.println(end);
                else NoWindow.tell(end);
                if (Setup.launcherOpen()) System.out.println("Restart the Minecraft Launcher, it was open.");
            } catch (Setup.Problem p) {
                if (asked) System.err.println(p.getMessage());
                else NoWindow.tell(p.getMessage());
                System.exit(1);
            }
            return;
        }
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() { window(about, self); }
        });
    }

    /** The logo: an add-on brings its own. */
    private static Image picture() throws Exception {
        if (addOn != null) {
            java.util.zip.ZipFile z = new java.util.zip.ZipFile(addOn.toFile());
            try {
                for (java.util.Enumeration<? extends java.util.zip.ZipEntry> all = z.entries(); all.hasMoreElements(); ) {
                    java.util.zip.ZipEntry e = all.nextElement();
                    if (e.getName().endsWith("-logo.png") && e.getName().indexOf('/') < 0) return ImageIO.read(z.getInputStream(e));
                }
            } finally {
                z.close();
            }
        }
        return ImageIO.read(Installer.class.getResource("/antimatter-icon-128.png"));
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

    /** One of the launchers found on this PC, or what the folder the player typed or picked turns out to be. */
    private static Place chosen(JTextField folder) {
        Path p = Paths.get(folder.getText().trim()).toAbsolutePath().normalize();
        for (Place x : Places.find()) if (x.folder.equals(p)) return x;
        return Places.at(p);
    }

    private static void window(final Properties about, final Path self) {
        final String name = "Antimatter " + about.getProperty("minecraft");
        final JFrame f = new JFrame(name);
        f.setBackground(BACK); // else white until the first picture, which takes a moment on a busy PC
        f.getRootPane().setBackground(BACK);
        f.getLayeredPane().setBackground(BACK);
        f.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        JPanel p = new JPanel();
        p.setBackground(BACK);
        p.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        try {
            ImageIO.setUseCache(false); // no temporary file for a picture this small
            Image icon = picture();
            f.setIconImage(icon);
            JLabel logo = new JLabel(new ImageIcon(icon.getScaledInstance(64, 64, Image.SCALE_SMOOTH)));
            logo.setAlignmentX(0);
            p.add(logo);
            p.add(Box.createVerticalStrut(14));
        } catch (Throwable withoutIcon) {
            // the text is enough
        }
        p.add(label(addOn == null ? name : "Antimatter Shaders for " + about.getProperty("minecraft"), 22f, Color.WHITE));
        p.add(Box.createVerticalStrut(4));
        p.add(label(addOn == null ? "Version " + about.getProperty("version") + ". No mod loader needed." : "Adds shader packs to " + name + ".", 14f, DIM));
        p.add(Box.createVerticalStrut(20));
        final java.util.List<Place> places = Places.find();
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
            launchers.setFocusable(false);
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
        final JButton change = button("Change", false), install = button("Install", true), remove = button("Remove", false);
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
        final JTextArea status = new JTextArea();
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
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttons.setOpaque(false);
        buttons.setAlignmentX(0);
        buttons.add(install);
        buttons.add(Box.createHorizontalStrut(8));
        buttons.add(remove);
        p.add(buttons);
        final Runnable look = new Runnable() { // Remove is only there when there is something to remove
            @Override public void run() {
                try {
                    Setup s = new Setup(chosen(folder), self, about, null);
                    String no = s.place.advice(s.minecraft);
                    remove.setVisible(addOn == null && s.removable());
                    install.setEnabled(no == null);
                    status.setText(no != null ? no : s.place.kind == Place.Kind.MOJANG ? "Close the Minecraft Launcher first, so it sees the new version afterwards." : "Antimatter becomes an instance of its own.");
                } catch (RuntimeException notAPath) {
                    remove.setVisible(false); // still being typed
                }
            }
        };
        launchers.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { folder.setText(places.get(launchers.getSelectedIndex()).folder.toString()); }
        });
        look.run();
        folder.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { look.run(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { look.run(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
        change.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                JFileChooser c = new JFileChooser(folder.getText());
                c.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                c.setFileHidingEnabled(false);
                if (c.showOpenDialog(f) == JFileChooser.APPROVE_OPTION) folder.setText(c.getSelectedFile().getPath());
            }
        });
        final class Work implements ActionListener {
            private boolean done, waiting;
            private volatile boolean goOn;
            @Override public void actionPerformed(ActionEvent e) {
                if (done) {
                    f.dispose();
                    System.exit(0);
                }
                if (waiting) {
                    goOn = true;
                    return;
                }
                final boolean away = e.getSource() == remove;
                install.setEnabled(false);
                change.setEnabled(false);
                folder.setEnabled(false);
                launchers.setEnabled(false);
                remove.setVisible(false);
                status.setForeground(DIM);
                bar.setValue(0);
                bar.setVisible(!away);
                new Thread("install") {
                    @Override public void run() {
                        String end;
                        boolean ok = false;
                        try {
                            Setup setup = new Setup(chosen(folder), self, about, new Setup.Progress() {
                                @Override public void step(final String text, final int percent) {
                                    SwingUtilities.invokeLater(new Runnable() {
                                        @Override public void run() { bar.setValue(percent); if (percent < 100) status.setText(text); }
                                    });
                                }
                            });
                            setup.addOn = addOn;
                            setup.patience = new Setup.Patience() {
                                @Override public boolean goOn(final String text) {
                                    SwingUtilities.invokeLater(new Runnable() {
                                        @Override public void run() {
                                            waiting = true;
                                            status.setForeground(Color.WHITE);
                                            status.setText(text);
                                            install.setText("Continue anyway");
                                            install.setEnabled(true);
                                        }
                                    });
                                    return goOn;
                                }
                            };
                            if (away) setup.remove();
                            else setup.run();
                            ok = true;
                            end = away ? "Antimatter is removed. Your worlds and settings are still there."
                                    : setup.afterwards();
                        } catch (Setup.Problem known) {
                            end = known.getMessage();
                        } catch (java.nio.file.InvalidPathException typed) {
                            end = "This is not a folder: " + folder.getText().trim();
                        } catch (Throwable t) {
                            t.printStackTrace();
                            end = "Something unexpected went wrong: " + t;
                        }
                        final String text = end;
                        final boolean fine = ok;
                        SwingUtilities.invokeLater(new Runnable() {
                            @Override public void run() {
                                done = fine;
                                waiting = goOn = false;
                                status.setForeground(Color.WHITE);
                                status.setText(text);
                                bar.setVisible(false);
                                install.setText(done ? "Close" : "Try again");
                                install.setEnabled(true);
                                change.setEnabled(!done);
                                folder.setEnabled(!done);
                                launchers.setEnabled(!done);
                            }
                        });
                    }
                }.start();
            }
        }
        Work work = new Work();
        install.addActionListener(work);
        remove.addActionListener(work);
        f.setContentPane(p);
        f.pack();
        f.setResizable(false);
        f.setLocationRelativeTo(null);
        f.setVisible(true);
    }
}
