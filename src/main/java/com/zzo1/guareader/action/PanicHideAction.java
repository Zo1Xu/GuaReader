package com.zzo1.guareader.action;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.Project;
import com.zzo1.guareader.service.ReaderProjectService;
import org.jetbrains.annotations.NotNull;

public final class PanicHideAction extends AnAction {
    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        if (project != null) {
            ReaderProjectService.getInstance(project).toggleDecoyMode();
        }
    }
}
