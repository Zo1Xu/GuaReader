package com.zzo1.guareader.settings;

import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.project.Project;
import com.intellij.ui.ColorPanel;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import com.zzo1.guareader.service.ReaderAppearance;
import com.zzo1.guareader.service.ReaderProjectService;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Locale;
import java.util.Objects;

public final class ReaderSettingsConfigurable implements SearchableConfigurable {
    private final ReaderProjectService service;

    private JPanel panel;
    private JBCheckBox followTheme;
    private JComboBox<String> fontFamily;
    private JSpinner fontSize;
    private JSpinner inlayLines;
    private JSpinner inlayMinChars;
    private JSpinner inlayMaxChars;
    private JBTextField foreground;
    private JBTextField background;
    private ColorPanel foregroundPicker;
    private ColorPanel backgroundPicker;
    private JBCheckBox bold;
    private JBCheckBox italic;
    private boolean syncingColor;

    public ReaderSettingsConfigurable(Project project) {
        service = ReaderProjectService.getInstance(project);
    }

    @Override
    public @NotNull String getId() {
        return "com.zzo1.guareader.settings";
    }

    @Override
    public @Nls(capitalization = Nls.Capitalization.Title) String getDisplayName() {
        return "GuaReader";
    }

    @Override
    public @Nullable JComponent createComponent() {
        panel = new JPanel(new GridBagLayout());
        panel.setBorder(JBUI.Borders.empty(12));
        followTheme = new JBCheckBox("Follow IDE editor theme in Terminal+");
        fontFamily = new JComboBox<>(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        fontFamily.setEditable(true);
        fontSize = new JSpinner(new SpinnerNumberModel(14, 9, 36, 1));
        inlayLines = new JSpinner(new SpinnerNumberModel(3, 1, 8, 1));
        inlayMinChars = new JSpinner(new SpinnerNumberModel(28, 8, 120, 1));
        inlayMaxChars = new JSpinner(new SpinnerNumberModel(42, 8, 120, 1));
        foreground = new JBTextField();
        background = new JBTextField();
        foregroundPicker = createColorPicker(foreground);
        backgroundPicker = createColorPicker(background);
        bold = new JBCheckBox("Bold");
        italic = new JBCheckBox("Italic");

        int row = 0;
        addFullRow(panel, followTheme, row++);
        addRow(panel, "Font family", fontFamily, row++);
        addRow(panel, "Font size", fontSize, row++);
        addRow(panel, "Reading lines per page", inlayLines, row++);
        addRow(panel, "Minimum characters per line", inlayMinChars, row++);
        addRow(panel, "Maximum characters per line", inlayMaxChars, row++);
        addFullRow(panel, new JBLabel("Terminal+ and code-line comments share the same page and pagination settings."), row++);
        addFullRow(panel, new JBLabel("Inlay text always follows the comment style at the caret line."), row++);
        addRow(panel, "Text color", colorRow(foregroundPicker, foreground), row++);
        addRow(panel, "Background color", colorRow(backgroundPicker, background), row++);
        addFullRow(panel, bold, row++);
        addFullRow(panel, italic, row++);

        GridBagConstraints filler = constraints(0, row);
        filler.weighty = 1;
        panel.add(new JPanel(), filler);

        followTheme.addActionListener(event -> updateCustomColorEnabled());
        reset();
        return panel;
    }

    @Override
    public boolean isModified() {
        ReaderAppearance current = service.appearance();
        return followTheme.isSelected() != current.followIdeTheme()
                || !Objects.equals(fontFamily.getSelectedItem(), current.fontFamily())
                || ((Number) fontSize.getValue()).intValue() != current.fontSize()
                || ((Number) inlayLines.getValue()).intValue() != current.inlayMaxLines()
                || ((Number) inlayMinChars.getValue()).intValue() != current.inlayMinCharsPerLine()
                || ((Number) inlayMaxChars.getValue()).intValue() != current.inlayMaxCharsPerLine()
                || !foreground.getText().strip().equalsIgnoreCase(current.foregroundHex())
                || !background.getText().strip().equalsIgnoreCase(current.backgroundHex())
                || bold.isSelected() != current.bold()
                || italic.isSelected() != current.italic();
    }

    @Override
    public void apply() throws ConfigurationException {
        requireColor(foreground.getText(), "Text color");
        requireColor(background.getText(), "Background color");
        int minimumCharacters = ((Number) inlayMinChars.getValue()).intValue();
        int maximumCharacters = ((Number) inlayMaxChars.getValue()).intValue();
        if (minimumCharacters > maximumCharacters) {
            throw new ConfigurationException("Minimum characters per line cannot exceed the maximum");
        }
        String family = Objects.toString(fontFamily.getSelectedItem(), "JetBrains Mono");
        ReaderAppearance appearance = new ReaderAppearance(
                followTheme.isSelected(),
                family,
                ((Number) fontSize.getValue()).intValue(),
                foreground.getText(),
                background.getText(),
                bold.isSelected(),
                italic.isSelected(),
                ((Number) inlayLines.getValue()).intValue(),
                minimumCharacters,
                maximumCharacters
        );
        service.applySettings(appearance);
        reset();
    }

    @Override
    public void reset() {
        if (panel == null) {
            return;
        }
        ReaderAppearance current = service.appearance();
        followTheme.setSelected(current.followIdeTheme());
        fontFamily.setSelectedItem(current.fontFamily());
        fontSize.setValue(current.fontSize());
        inlayLines.setValue(current.inlayMaxLines());
        inlayMinChars.setValue(current.inlayMinCharsPerLine());
        inlayMaxChars.setValue(current.inlayMaxCharsPerLine());
        foreground.setText(current.foregroundHex());
        background.setText(current.backgroundHex());
        syncPickerFromField(foreground, foregroundPicker);
        syncPickerFromField(background, backgroundPicker);
        bold.setSelected(current.bold());
        italic.setSelected(current.italic());
        updateCustomColorEnabled();
    }

    @Override
    public void disposeUIResources() {
        panel = null;
        followTheme = null;
        fontFamily = null;
        fontSize = null;
        inlayLines = null;
        inlayMinChars = null;
        inlayMaxChars = null;
        foreground = null;
        background = null;
        foregroundPicker = null;
        backgroundPicker = null;
        bold = null;
        italic = null;
    }

    private void updateCustomColorEnabled() {
        boolean enabled = !followTheme.isSelected();
        fontFamily.setEnabled(enabled);
        fontSize.setEnabled(enabled);
        foreground.setEnabled(enabled);
        background.setEnabled(enabled);
        foregroundPicker.setEnabled(enabled);
        backgroundPicker.setEnabled(enabled);
    }

    private ColorPanel createColorPicker(JBTextField field) {
        ColorPanel picker = new ColorPanel();
        picker.setSupportTransparency(false);
        picker.addActionListener(event -> {
            if (syncingColor) {
                return;
            }
            Color selected = picker.getSelectedColor();
            if (selected != null) {
                syncingColor = true;
                try {
                    field.setText(String.format(Locale.ROOT, "#%02X%02X%02X",
                            selected.getRed(), selected.getGreen(), selected.getBlue()));
                } finally {
                    syncingColor = false;
                }
            }
        });
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                syncPickerFromField(field, picker);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                syncPickerFromField(field, picker);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                syncPickerFromField(field, picker);
            }
        });
        return picker;
    }

    private void syncPickerFromField(JBTextField field, ColorPanel picker) {
        if (syncingColor || field == null || picker == null) {
            return;
        }
        String text = field.getText().strip();
        if (!text.matches("#?[0-9a-fA-F]{6}")) {
            return;
        }
        String hex = text.startsWith("#") ? text : "#" + text;
        syncingColor = true;
        try {
            picker.setSelectedColor(Color.decode(hex));
        } catch (NumberFormatException ignored) {
        } finally {
            syncingColor = false;
        }
    }

    private static JPanel colorRow(ColorPanel picker, JBTextField field) {
        JPanel container = new JPanel(new BorderLayout(6, 0));
        container.add(picker, BorderLayout.WEST);
        container.add(field, BorderLayout.CENTER);
        return container;
    }

    private static void requireColor(String value, String field) throws ConfigurationException {
        if (!value.strip().matches("#?[0-9a-fA-F]{6}")) {
            throw new ConfigurationException(field + " must be a six-digit hex color, for example #A9B7C6");
        }
    }

    private static void addRow(JPanel panel, String label, JComponent component, int row) {
        GridBagConstraints left = constraints(0, row);
        left.anchor = GridBagConstraints.WEST;
        panel.add(new JBLabel(label), left);

        GridBagConstraints right = constraints(1, row);
        right.weightx = 1;
        right.fill = GridBagConstraints.HORIZONTAL;
        panel.add(component, right);
    }

    private static void addFullRow(JPanel panel, JComponent component, int row) {
        GridBagConstraints constraints = constraints(0, row);
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        panel.add(component, constraints);
    }

    private static GridBagConstraints constraints(int x, int y) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = x;
        constraints.gridy = y;
        constraints.insets = new Insets(4, 4, 4, 8);
        constraints.anchor = GridBagConstraints.NORTHWEST;
        return constraints;
    }
}
