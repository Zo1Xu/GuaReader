# GuaReader 0.3.0

## 新功能

- IDEA Terminal+ 右下角当前页码可直接编辑，按 Enter 跳转，按 Esc 恢复。
- VS Code Terminal+ 支持原地编辑页码；Inline 原生状态栏点击页码后可输入目标页。
- 页码范围严格校验为 `1..总页数`，非法输入不会改变阅读位置。

## 阅读进度修复

- IDEA 为阅读状态增加修改计数，并在书籍、页码或分页设置变化后主动调度项目状态保存，降低关机或退出时丢失最后进度的风险。
- VS Code 将书库和阅读进度从工作区状态迁移到用户全局状态，重启或切换工作区后仍可恢复。
- VS Code 会在每个旧工作区首次由 0.3.0 打开时合并 0.2.x 的书库与页码；更新时间更晚的进度优先。

## 安装包

- IntelliJ IDEA：`gua-reader-0.3.0.zip`
- Visual Studio Code：`gua-reader-vscode-0.3.0.vsix`
