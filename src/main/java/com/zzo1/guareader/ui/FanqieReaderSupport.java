package com.zzo1.guareader.ui;

import com.intellij.ide.BrowserUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.wm.ToolWindowManager;
import com.zzo1.guareader.fanqie.FanqieClient;
import com.zzo1.guareader.fanqie.FanqieInput;
import com.zzo1.guareader.fanqie.FanqieReaderController;
import com.zzo1.guareader.service.ReaderProjectService;

import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

public final class FanqieReaderSupport {
    private FanqieReaderSupport() {
    }

    public static void open(Project project) {
        String input = Messages.showInputDialog(project, "输入番茄小说书籍 ID、详情页链接或章节链接：",
                "打开番茄小说", Messages.getQuestionIcon());
        if (input == null) return;
        try {
            FanqieInput.parse(input);
            FanqieReaderController.getInstance(project).open(input);
            var window = ToolWindowManager.getInstance(project).getToolWindow(ReaderToolWindowFactory.TOOL_WINDOW_ID);
            if (window != null) window.show();
        } catch (IllegalArgumentException exception) {
            Messages.showErrorDialog(project, exception.getMessage(), "番茄小说");
        }
    }

    public static void showMenu(Project project, JComponent anchor) {
        var service = ReaderProjectService.getInstance(project);
        var controller = FanqieReaderController.getInstance(project);
        var chapter = service.fanqieChapter();
        JPopupMenu menu = new JPopupMenu();
        item(menu, "通过 ID / 链接打开…", () -> open(project));
        item(menu, "最近阅读…", () -> {
            var recent = service.library().stream().filter(row -> row.id().startsWith("fanqie:")).toList();
            if (recent.isEmpty()) {
                Messages.showInfoMessage(project, "还没有番茄小说阅读记录。", "番茄小说");
            } else {
                JBPopupFactory.getInstance().createPopupChooserBuilder(recent).setTitle("最近阅读的番茄小说")
                        .setItemChosenCallback(row -> service.activateById(row.id())).createPopup().showInFocusCenter();
            }
        });
        if (chapter != null) {
            item(menu, "章节目录…", () -> controller.catalog(chapter.bookId(), book ->
                    JBPopupFactory.getInstance().createPopupChooserBuilder(book.chapters()).setTitle(book.title())
                            .setItemChosenCallback(row -> controller.openChapter(row.id(), 0))
                            .createPopup().showInFocusCenter()));
            item(menu, "上一章", () -> controller.navigate(chapter.previousId(), 0)).setEnabled(!chapter.previousId().isBlank());
            item(menu, "下一章", () -> controller.navigate(chapter.nextId(), 0)).setEnabled(!chapter.nextId().isBlank());
            item(menu, "重新加载本章", () -> controller.reloadChapter(chapter.id(), ReaderProjectService.RESTORE_PAGE));
        }
        menu.addSeparator();
        item(menu, "在浏览器打开番茄官网", () -> BrowserUtil.browse(FanqieClient.BASE));
        item(menu, "导入官网 Cookie（高级）…", () -> {
            String cookie = Messages.showPasswordDialog(project,
                    "仅输入你自己的番茄官网 Cookie 请求头。验证后保存至 IDEA Password Safe。\n"
                            + "此版本暂未接入扫码登录；官网账号权限决定可读范围。", "番茄官网登录状态", Messages.getQuestionIcon());
            if (cookie == null) return;
            try {
                controller.saveCookie(cookie);
            } catch (IllegalArgumentException exception) {
                Messages.showErrorDialog(project, exception.getMessage(), "番茄小说");
            }
        });
        item(menu, "清除登录状态", controller::clearCookie);
        menu.show(anchor, 0, anchor.getHeight());
    }

    private static JMenuItem item(JPopupMenu menu, String title, Runnable action) {
        JMenuItem item = new JMenuItem(title);
        item.addActionListener(event -> action.run());
        menu.add(item);
        return item;
    }
}