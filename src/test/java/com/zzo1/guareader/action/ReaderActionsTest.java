package com.zzo1.guareader.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.DumbAware;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class ReaderActionsTest {
    @Test
    void allActionsAreDumbAwareAndUpdateOnBackgroundThread() {
        List<AnAction> actions = List.of(
                new ImportBookAction(),
                new OpenFanqieAction(),
                new NextPageAction(),
                new PreviousPageAction(),
                new ToggleInlayAction(),
                new ToggleToolWindowAction(),
                new ToggleFloatingAction(),
                new PanicHideAction()
        );
        for (AnAction action : actions) {
            assertInstanceOf(DumbAware.class, action, action.getClass().getSimpleName() + " should be DumbAware");
            assertEquals(
                    ActionUpdateThread.BGT,
                    action.getActionUpdateThread(),
                    action.getClass().getSimpleName() + " should update on BGT"
            );
        }
    }
}
