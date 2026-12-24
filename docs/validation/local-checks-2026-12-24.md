# OSPlus 本地验证记录（2026-12-24）

## 当前版本

- 分支：`review/osplus-coui-ui`
- 提交：`1aa8c829`（COUI UI 迁移）

## 本地检查

| 检查 | 结果 |
|---|---|
| `cargo test --manifest-path native/fps-core/Cargo.toml --locked` | 通过：9 项测试，0 失败 |
| `cargo fmt --manifest-path native/fps-core/Cargo.toml -- --check` | 通过 |
| `./gradlew testDebugUnitTest --no-daemon --stacktrace` | 未能启动测试：本机未配置 Android SDK，Gradle 报告找不到 SDK location；因此 Android 单测未执行。 |

## GitHub 状态

- [PR #1：OSPlus 3.1.0 完整快照](https://github.com/zhouzt0121/OSPlus/pull/1) 与 [PR #2：COUI UI 迁移](https://github.com/zhouzt0121/OSPlus/pull/2) 均仍为 open，未合并。
- GitHub 当前报告这两个 PR 均无检查结果；仓库当前没有配置 GitHub Actions workflows（workflow 数量为 0）。
