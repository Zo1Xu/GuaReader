package com.zzo1.guareader.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.ToolWindowType;
import com.zzo1.guareader.ui.ReaderToolWindowFactory;
import org.jetbrains.annotations.NotNull;

public final class ToggleFloatingAction extends DumbAwareAction {
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        if (project == null) {
            return;
        }
        ToolWindow window = ToolWindowManager.getInstance(project).getToolWindow(ReaderToolWindowFactory.TOOL_WINDOW_ID);
        if (window == null) {
            return;
        }
        ToolWindowType next = window.getType() == ToolWindowType.FLOATING ? ToolWindowType.DOCKED : ToolWindowType.FLOATING;
        window.setType(next, null);
        window.show(null);
    }
}

