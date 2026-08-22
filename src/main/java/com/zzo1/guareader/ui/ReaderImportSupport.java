package com.zzo1.guareader.ui;

import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.zzo1.guareader.service.ReaderProjectService;

import java.util.Locale;

public final class ReaderImportSupport {
    private ReaderImportSupport() {
    }

    public static void chooseAndImport(Project project) {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(true, false, false, false, false, false)
                .withTitle("Import e-book")
                .withDescription("Choose a TXT or EPUB file")
                .withFileFilter(ReaderImportSupport::isSupported);
        VirtualFile selected = FileChooser.chooseFile(descriptor, project, null);
        if (selected == null) {
            return;
        }

        try {
            ProgressManager.getInstance().runProcessWithProgressSynchronously(
                    () -> ReaderProjectService.getInstance(project)
                            .importBook(VfsUtilCore.virtualToIoFile(selected).toPath()),
                    "Importing " + selected.getName(),
                    true,
                    project
            );
        } catch (Exception exception) {
            Messages.showErrorDialog(project, exception.getMessage(), "GuaReader Import Failed");
        }
    }

    private static boolean isSupported(VirtualFile file) {
        if (file.isDirectory()) {
            return true;
        }
        String extension = file.getExtension();
        if (extension == null) {
            return false;
        }
        String normalized = extension.toLowerCase(Locale.ROOT);
        return normalized.equals("txt") || normalized.equals("epub");
    }
}

