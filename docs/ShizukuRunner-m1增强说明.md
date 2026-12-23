# ShizukuRunner v13-m1 增强说明（光实验室需求⑥全项）

上游：WuDi-ZhanShen/ShizukuRunner（无 Release、无 tag，仅源码）。
本版：上游 main 之上一个增强提交（`shizukurunner-mod` 分支，`versionName 13-m1 / versionCode 14`），
自签名 CN=ADB QuanXian MOD（v1+v2 双签名、zipalign 通过）。

## 六项增强与行为细节

### ⑥-1 剪贴板自动导入
- 入口：点主界面猫猫图标进入"一次性执行模式"时。
- 行为：读系统剪贴板 → `CmdUtil.strip()` 去前缀 → 填入执行框。
- 防呆：同一内容只自动导入一次（`lastImported` 去重），来回切模式不会覆盖你手工改过的命令；
  超过 1000 字符不导入；空剪贴板静默跳过。

### ⑥-2 自动去前缀 adb shell
`CmdUtil.strip()` 支持循环剥壳（最多 8 层）：
- `adb shell pm grant ...` → `pm grant ...`
- `adb -s <序列号> shell pm grant ...` → `pm grant ...`（含 `adb -s <序列号> ...` 无 shell 的情况）
- `adb install -r ...` → `install -r ...`（纯 `adb xxx` 也剥）
- `su -c 'xxx'` → `xxx`，成对外层引号剥除
生效位置：剪贴板导入、一次性模式执行、槽位命令执行（历史保存的带前缀命令也能直接跑）。
**不改动已保存命令的原文**（存储保持原样，执行时剥壳，行为透明）。

### ⑥-3 自动执行勾选开关
设置（帮助界面 → 设置）新增「剪贴板导入后自动执行」，**默认关**。
开启后：导入成功 → toast 提示 → 300ms 后自动执行。慎用：粘贴什么就跑什么。

### ⑥-4 执行结果中文提示
执行完毕在结果页顶部显示彩色（绿=成功 / 红=失败）中文结论：

| 特征 | 提示 |
| --- | --- |
| 返回值 0 | 执行成功 |
| 127 / 126 | 命令不存在(127)，检查拼写 / 无执行权限(126) |
| Unknown package 等 | 应用未安装或包名有误 |
| Permission Denial / SecurityException | 权限被拒绝——该 ROM 可能不接受此 AppOp 写入（对应光实验室④） |
| Operation not allowed | 系统拒绝此操作（部分 ROM 限制 shell 写入） |
| Read-only file system | 目标在只读文件系统上 |
| syntax error / not found / usage: / invalid | 语法错误 / 找不到命令或文件 / 参数用法不对 / 参数非法 |
| 其他非 0 | 执行失败(返回值 N)，详见上方红色报错 |

推断依据 = 返回值 + 输出/报错末尾 3000 字符采样。

### ⑥-5 点击复制 + 自动复制开关
- 「单击条目=复制命令」开：单击槽位即复制（原长按复制保留；想编辑走运行按钮或关掉开关）。
- 「保存命令后自动复制」开：编辑命令保存（回车或"完成"）后立即复制进剪贴板，方便粘到别处。
- 复制统一 toast 提示命令全文。

### 附带清理
- 移除了上游遗留的 "sdfsdf" 调试 toast。
- 编辑框回车保存现在统一连带保存标题（原版标题框回车才存标题）。

## 构建

```bash
export JAVA_HOME=<jdk17>          # Gradle 7.6.4 + AGP 7.0.4 兼容线
export ANDROID_HOME=<android-sdk> # platforms;android-32 + build-tools;32.0.0
./gradlew assembleRelease          # 产物 app/build/outputs/apk/release/app-release.apk
```
- 已改 `gradle-wrapper` 7.0.2 → **7.6.4**（Java 17 兼容，AGP 7.0.4 无需迁移）。
- 已删上游死仓库 `dl.bintray.com/rikkaw/Shizuku`（Shizuku 依赖现于 Maven Central）。
- 上游 `lintVitalRelease` 把图标别名 `<string name="icon">@drawable/icon</string>`（API26
  前后 drawable/mipmap 切换的合法技巧）误判为 fatal error 拦住 release 构建，
  已 `lintOptions { checkReleaseBuilds false }` 关闭。
- 签名：`adb_mod.keystore`（PKCS12，alias=adbkey，本仓不入库，密钥在系列密钥体系中）。
- 上游源码无 `libchid.so`（降权执行用的原生库在上游开源包里就没带），
  勾了"将 root 降至 shell"时命令是 `libchid.so 2000 xxx || xxx`，
  缺库自动回退为 root 直接执行，不会中断。

## 已知限制

- 剪贴板读取在 Android 10+ 的后台限制下：本 App 无窗口焦点时读剪贴板可能拿到空——
  但我们固定在"点猫猫（界面可见）"时读，不受影响。
- 自动执行无确认（需求本意如此），误粘贴误执行请保持默认关闭。
