简体中文 | [English](CONTRIBUTING.en.md)

# 参与开发

欢迎提 issue 和 PR。提问、报错、建议用中文或英文都行。

## 报告问题

用 [issue 模板](https://github.com/DonuttDog/LanternPlay/issues/new/choose)，写清楚版本号（设置 → 关于）、手机型号和系统版本、怎么一步步重现。

贴日志和截图前先看一眼：里面可能有你的文件名、文件夹路径、配对码和 IP 地址。安全漏洞不要开公开的 issue，见 [SECURITY.md](SECURITY.md)。

## 改代码

大的改动先开 issue 说一下想法，免得白做。[路线图](docs/路线图.md) 里写了决定不做的事和理由。

1. 照 [构建](docs/构建.md) 准备好环境，先跑通一遍测试。
2. 先把仓库 fork 到自己名下，再从最新的 `main` 开分支，一个分支只做一件事。
3. 改之前看一下 [架构](docs/架构.md)：同一种规则只写在一处，手机和电脑都去问它。
4. 跑和改动有关的检查：

   | 改了哪里 | 要过的检查 |
   |---|---|
   | `server/` | `gofmt -l .` 没有输出，`go vet ./...`，`go test ./...` |
   | `android/` | `:shared:test :desktop:test :app:testDebugUnitTest :app:lintDebug` |
   | 接口的输出、`testdata/` | 上面两样都要，并重新生成接口样例 |
   | 只改文档 | 不用跑 |

5. 开 PR，按模板写。`main` 不能直接推送，只能通过 PR 合并。PR 会自动跑上面的检查，全过才能合并。

几条约定：

- 代码注释、提交说明和文档用中文，不会中文的可以用英文；提交说明的第一行写改了什么，让不看代码的人也能懂。
- 修 bug 先弄清原因，能写单元测试的补上。
- 功能变了，在同一个 PR 里改 [使用教程](docs/使用教程.md)。
- 有英文版的文档，中文和英文在同一个 PR 里一起改，哪些有见 [翻译](docs/翻译.md)。
- 界面上的文字不写在代码里，中文和英文一起加，见 [翻译](docs/翻译.md)。
- 界面上给测试用的 `Modifier.tag("…")` 不要弄丢，`android/smoke` 靠它找控件。
- 不改 `VERSION`，它只在发版时改。
- 搬来别人的代码时，在文件里写明来源和许可证，并加进 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。许可证要和 GPL-3.0 兼容。

提交的代码按本项目的 [GPL-3.0](LICENSE) 授权。
