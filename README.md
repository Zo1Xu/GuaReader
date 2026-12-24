# GuaReader

GuaReader 是一个支持 IntelliJ IDEA 和 Visual Studio Code 的轻量电子书阅读插件。它可以读取 TXT/EPUB，在 `Terminal+` 面板中伪装成构建输出，也可以把正文以注释风格显示在代码附近；两种视图共享分页、书库和阅读进度。

> 当前版本：`0.4.0`。IDEA 插件新增番茄小说阅读，两端修复阅读位置漂移和 EPUB 缺失正文。安装包同时支持 Windows、macOS 和 Linux。

## 下载

| 编辑器 | 系统要求 | 安装包 |
| --- | --- | --- |
| IntelliJ IDEA | IDEA 2024.3 或更高版本 | [下载 `gua-reader-0.4.0.zip`](https://github.com/596927332/GuaReader/releases/download/v0.4.0/gua-reader-0.4.0.zip) |
| Visual Studio Code | VS Code 1.96 或更高版本 | [下载 `gua-reader-vscode-0.4.0.vsix`](https://github.com/596927332/GuaReader/releases/download/v0.4.0/gua-reader-vscode-0.4.0.vsix) |

也可以前往 [`v0.4.0` Release](https://github.com/596927332/GuaReader/releases/tag/v0.4.0) 查看版本说明。

## 主要功能

- 支持 UTF-8、UTF-8 BOM、GB18030、带 BOM 的 UTF-16 编码的 TXT，以及 EPUB 2/3。
- 按 EPUB 的实际阅读顺序提取正文。
- 在底部 `Terminal+` 中以 Gradle 构建输出的外观阅读。
- 在代码附近以注释风格显示正文，不打断正常编辑。
- IDEA 使用 Block Inlay；VS Code 正文使用 Decoration，底部操作栏使用可直接单击的文字 CodeLens。
- VS Code 开启 Inline 时，如果光标所在行已有注释，会复用该行的注释符号与空格，并读取当前颜色主题的颜色、粗体、斜体和下划线；字体与字号继承当前编辑器。
- 面板、代码行阅读和编辑器阅读视图共享当前页与进度。
- 当前页码可编辑，输入目标页后按 Enter 直接跳转；VS Code Inline 状态栏点击页码可打开跳转输入框。
- 可设置每页行数、每行字数、字体、字号、颜色、粗体和斜体；调整分页后各本书仍停在原来的文字处。
- IDEA 按项目恢复最近书库和进度并主动调度保存；VS Code 使用跨工作区的全局进度并自动迁移旧 `workspaceState`，均不复制电子书正文。
- Panic 模式可立即隐藏代码行正文，并切换为普通 Gradle 输出。

## IntelliJ IDEA 安装与使用

### 安装

1. 下载 [`gua-reader-0.4.0.zip`](https://github.com/596927332/GuaReader/releases/download/v0.4.0/gua-reader-0.4.0.zip)，不要解压。
2. 打开 IDEA 的 `Settings/Preferences | Plugins`。
3. 点击齿轮按钮，选择 `Install Plugin from Disk...`。
4. 选择下载的 ZIP，确认安装并按提示重启 IDEA。

Windows、macOS 的安装步骤相同。macOS 可用 `⌘,` 打开 Settings。

### 使用

1. 打开底部 `Terminal+`。
2. 点击 `Open`，选择 `.txt` 或 `.epub`。
3. 用 `Prev` / `Next` 翻页，或编辑右下角当前页码并按 Enter 跳转；`Float` 切换停靠或浮动；`Inlay` 在当前光标行下方显示或隐藏正文。
4. `Library` 可打开最近的本地书籍、按章节目录跳转，或从书库移除记录。书库最多保留 50 本，超出时移除最久未打开的记录，不会删除书籍文件。
5. 在 `Settings/Preferences | Tools | GuaReader` 调整外观和分页。
6. 紧急隐藏时使用 `Panic` 或对应快捷键。

### 番茄小说（IDEA 0.4.0）

1. 在 Terminal+ 点击 **番茄 → 通过 ID / 链接打开**，或运行 Tools → GuaReader → 打开番茄小说。
2. 粘贴番茄书籍 ID、`https://fanqienovel.com/page/书籍ID` 或 `https://fanqienovel.com/reader/章节ID`。
3. 正文仍在原有 Terminal+ 中显示；点击 **Inlay** 或按 `Alt+I`，即可在代码行中阅读。
4. 面板和 Inlay 共用当前页。页码及百分比表示**当前章节**的进度；章末再次下一页会加载下一章，章首上一页会进入上一章末页。
5. “番茄”菜单提供目录、上下章、最近阅读和重新加载。本地保存书籍、章节 ID 和当前页，重新打开可继续阅读。

公开章节默认匿名读取。需要账号权限时，可通过“番茄 → 导入官网 Cookie（高级）”导入自己的官网 Cookie；先验证账号，再存入 IDEA Password Safe。受限章节才读取该会话并重试，字体 CDN 请求不携带 Cookie。暂未移植参考项目的扫码/短信登录和个人书架同步；“最近阅读”是本项目的阅读记录。

正文按章请求，不整本下载。网络失败或官网限制不会替换当前正文，也不会把试读内容当作全文。字体无法加载时明确提示，不展示乱码。官网结构变化可能需要更新适配器。

番茄正文中的私有字形使用官网专用字体原生绘制，字号、颜色、粗体/斜体继续跟随阅读设置或代码注释样式。字体外形受官网字形影响；复制这些字形编码不能保证得到普通汉字。TXT/EPUB 不受影响。

从源码构建的 IDEA 包位于 `build/distributions/gua-reader-0.4.0.zip`，使用 “Install Plugin from Disk…” 安装。番茄小说仅支持 IDEA，VS Code 扩展不包含此功能。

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

1. 下载 [`gua-reader-vscode-0.4.0.vsix`](https://github.com/596927332/GuaReader/releases/download/v0.4.0/gua-reader-vscode-0.4.0.vsix)。
2. 打开 VS Code 的 Extensions（扩展）视图。
3. 点击扩展视图右上角 `...`，选择 `Install from VSIX...`。
4. 选择下载的 VSIX，安装完成后按提示重新加载窗口。

也可以在终端安装：

```bash
code --install-extension gua-reader-vscode-0.4.0.vsix
```

### 使用

1. 点击底部 `Terminal+`，或从命令面板运行 `GuaReader: Show Terminal+`。
2. 点击 `Open`，选择 `.txt` 或 `.epub`。
3. 用 `Prev` / `Next` 翻页，或编辑 Terminal+ 底部当前页码并按 Enter 跳转；Inline 状态栏页码可单击后输入目标页。
4. 首次点击 `Inline` 时选择代码行布局；以后直接点击会沿用上次模式并切换显示/隐藏。点击 `Inline` 旁的 `▾` 可重新选择模式。
5. `Editor` 会在编辑器区域打开同步阅读视图；`Panic` 会立即切换伪装输出。
6. 在设置中搜索 `GuaReader` 调整外观和分页。

代码行布局：

- `trailingDecoration`（默认）：把正文伪装成现有代码行末尾的虚拟注释，不修改文件。
- `temporaryBlankLines`：按每页行数在光标下方生成临时空白行，再通过 Decoration 显示正文。关闭 Inline 或进入 Panic 时自动清理仍为空的占位行。

正文会通过 Decoration 对齐真实注释所在列；底部使用 `上一页 / 书名与页数 / 下一页 / 关闭` 文字 CodeLens。操作栏采用 VS Code 原生位置，不与正文列强制对齐，可以直接单击，无需按 Ctrl。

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
| `guaReader.goToPage` | 输入页码并跳转 |
| `guaReader.toggleInline` | 显示/隐藏代码行阅读 |
| `guaReader.chooseInlineMode` | 选择代码行布局 |
| `guaReader.showReader` | 显示 Terminal+ |
| `guaReader.openEditorView` | 打开编辑器阅读视图 |
| `guaReader.toggleDecoy` | Panic 伪装输出 |

## 开发与构建

IDEA 插件要求 JDK 21：

```powershell
.\gradlew.bat test
.\gradlew.bat buildPlugin
```

VS Code 扩展要求 Node.js 22 或更高版本：

```powershell
cd vscode-extension
npm install
npm test
npm run package
```

## 隐私与许可

本地 TXT/EPUB 只保存原始路径、标题、页码、阅读位置（章节序号和字符偏移）和显示配置，不保存正文；调整每页行数或每行字数后，各本书仍停在原来的文字处。IDEA 状态位于当前项目的私有工作区配置中；VS Code 阅读状态位于扩展的全局配置中。

IDEA 番茄阅读另外保存书籍 ID、章节 ID、官网链接、当前页和章内阅读位置。打开或恢复在线书籍会访问番茄官网并按需获取当前章节及字体，不在项目中保存正文或字体，也不向番茄同步阅读进度。Cookie 仅在用户主动导入后存入 IDEA Password Safe，不写入工作区或普通设置；通过“清除登录状态”可移除。字体由 Java 运行时加载和管理。

本项目采用 [GNU Affero General Public License v3.0](LICENSE)（`AGPL-3.0-only`）。

番茄适配参考及字体解析依赖说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
