# 参与贡献（Contributing）

感谢你对 **中传早八（CUC Bell）** 的关注与贡献！

## 开发环境

- **JDK**: 21 或更高版本
- **Android SDK**: `compileSdk = 37`，Build Tools `36.0.0`（支持 Android 15+ / `minSdk = 35`）
- **构建工具**: 使用仓库内置的 `./gradlew`（Windows 下为 `.\gradlew.bat`）

## 本地验证流程

在提交 Pull Request 前，请确保在本地通过以下检查：

```bash
# 1. 隐私与敏感文件检查
bash scripts/check-pii.sh

# 2. 单元测试（含协议 MockWebServer 与黄金测试）
./gradlew testDebugUnitTest --no-daemon

# 3. Debug 包构建
./gradlew assembleDebug --no-daemon
```

## 隐私与安全红线

1. **严禁提交真实个人数据**：请勿在测试夹具、截图、日志或文档中保留真实的学号、姓名、教师姓名/工号、Cookie（如 `CASTGC`、`JSESSIONID`、`_WEU`）或个人本机绝对路径。
2. **严禁提交签名凭证**：切勿提交 `app/keystore.properties`、`app/keystore/` 下的签名文件或 `local.properties`。
3. **保持只读原则**：涉及学校上游接口（`bkjw.cuc.edu.cn`、`courses.cuc.edu.cn`、`sso.cuc.edu.cn`）的改动必须仅限只读查询。

## 代码与文档规范

- 遵循仓库根目录 [.editorconfig](.editorconfig) 的缩进与 UTF-8 / LF 换行约定。
- 若修改了上游解析逻辑，请同步更新单元测试与相关夹具。
- 架构变更请参考并按需更新 [docs/design.md](docs/design.md)。
