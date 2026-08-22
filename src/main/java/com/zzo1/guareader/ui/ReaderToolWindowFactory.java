package com.zzo1.guareader.ui;

import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import org.jetbrains.annotations.NotNull;

public final class ReaderToolWindowFactory implements ToolWindowFactory, DumbAware {
    public static final String TOOL_WINDOW_ID = "Terminal+";

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        TerminalReaderPanel panel = new TerminalReaderPanel(project);
        Content content = ContentFactory.getInstance().createContent(panel, "Terminal", false);
        content.setPreferredFocusableComponent(panel);
        content.setDisposer(panel);
        toolWindow.getContentManager().addContent(content);
    }
}
