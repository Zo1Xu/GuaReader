package com.zzo1.guareader.ui;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.colors.EditorColorsListener;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.ToolWindowType;
import com.intellij.openapi.wm.ex.ToolWindowManagerListener;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import com.zzo1.guareader.service.ChapterAnchor;
import com.zzo1.guareader.service.LibraryItem;
import com.zzo1.guareader.service.ReaderAppearance;
import com.zzo1.guareader.service.ReaderListener;
import com.zzo1.guareader.service.ReaderProjectService;
import com.zzo1.guareader.service.ReaderSnapshot;
import com.zzo1.guareader.settings.ReaderSettingsConfigurable;
import com.zzo1.guareader.ui.inlay.InlayReaderManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;

public final class TerminalReaderPanel extends JBPanel<TerminalReaderPanel> implements Disposable {
    private static final String DECOY_OUTPUT = """
            PS D:\\workspace> .\\gradlew.bat test

            > Task :compileJava UP-TO-DATE
            > Task :processResources
            > Task :classes
            > Task :test

            BUILD SUCCESSFUL in 3s
            4 actionable tasks: 3 executed, 1 up-to-date

            PS D:\\workspace> _
            """;

    private final Project project;
    private final ReaderProjectService service;
    private final ReaderTextPane output = new ReaderTextPane();
    private final JBLabel onlineNotice = new JBLabel();
    private final JBLabel sessionLabel = new JBLabel();
    private final JBLabel statusLabel = new JBLabel();
    private final JBLabel progressLabel = new JBLabel();
    private final JBTextField pageNumberField = new JBTextField();
    private final JBLabel pageCountLabel = new JBLabel();
    private final CardLayout statusCardLayout = new CardLayout();
    private final JPanel statusCards = new JBPanel<>(statusCardLayout);
    private final JButton floatButton = compactButton("Float", "Toggle floating window mode");
    private final ReaderListener listener = this::scheduleRender;

    private static final String STATUS_MESSAGE_CARD = "message";
    private static final String STATUS_PAGE_CARD = "page";

    public TerminalReaderPanel(Project project) {
        super(new BorderLayout());
        this.project = project;
        this.service = ReaderProjectService.getInstance(project);

        setBorder(JBUI.Borders.empty(8));
        add(createHeader(), BorderLayout.NORTH);
        add(createOutput(), BorderLayout.CENTER);
        add(createStatus(), BorderLayout.SOUTH);
        bindFocusedShortcuts();

        service.addListener(listener);
        ApplicationManager.getApplication().getMessageBus().connect(this).subscribe(
                EditorColorsManager.TOPIC,
                new EditorColorsListener() {
                    @Override
                    public void globalSchemeChange(@Nullable EditorColorsScheme scheme) {
                        scheduleRender();
                    }
                }
        );
        project.getMessageBus().connect(this).subscribe(
                ToolWindowManagerListener.TOPIC,
                new ToolWindowManagerListener() {
                    @Override
                    public void stateChanged(@NotNull ToolWindowManager toolWindowManager) {
                        updateFloatButton(toolWindowManager.getToolWindow(ReaderToolWindowFactory.TOOL_WINDOW_ID));
                    }
                }
        );
        render();
    }

