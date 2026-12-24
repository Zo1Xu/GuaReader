package demo;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;

/**
 * GuaReader 代码行阅读效果演示。
 *
 * <p>使用方法：</p>
 * <ol>
 *   <li>先在 GuaReader 的 Terminal+ 中打开一本 TXT 或 EPUB。</li>
 *   <li>把光标放在标有“演示位置”的代码行上。</li>
 *   <li>IDEA 点击 Inlay；VS Code 点击 Inline 并选择“尾随注释”。</li>
 *   <li>使用 Alt + PageDown / Alt + PageUp 翻页。</li>
 * </ol>
 *
 * <p>文件放在 demo 目录中，仅用于展示，不参与项目构建。</p>
 */
public final class ReaderEffectDemo {

    private static final DateTimeFormatter CLOCK =
            DateTimeFormatter.ofPattern("HH:mm:ss");

    private final List<String> readingList = Arrays.asList(
            "The Little Prince.epub",
            "Pride and Prejudice.txt",
            "The Old Man and the Sea.epub"
    );

    public static void main(String[] args) {
        ReaderEffectDemo demo = new ReaderEffectDemo();
        demo.startQuietSession();
        demo.printReadingList();
    }

    /**
     * 这一段使用多行普通注释，便于和插件生成的“注释风格正文”进行对比。
     * GuaReader 的正文是编辑器装饰或 Inlay，不会改写这份源文件。
     */
    private void startQuietSession() {
        String mode = "focus";
        boolean syncProgress = true;

        // ===== 演示位置：请把光标放在下一行，然后开启 Inlay / Inline =====
        Session session = new Session(mode);
        session.open();
        session.keepQuiet();
        session.sync(syncProgress);
        session.waitForNextPage();
        // ===== 阅读正文会显示在上面几行代码的附近 =====

        String time = LocalDateTime.now().format(CLOCK);
        System.out.println("[" + time + "] Reader is ready.");
    }

    /** 输出几本示例书籍，让页面同时包含代码、字符串和行注释。 */
    private void printReadingList() {
        System.out.println("Reading list:");

        for (int index = 0; index < readingList.size(); index++) {
            String title = readingList.get(index);
            int number = index + 1;

            // 普通源码注释：这里展示的是本地书单，不包含电子书正文。
            System.out.printf("  %d. %s%n", number, title);
        }
    }

    /**
     * 一个很小的会话对象，仅用来提供适合展示 Inline 阅读的短代码行。
     * 短代码能让 VS Code 尾随注释整齐地对齐到同一列。
     */
    private static final class Session {
        private final String mode;
        private boolean opened;

        private Session(String mode) {
            this.mode = mode;
        }

        private void open() {
            opened = true;
        }

        private void keepQuiet() {
            requireOpen();
        }

        private void sync(boolean enabled) {
            if (enabled) {
                requireOpen();
            }
        }

        private void waitForNextPage() {
            requireOpen();
            System.out.println("Mode: " + mode);
        }

        private void requireOpen() {
            if (!opened) {
                throw new IllegalStateException("Reader session is not open");
            }
        }
    }
}
