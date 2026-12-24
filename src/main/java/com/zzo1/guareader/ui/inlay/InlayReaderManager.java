package com.zzo1.guareader.ui.inlay;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.colors.EditorColorsListener;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.event.EditorFactoryEvent;
import com.intellij.openapi.editor.event.EditorFactoryListener;
import com.intellij.openapi.editor.event.EditorMouseEvent;
import com.intellij.openapi.editor.event.EditorMouseListener;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.zzo1.guareader.service.ReaderListener;
import com.zzo1.guareader.service.ReaderProjectService;
import com.zzo1.guareader.service.ReaderSnapshot;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Service(Service.Level.PROJECT)
public final class InlayReaderManager implements Disposable {
    private final Project project;
    private final ReaderProjectService service;
    private final Map<Editor, Placement> placements = new LinkedHashMap<>();
    private final Set<Editor> mouseListenerEditors = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ReaderListener listener = this::scheduleRefresh;
    private final EditorMouseListener mouseListener = new EditorMouseListener() {
        @Override
        public void mouseClicked(@NotNull EditorMouseEvent event) {
            navigateFromInlay(event);
        }
    };

    public InlayReaderManager(Project project) {
        this.project = project;
        this.service = ReaderProjectService.getInstance(project);
        service.addListener(listener);
        ApplicationManager.getApplication().getMessageBus().connect(this).subscribe(
                EditorColorsManager.TOPIC,
                new EditorColorsListener() {
                    @Override
                    public void globalSchemeChange(@Nullable EditorColorsScheme scheme) {
                        scheduleStyleRefresh();
                    }
                }
        );
        EditorFactory.getInstance().addEditorFactoryListener(new EditorFactoryListener() {
            @Override
            public void editorReleased(@NotNull EditorFactoryEvent event) {
                remove(event.getEditor());
            }
        }, this);
    }

    public static InlayReaderManager getInstance(Project project) {
        return project.getService(InlayReaderManager.class);
    }

    public void toggleAtCaret(Editor editor) {
        Placement existing = placements.remove(editor);
        if (existing != null) {
            disposeInlay(existing.inlay());
            removeMouseListener(editor);
            return;
        }

        ReaderSnapshot snapshot = service.inlaySnapshot();
        if (!snapshot.hasBook()) {
            Messages.showInfoMessage(project, "请先在 Terminal+ 中导入 TXT/EPUB，或通过“番茄”打开小说。", "GuaReader");
            return;
        }
        if (snapshot.decoyMode()) {
            return;
        }

        int line = editor.getCaretModel().getLogicalPosition().line;
        int safeLine = Math.clamp(line, 0, Math.max(0, editor.getDocument().getLineCount() - 1));
        int offset = editor.getDocument().getLineEndOffset(safeLine);
        Placement placement = createPlacement(editor, offset, snapshot);
        if (placement != null) {
            placements.put(editor, placement);
            addMouseListener(editor);
        }
    }

    private Placement createPlacement(Editor editor, int requestedOffset, ReaderSnapshot snapshot) {
        int offset = Math.clamp(requestedOffset, 0, editor.getDocument().getTextLength());
        InlayReaderRenderer renderer = new InlayReaderRenderer(
                editor,
                offset,
                snapshot
        );
        Inlay<?> inlay = editor.getInlayModel().addBlockElement(
                offset,
                true,
                false,
                0,
                renderer
        );
        return inlay == null ? null : new Placement(inlay, renderer);
    }

    private void scheduleRefresh() {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) {
                refreshAll(false);
            }
        });
    }

    private void scheduleStyleRefresh() {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) {
                refreshAll(true);
            }
        });
    }

    private void refreshAll(boolean refreshStyle) {
        ReaderSnapshot snapshot = service.inlaySnapshot();
        if (snapshot.decoyMode() || !snapshot.hasBook()) {
            clearAll();
            return;
        }

        Map<Editor, Placement> refreshed = new LinkedHashMap<>();
        for (Map.Entry<Editor, Placement> entry : placements.entrySet()) {
            Editor editor = entry.getKey();
            Placement placement = entry.getValue();
            if (editor.isDisposed()) {
                removeMouseListener(editor);
                continue;
            }
            Inlay<?> inlay = placement.inlay();
            if (inlay.isValid()) {
                if (refreshStyle) {
                    placement.renderer().refreshStyle(inlay.getOffset());
                }
                placement.renderer().updateSnapshot(snapshot);
                inlay.update();
                refreshed.put(editor, placement);
                continue;
            }
            int offset = inlay.getOffset();
            disposeInlay(inlay);
            Placement replacement = createPlacement(editor, offset, snapshot);
            if (replacement != null) {
                refreshed.put(editor, replacement);
            } else {
                removeMouseListener(editor);
            }
        }
        placements.clear();
        placements.putAll(refreshed);
    }

    private void remove(Editor editor) {
        Placement placement = placements.remove(editor);
        if (placement != null) {
            disposeInlay(placement.inlay());
        }
        removeMouseListener(editor);
    }

    private void clearAll() {
        placements.values().forEach(placement -> disposeInlay(placement.inlay()));
        placements.clear();
        for (Editor editor : Set.copyOf(mouseListenerEditors)) {
            removeMouseListener(editor);
        }
    }

    private void navigateFromInlay(EditorMouseEvent event) {
        if (event.getMouseEvent().getButton() != MouseEvent.BUTTON1) {
            return;
        }
        Placement placement = placements.get(event.getEditor());
        if (placement == null || !placement.inlay().isValid()) {
            return;
        }
        Rectangle bounds = placement.inlay().getBounds();
        if (bounds == null || !bounds.contains(event.getMouseEvent().getPoint())) {
            return;
        }
        InlayReaderRenderer.Navigation navigation = placement.renderer().navigationAt(
                event.getMouseEvent().getPoint(),
                bounds
        );
        if (navigation == InlayReaderRenderer.Navigation.PREVIOUS) {
            service.previousInlayPage();
            event.consume();
        } else if (navigation == InlayReaderRenderer.Navigation.NEXT) {
            service.nextInlayPage();
            event.consume();
        }
    }

    public boolean hasInlay(Editor editor) {
        return placements.containsKey(editor);
    }

    public boolean nextPage(Editor editor) {
        if (!hasInlay(editor)) {
            return false;
        }
        service.nextInlayPage();
        return true;
    }

    public boolean previousPage(Editor editor) {
        if (!hasInlay(editor)) {
            return false;
        }
        service.previousInlayPage();
        return true;
    }

    private void addMouseListener(Editor editor) {
        if (mouseListenerEditors.add(editor)) {
            editor.addEditorMouseListener(mouseListener);
        }
    }

    private void removeMouseListener(Editor editor) {
        if (mouseListenerEditors.remove(editor) && !editor.isDisposed()) {
            editor.removeEditorMouseListener(mouseListener);
        }
    }

    private static void disposeInlay(Inlay<?> inlay) {
        if (inlay != null && inlay.isValid()) {
            inlay.dispose();
        }
    }

    @Override
    public void dispose() {
        service.removeListener(listener);
        clearAll();
    }

    private record Placement(Inlay<?> inlay, InlayReaderRenderer renderer) {
    }
}
