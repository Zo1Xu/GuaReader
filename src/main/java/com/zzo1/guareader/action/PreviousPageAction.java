package com.zzo1.guareader.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.zzo1.guareader.service.ReaderProjectService;
import com.zzo1.guareader.ui.inlay.InlayReaderManager;
import org.jetbrains.annotations.NotNull;

public final class PreviousPageAction extends DumbAwareAction {
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        if (project != null) {
            Editor editor = event.getData(CommonDataKeys.EDITOR);
            if (editor == null || !InlayReaderManager.getInstance(project).previousPage(editor)) {
                ReaderProjectService.getInstance(project).previousPage();
            }
        }
    }
}
