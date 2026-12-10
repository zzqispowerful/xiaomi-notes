# 阅读与维护开源软件：小米便签

原始代码来自 https://github.com/MiCode/Notes （提交 81a6602，Apache-2.0）。

## 目录

- `src/` 软件源代码（Android 工程，保留原仓库的目录布局）
- `doc/` 质量分析报告、泛读标注与维护报告、汇报 PPT、团队自评表

## 分支

| 分支 | 内容 |
|------|------|
| `master` | 第一个提交是原始代码；最终成果从 `develop` 合入 |
| `develop` | 集成分支 |
| `member-a` | data、model、widget 标注；AI 助手；搜索与 SQL 安全、游标与小部件修复 |
| `member-b` | gtask、tool 标注；回收站；导出适配、同步缺陷修复 |
| `member-c` | ui 标注；排序与字数统计、闹钟适配、菜单入口与界面缺陷修复 |

## 构建与测试

需要 JDK 17 以上和 Android SDK（compileSdk 35）。在 `src/` 下新建 `local.properties` 写入 `sdk.dir=<SDK 路径>`。

```
./gradlew assembleDebug                 # 生成 apk（build/outputs/apk/debug/）
./gradlew testDebugUnitTest             # JVM 单元测试
./gradlew assembleDebugAndroidTest      # 仪器测试 apk，安装后用 am instrument 运行
```

```
adb shell am instrument -w net.micode.notes.test/androidx.test.runner.AndroidJUnitRunner
```

## AI 助手

编辑页菜单 →「AI 助手」→「AI 设置」，填入兼容 OpenAI 对话接口的地址、API Key 和模型名（默认 DeepSeek）。只支持 HTTPS。
Key 只保存在本机应用数据中，**不要写进代码或提交到仓库**。
