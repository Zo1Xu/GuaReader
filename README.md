# GuaReader

GuaReader 是一个支持 IntelliJ IDEA 和 Visual Studio Code 的轻量电子书阅读插件。它可以读取 TXT/EPUB，在 `Terminal+` 面板中伪装成构建输出，也可以把正文以注释风格显示在代码附近；两种视图共享分页、书库和阅读进度。

> 当前版本：`0.2.2`。安装包同时支持 Windows、macOS 和 Linux；无需为不同操作系统下载不同文件。

## 下载

| 编辑器 | 系统要求 | 安装包 |
| --- | --- | --- |
| IntelliJ IDEA | IDEA 2024.3 或更高版本 | [下载 `gua-reader-0.2.2.zip`](https://github.com/596927332/GuaReader/releases/latest/download/gua-reader-0.2.2.zip) |
| Visual Studio Code | VS Code 1.96 或更高版本 | [下载 `gua-reader-vscode-0.2.2.vsix`](https://github.com/596927332/GuaReader/releases/latest/download/gua-reader-vscode-0.2.2.vsix) |

也可以前往 [Releases](https://github.com/596927332/GuaReader/releases/latest) 查看版本说明和校验信息。

## 主要功能

- 支持 UTF-8、UTF-8 BOM、GB18030 编码的 TXT，以及 EPUB 2/3。
- 按 EPUB 的实际阅读顺序提取正文。
- 在底部 `Terminal+` 中以 Gradle 构建输出的外观阅读。
- 在代码附近以注释风格显示正文，不打断正常编辑。
- IDEA 使用 Block Inlay；VS Code 正文与元信息使用 Decoration。尾随模式通过 CodeLens 交互；临时空白行模式仅把 `‹`、`›`、`×` 渲染为可执行 InlayHint。
- VS Code 开启 Inline 时，如果光标所在行已有注释，会复用该行的注释符号与空格，并读取当前颜色主题的 comment token 颜色、粗体、斜体和下划线；字体与字号继承当前编辑器。
- 面板、代码行阅读和编辑器阅读视图共享当前页与进度。
- 可设置每页行数、每行字数、字体、字号、颜色、粗体和斜体。
- 按项目恢复最近书库和阅读进度，不复制电子书正文。
- Panic 模式可立即隐藏代码行正文，并切换为普通 Gradle 输出。

## IntelliJ IDEA 安装与使用

### 安装

1. 下载 [`gua-reader-0.2.2.zip`](https://github.com/596927332/GuaReader/releases/latest/download/gua-reader-0.2.2.zip)，不要解压。
2. 打开 IDEA 的 `Settings/Preferences | Plugins`。
3. 点击齿轮按钮，选择 `Install Plugin from Disk...`。
4. 选择下载的 ZIP，确认安装并按提示重启 IDEA。

Windows、macOS 的安装步骤相同。macOS 可用 `⌘,` 打开 Settings。

### 使用

1. 打开底部 `Terminal+`。
2. 点击 `Open`，选择 `.txt` 或 `.epub`。
3. 用 `Prev` / `Next` 翻页；`Float` 切换停靠或浮动；`Inlay` 在当前光标行下方显示或隐藏正文。
4. 在 `Settings/Preferences | Tools | GuaReader` 调整外观和分页。
5. 紧急隐藏时使用 `Panic` 或对应快捷键。

### IDEA 默认快捷键

| 操作 | Windows / Linux | macOS |
| --- | --- | --- |
| 下一页 | `Alt+PageDown` | `⌥+PageDown`（MacBook 通常为 `⌥+Fn+↓`） |
| 上一页 | `Alt+PageUp` | `⌥+PageUp`（MacBook 通常为 `⌥+Fn+↑`） |
| 下一页/上一页（备用） | `Ctrl+Shift+Alt+PageDown/PageUp` | `⌃+⇧+⌥+PageDown/PageUp` |
| Terminal+ 获得焦点时翻页 | `Alt+J` / `Alt+K` | `⌥+J` / `⌥+K` |
| 显示/隐藏 Terminal+ | `Alt+L` | `⌥+L` |
| 显示/隐藏代码行阅读 | `Alt+I` | `⌥+I` |
| Panic 伪装输出 | `Ctrl+Alt+反引号` | `⌃+⌥+反引号` |

### IDEA 更改快捷键

1. 打开 `Settings/Preferences | Keymap`。
2. 搜索 `GuaReader`，展开动作列表。
3. 右键需要修改的动作，选择 `Add Keyboard Shortcut`。
4. 输入新组合键；若 IDEA 提示冲突，可移除旧绑定或换一个组合键。

## Visual Studio Code 安装与使用

### 安装

1. 下载 [`gua-reader-vscode-0.2.2.vsix`](https://github.com/596927332/GuaReader/releases/latest/download/gua-reader-vscode-0.2.2.vsix)。
2. 打开 VS Code 的 Extensions（扩展）视图。
3. 点击扩展视图右上角 `...`，选择 `Install from VSIX...`。
4. 选择下载的 VSIX，安装完成后按提示重新加载窗口。

也可以在终端安装：

```bash
code --install-extension gua-reader-vscode-0.2.2.vsix
```

### 使用

1. 点击底部 `Terminal+`，或从命令面板运行 `GuaReader: Show Terminal+`。
2. 点击 `Open`，选择 `.txt` 或 `.epub`。
3. 用 `Prev` / `Next` 翻页。
4. 首次点击 `Inline` 时选择代码行布局；以后直接点击会沿用上次模式并切换显示/隐藏。点击 `Inline` 旁的 `▾` 可重新选择模式。
5. `Editor` 会在编辑器区域打开同步阅读视图；`Panic` 会立即切换伪装输出。
6. 在设置中搜索 `GuaReader` 调整外观和分页。

代码行布局：

- `trailingDecoration`（默认）：把正文伪装成现有代码行末尾的虚拟注释，不修改文件。
- `temporaryBlankLines`：按每页行数在光标下方生成临时空白行，再通过 Decoration 显示正文。关闭 Inline 或进入 Panic 时自动清理仍为空的占位行。

临时空白行模式的底部阅读栏形如 `‹  书名  4 / 8788  ›  ×`：书名和页数仍由 Decoration 渲染，只有上一页、下一页和关闭三个符号是可点击的 InlayHint 命令。控制锚点会使用当前编辑器背景色，避免被尾随空白检查显示为红色。

如果开启 Inline 时光标行包含真实注释，例如 `// 说明`、`# note` 或 Javadoc 的 `* text`，虚拟正文会自动沿用相同的注释前缀、空格和当前主题注释样式。切换 VS Code 主题后会自动重新解析；关闭 `GuaReader: Follow Theme` 时，以 GuaReader 的自定义颜色、粗体和斜体设置为准。

启用 Auto Save 时，临时空白行可能在 Inline 开启期间短暂写入文件。正常关闭 Inline 后会自动清理；如果 VS Code 或扩展宿主异常退出，请在提交代码前检查 Git diff。

### VS Code 默认快捷键

| 操作 | Windows / Linux | macOS |
| --- | --- | --- |
| 下一页 | `Alt+PageDown` | `⌥+PageDown`（MacBook 通常为 `⌥+Fn+↓`） |
| 上一页 | `Alt+PageUp` | `⌥+PageUp`（MacBook 通常为 `⌥+Fn+↑`） |
| 显示/隐藏代码行阅读 | 先按 `Ctrl+K`，再按 `I` | 先按 `⌃+K`，再按 `I` |
| 显示 Terminal+ | `Alt+L` | `⌥+L` |
| Panic 伪装输出 | `Ctrl+Alt+反引号` | `⌃+⌥+反引号` |

### VS Code 更改快捷键

1. Windows/Linux 按 `Ctrl+K Ctrl+S`；macOS 按 `⌘+K ⌘+S`，打开 Keyboard Shortcuts。
2. 搜索 `GuaReader`。
3. 点击动作左侧的铅笔图标，输入新组合键并回车。

也可以点击 Keyboard Shortcuts 右上角的文件图标编辑 `keybindings.json`，例如：

```jsonc
[
  {
    "key": "ctrl+alt+n",
    "command": "guaReader.nextPage"
  },
  {
    "key": "ctrl+alt+p",
    "command": "guaReader.previousPage"
  },
  {
    "key": "ctrl+alt+i",
    "command": "guaReader.toggleInline",
    "when": "editorTextFocus"
  }
]
```

可绑定的主要命令：

| 命令 ID | 作用 |
| --- | --- |
| `guaReader.nextPage` | 下一页 |
| `guaReader.previousPage` | 上一页 |
| `guaReader.toggleInline` | 显示/隐藏代码行阅读 |
| `guaReader.chooseInlineMode` | 选择代码行布局 |
| `guaReader.showReader` | 显示 Terminal+ |
| `guaReader.openEditorView` | 打开编辑器阅读视图 |
| `guaReader.toggleDecoy` | Panic 伪装输出 |

## 源码结构

```text
.
├── src/main/java/com/zzo1/guareader  # IntelliJ IDEA 插件
│   ├── model                         # 书籍、章节和分页
│   ├── parser                        # TXT / EPUB 解析
│   ├── service                       # 书库、进度和外观状态
│   ├── ui                            # Terminal+ 与 Inlay
│   ├── settings                      # IDEA 设置页
│   └── action                        # 动作和快捷键
└── vscode-extension                  # VS Code 扩展
    └── src                            # 扩展、Webview、Decoration 与测试
```

## 开发与构建

IDEA 插件要求 JDK 21：

```powershell
.\gradlew.bat test
.\gradlew.bat buildPlugin
```

VS Code 扩展要求 Node.js 20 或更高版本：

```powershell
cd vscode-extension
npm install
npm test
npm run package
```

## 隐私与许可

GuaReader 只保存电子书原始路径、标题、页码和显示配置，不把正文复制到项目状态。电子书文件由用户在本地选择和读取。

本项目采用 [GNU Affero General Public License v3.0](LICENSE)（`AGPL-3.0-only`）。