    private JPanel createHeader() {
        JPanel header = new JBPanel<>(new BorderLayout());
        header.setBorder(JBUI.Borders.emptyBottom(6));
        sessionLabel.setText("$ gua-reader --follow");
        sessionLabel.getAccessibleContext().setAccessibleName("Reader session");
        header.add(sessionLabel, BorderLayout.WEST);

        JPanel controls = new JBPanel<>(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton open = compactButton("Open", "Import a TXT or EPUB e-book");
        open.addActionListener(event -> ReaderImportSupport.chooseAndImport(project));
        JButton library = compactButton("Library", "Recent local books, chapters, and library cleanup");
        library.addActionListener(event -> showLibraryMenu(library));
        JButton previous = compactButton("Prev", "Previous page");
        previous.addActionListener(event -> service.previousPage());
        JButton next = compactButton("Next", "Next page");
        next.addActionListener(event -> service.nextPage());
        JButton inlay = compactButton("Inlay", "Show or hide the reader between code lines");
        inlay.addActionListener(event -> {
            var editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
            if (editor != null) {
                InlayReaderManager.getInstance(project).toggleAtCaret(editor);
            }
        });
        floatButton.addActionListener(event -> toggleFloating());
        JButton settings = compactButton("Settings", "Change reader font and colors");
        settings.addActionListener(event -> ShowSettingsUtil.getInstance()
                .showSettingsDialog(project, ReaderSettingsConfigurable.class));

        JButton fanqie = compactButton("番茄", "打开番茄小说、目录和最近阅读");
        fanqie.addActionListener(event -> FanqieReaderSupport.showMenu(project, fanqie));
        controls.add(open);
        controls.add(library);
        controls.add(fanqie);
        controls.add(previous);
        controls.add(next);
        controls.add(inlay);
        controls.add(floatButton);
        controls.add(settings);
        header.add(controls, BorderLayout.EAST);
        onlineNotice.setCopyable(true);
        header.add(onlineNotice, BorderLayout.SOUTH);
        return header;
    }

    private JBScrollPane createOutput() {
        output.setEditable(false);
        output.setMargin(JBUI.insets(12));
        output.setBorder(BorderFactory.createEmptyBorder());
        output.getAccessibleContext().setAccessibleName("E-book page");
        output.getAccessibleContext().setAccessibleDescription("Current e-book page rendered as terminal output");

        JBScrollPane scrollPane = new JBScrollPane(output);
        scrollPane.setBorder(JBUI.Borders.customLine(JBColor.border(), 1));
        scrollPane.setPreferredSize(new Dimension(JBUI.scale(640), JBUI.scale(220)));
        return scrollPane;
    }

    private JPanel createStatus() {
        JPanel status = new JBPanel<>();
        status.setLayout(new BoxLayout(status, BoxLayout.X_AXIS));
        status.setBorder(JBUI.Borders.emptyTop(6));
        status.add(new JBLabel("Gradle Daemon"));
        status.add(Box.createHorizontalGlue());

        JPanel pageStatus = new JBPanel<>(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        pageNumberField.setColumns(1);
        pageNumberField.setHorizontalAlignment(SwingConstants.RIGHT);
        pageNumberField.setBorder(JBUI.Borders.empty(0, 2));
        pageNumberField.setOpaque(false);
        pageNumberField.setToolTipText("Enter a page number and press Enter");
        pageNumberField.getAccessibleContext().setAccessibleName("Current page number");
        pageNumberField.getAccessibleContext().setAccessibleDescription("Enter a page number and press Enter to jump");
        pageNumberField.addActionListener(event -> submitPageNumber());
        pageNumberField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent event) {
                SwingUtilities.invokeLater(pageNumberField::selectAll);
            }
        });
        pageNumberField.getInputMap(JComponent.WHEN_FOCUSED).put(
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                "reader.cancelPageJump"
        );
        pageNumberField.getActionMap().put("reader.cancelPageJump", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                restorePageNumber();
            }
        });
        pageStatus.add(progressLabel);
        pageStatus.add(pageNumberField);
        pageStatus.add(pageCountLabel);

        statusCards.add(statusLabel, STATUS_MESSAGE_CARD);
        statusCards.add(pageStatus, STATUS_PAGE_CARD);
        status.add(statusCards);
        return status;
    }

    private void submitPageNumber() {
        ReaderSnapshot snapshot = service.snapshot();
        if (!snapshot.hasBook() || snapshot.decoyMode()) {
            restorePageNumber();
            return;
        }
        try {
            int pageNumber = Integer.parseInt(pageNumberField.getText().trim());
            if (!service.goToPage(pageNumber)) {
                rejectPageNumber(snapshot.pageCount());
            }
        } catch (NumberFormatException ignored) {
            rejectPageNumber(snapshot.pageCount());
        }
    }

    private void rejectPageNumber(int pageCount) {
        Toolkit.getDefaultToolkit().beep();
        pageNumberField.setToolTipText("Page number must be between 1 and " + pageCount);
        pageNumberField.selectAll();
    }

    private void restorePageNumber() {
        ReaderSnapshot snapshot = service.snapshot();
        if (snapshot.hasBook()) {
            pageNumberField.setText(Integer.toString(snapshot.pageNumber()));
            pageNumberField.selectAll();
        }
    }

    private void toggleFloating() {
        ToolWindow toolWindow = ToolWindowManager.getInstance(project).getToolWindow(ReaderToolWindowFactory.TOOL_WINDOW_ID);
        if (toolWindow == null) {
            return;
        }
        ToolWindowType nextType = toolWindow.getType() == ToolWindowType.FLOATING
                ? ToolWindowType.DOCKED
                : ToolWindowType.FLOATING;
        toolWindow.setType(nextType, null);
        if (!toolWindow.isVisible()) {
            toolWindow.show(null);
        }
        render();
    }

    private void scheduleRender() {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) {
                render();
            }
        });
    }

    private void render() {
        ReaderSnapshot snapshot = service.snapshot();
        applyAppearance(service.appearance(), snapshot);

        ToolWindow window = ToolWindowManager.getInstance(project).getToolWindow(ReaderToolWindowFactory.TOOL_WINDOW_ID);
        updateFloatButton(window);

        if (snapshot.decoyMode()) {
            sessionLabel.setText("$ ./gradlew test --console=plain");
            output.setText(DECOY_OUTPUT);
            statusLabel.setText("process finished with exit code 0");
            statusCardLayout.show(statusCards, STATUS_MESSAGE_CARD);
        } else if (!snapshot.hasBook()) {
            sessionLabel.setText("$ gua-reader --open <book.txt|book.epub>");
            String error = snapshot.errorMessage() == null ? "" : "\n\n[ERROR] " + snapshot.errorMessage();
            output.setText("GuaReader\n\n" + snapshot.content() + error + "\n\n$ _");
            statusLabel.setText("no active book");
            statusCardLayout.show(statusCards, STATUS_MESSAGE_CARD);
        } else {
            sessionLabel.setText("$ ./gradlew build");
            output.setText(TerminalTranscriptFormatter.format(snapshot));
            progressLabel.setText(String.format("%5.1f%%  ·  ", snapshot.progress()));
            pageNumberField.setColumns(Math.max(1, Integer.toString(snapshot.pageCount()).length()));
            pageNumberField.setText(Integer.toString(snapshot.pageNumber()));
            pageNumberField.setToolTipText("Enter a page number from 1 to " + snapshot.pageCount() + " and press Enter");
            pageCountLabel.setText(" / " + snapshot.pageCount());
            statusCardLayout.show(statusCards, STATUS_PAGE_CARD);
        }
        output.applyChapterFont(snapshot.decoyMode() ? null : snapshot.contentFont());
        onlineNotice.setText(snapshot.decoyMode() ? "" : java.util.Objects.requireNonNullElse(snapshot.errorMessage(), ""));
        onlineNotice.setVisible(!onlineNotice.getText().isBlank());
        output.setCaretPosition(0);
    }

    private void applyAppearance(ReaderAppearance appearance, ReaderSnapshot snapshot) {
        EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
        String family = appearance.followIdeTheme() ? scheme.getEditorFontName() : appearance.fontFamily();
        int size = appearance.followIdeTheme() ? scheme.getEditorFontSize() : appearance.fontSize();
        int style = (appearance.bold() ? Font.BOLD : Font.PLAIN) | (appearance.italic() ? Font.ITALIC : Font.PLAIN);
        String sample = snapshot.bookTitle() + '\n' + snapshot.chapterTitle() + '\n' + snapshot.content();
        output.setFont(ReaderFontResolver.resolve(family, style, size,
                com.zzo1.guareader.fanqie.FanqieFont.withoutPrivateGlyphs(sample)));
        output.setForeground(appearance.followIdeTheme() ? scheme.getDefaultForeground() : color(appearance.foregroundHex(), scheme.getDefaultForeground()));
        output.setBackground(appearance.followIdeTheme() ? scheme.getDefaultBackground() : color(appearance.backgroundHex(), scheme.getDefaultBackground()));
        output.setCaretColor(output.getForeground());
    }

    private void updateFloatButton(@Nullable ToolWindow window) {
        floatButton.setText(window != null && window.getType() == ToolWindowType.FLOATING ? "Dock" : "Float");
    }

    private void showLibraryMenu(JComponent anchor) {
        JPopupMenu menu = new JPopupMenu();

        JMenuItem recentLocal = new JMenuItem("最近本地书籍…");
        recentLocal.addActionListener(event -> {
            java.util.List<LibraryItem> localBooks = service.library().stream()
                    .filter(item -> !item.id().startsWith("fanqie:"))
                    .toList();
            if (localBooks.isEmpty()) {
                Messages.showInfoMessage(project, "还没有本地 TXT/EPUB 阅读记录。", "GuaReader");
                return;
            }
            JBPopupFactory.getInstance()
                    .createPopupChooserBuilder(localBooks)
                    .setTitle("最近阅读的本地书籍")
                    .setItemChosenCallback(item -> service.activateById(item.id()))
                    .createPopup()
                    .showInFocusCenter();
        });
        menu.add(recentLocal);

        java.util.List<ChapterAnchor> localChapters = service.chapters();
        JMenuItem chaptersItem = new JMenuItem("章节目录…");
        chaptersItem.setEnabled(!localChapters.isEmpty());
        chaptersItem.addActionListener(event -> JBPopupFactory.getInstance()
                .createPopupChooserBuilder(localChapters)
                .setTitle("本地书籍目录")
                .setItemChosenCallback(anchorItem -> service.goToPage(anchorItem.firstPageNumber()))
                .createPopup()
                .showInFocusCenter());
        menu.add(chaptersItem);

        java.util.List<LibraryItem> allItems = service.library();
        menu.addSeparator();
        JMenuItem removeItem = new JMenuItem("从书库移除记录…");
        removeItem.setEnabled(!allItems.isEmpty());
        removeItem.addActionListener(event -> JBPopupFactory.getInstance()
                .createPopupChooserBuilder(allItems)
                .setTitle("选择要移除的阅读记录")
                .setItemChosenCallback(item -> service.removeLibraryItem(item.id()))
                .createPopup()
                .showInFocusCenter());
        menu.add(removeItem);

        menu.show(anchor, 0, anchor.getHeight());
    }

    private static Color color(String hex, Color fallback) {
        try {
            return Color.decode(hex);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static JButton compactButton(String text, String tooltip) {
        JButton button = new JButton(text);
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.setMargin(JBUI.insets(2, 8));
        button.getAccessibleContext().setAccessibleName(tooltip);
        return button;
    }

    private void bindFocusedShortcuts() {
        bindFocusedShortcut("reader.nextPage", KeyStroke.getKeyStroke(KeyEvent.VK_J, InputEvent.ALT_DOWN_MASK), service::nextPage);
        bindFocusedShortcut("reader.previousPage", KeyStroke.getKeyStroke(KeyEvent.VK_K, InputEvent.ALT_DOWN_MASK), service::previousPage);
        bindFocusedShortcut(
                "reader.nextPage.simple",
                KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_DOWN, InputEvent.ALT_DOWN_MASK),
                service::nextPage
        );
        bindFocusedShortcut(
                "reader.previousPage.simple",
                KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_UP, InputEvent.ALT_DOWN_MASK),
                service::previousPage
        );
    }

    private void bindFocusedShortcut(String actionId, KeyStroke shortcut, Runnable action) {
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(shortcut, actionId);
        getActionMap().put(actionId, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                action.run();
            }
        });
    }

    @Override
    public void dispose() {
        service.removeListener(listener);
    }
}
