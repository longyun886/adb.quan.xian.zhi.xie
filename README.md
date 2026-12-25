# adb.quan.xian.zhi.xie · ADB 全权限工具集（光实验室 / ShizukuRunner / 无障碍管理器）

本仓库是「光实验室」系 ADB 全权限工具的**需求中心 + 镜像中心 + MOD 工作区**。
需求原件见 [光实验室.md](光实验室.md)（未改动，作为唯一事实来源）。

## 一、三上游仓与镜像分支（需求⑦）

上游删库不影响使用：三个上游仓库已全量镜像为本仓库分支，并有每周自动同步任务兜底。

| 上游 | 镜像分支 | 状态 |
| --- | --- | --- |
| [Yukstarlight/guang-lab](https://github.com/Yukstarlight/guang-lab) 光·实验室 | `mirror/guang-lab` | 已镜像（与上游 main 同尖 = v1.60） |
| [luqijun9/AccessibilityManager](https://github.com/luqijun9/AccessibilityManager) 无障碍管理器 | `mirror/accessibility-manager` | 已镜像，451 commits |
| [WuDi-ZhanShen/ShizukuRunner](https://github.com/WuDi-ZhanShen/ShizukuRunner) Shizuku 命令执行器 | `mirror/shizukurunner` | 已镜像，14 commits |
| —（本仓增强版） | `shizukurunner-mod` | 上游之上 + m1 增强提交 |
| —（本仓增强版） | `guanglab-mod` | 上游之上 + 光实验室 1.60-m1 / 1.60-m2 两笔增强提交 |

## 二、ShizukuRunner v13-m1 · 六项增强（需求⑥，已交付）

**下载**：Releases → `v13-m1` → `ShizukuRunner_v13_m1.apk`（v1+v2 双签名，63KB）
**源码**：`shizukurunner-mod` 分支（含完整上游历史 + 增强提交），本仓库 main 的 `ShizukuRunner-mod/` 为同一份快照。

| # | 需求 | 实现 |
| --- | --- | --- |
| ⑥-1 | 命令自动导入剪贴板 | 点猫猫进入一次性模式时自动读剪贴板并填入执行框（同一条不会重复覆盖手工输入） |
| ⑥-2 | 自动去前缀 adb shell | 新增 `CmdUtil.strip()`：`adb shell …`、`adb -s <序列号> shell …`、`su -c '…'`、成对外层引号，自动剥壳；一次性执行、槽位执行两处生效，历史保存的带前缀命令也能直接跑 |
| ⑥-3 | 自动执行勾选开关 | 设置面板新增「剪贴板导入后自动执行」，默认关，开启后导入即执行 |
| ⑥-4 | 执行结果中文提示 | 执行完在标题区显示彩色中文结论：执行成功 / 命令不存在(127) / 应用未安装或包名有误 / 权限被拒绝(该 ROM 可能不接受此 AppOp 写入，对应需求④) / 只读文件系统 / 语法错误 等 |
| ⑥-5 | 点击复制开关 | 设置「单击条目=复制命令」：单击即复制，原长按复制保留 |
| ⑥-5 | 自动复制开关 | 设置「保存命令后自动复制」：编辑保存后立即把命令复制进剪贴板 |

用法：装好后点猫猫 → 剪贴板里的 `adb shell pm grant xxx` 自动变成 `pm grant xxx` 躺在执行框里 → 回车即跑 → 结束一句中文结论。
详细说明与构建方式见 [docs/ShizukuRunner-m1增强说明.md](docs/ShizukuRunner-m1增强说明.md)。

## 三、光实验室首页 7 卡片与应用列表的关系（问题已实证，结论在 docs）

**结论：共用同一个数据源，但当前是"开机快照"，不刷新。**
全部 7 张卡片走 `Repo.apps` 全局单例；「应用」页与卡片选应用弹窗消费同一份列表；列表只在启动时 `Repo.load()` 装载一次，之后**永不重载**——新装应用不重启 App 就看不到。
这对需求①②③意味着什么、改造点在哪，见 [docs/光实验室-7卡片架构结论.md](docs/光实验室-7卡片架构结论.md)。

## 四、光实验室 1.60-m1 · 本体五项增强（需求①-⑤，已交付）

**下载**：Releases → `v1.60-m1` → `GuangLab_1.60_m1.apk`（versionCode 9，新钥签名，覆盖上游需先卸载）
**源码**：`guanglab-mod` 分支（上游全量历史 + m1 增强提交）。逐项细节见 [docs/光实验室-m1增强说明.md](docs/光实验室-m1增强说明.md)。

| # | 需求 | 实现 |
| --- | --- | --- |
| ① | 强停卡片：新装应用自动执行（单个/批次两勾选） | 设置页两个开关；打开本体与点击卡片两触发点；firstInstallTime 水位基线，首次只立基线不翻旧账；系统应用/Shizuku 服务端排除 |
| ② | 不勾选时：卡片自动刷新、最新安装置顶、搜索历史记忆/排序/字母索引；🔄 兜底 | 弹窗打开前快照超 1s 自动后台重载（1.5s 兜底）；弹窗默认「最近安装优先」可切名称；历史 chips（15 条去重落盘）；右侧字母条（只列实际出现的首字母，点按直达）；应用页与弹窗各一个🔄手动刷新按钮（**要不要的答案：要**，证据见 docs 结论） |
| ③ | 危险操作拦截/确认/提示；最近操作持久化 | Log 落盘 files/log.txt 启动读回（重启不丢）；详情页「冻结」补确认；确认文案均带恢复路径 |
| ④ | ROM 不接受 AppOp 写入的处置提示 | ModHint.zh() 报告末尾人话提示（复用 ShizukuRunner m1 zhHint 模式） |
| ⑤ | 无障碍缺陷用无障碍管理器补足 | acc_on 失败 → 引导框：已装则拉起 com.accessibilitymanager.pro，未装则引到项目页；**管理器本体加自动/手动刷新排下一轮** |

## 四之二、光实验室 1.60-m2 · 原版 v1.60 功能补全 + 自动授权（已交付）

**下载**：Releases → `v1.60-m2` → `GuangLab_1.60_m2.apk`（versionCode 10；与 m1 同钥 guangglm1，m1 可直接覆盖升级）
**源码**：`guanglab-mod` 分支（e617810）。逐项细节见 [docs/光实验室-m2增强说明.md](docs/光实验室-m2增强说明.md)。

**背景（重要）**：上游 Yukstarlight/guang-lab 的 git 仓库只有 v1.0.7 时代的旧源码，tag v1.60 指向的仍是旧代码——v1.13→v1.60 的全部功能代码**只存在于 Release APK 里，从未推送**。m1 拿旧源码做底，所以「应用预设/语言/配对三按钮/守护进程/动画」全部缺失。m2 用 jadx 反编译原版 v1.60 APK（GPL-3.0），把缺失功能逐类反向重建回源码树，并对齐原版 res/raw 三脚本（与原版逐字节一致）。

| 项 | 内容 |
| --- | --- |
| 对齐 v1.13 | 设置页【应用预设 · 无障碍静默授权】整卡：映射可增可删，伪装监听服务（SelectToSpeak 伪装名），目标应用回前台即静默开其无障碍服务 |
| 对齐 v1.23 | 语言三选（简/繁/英/跟随系统，运行时切换）；通道页【上通知栏填码 / 下通知栏 / 分屏配对】三按钮 + am_split 脚本 |
| 对齐 v1.39/1.42 | 电脑 ADB 守护进程通道（DaemonMain + ShellDaemon + start.sh 生成）；应用页骨架屏；页面切换动画；首页⟳刷新；ADB 连接 15s→5s；server_state 换 pidof |
| 对齐 v1.40 | 冻结入口先报系统真值（已启用/已停用）再选冻结/解冻 |
| m2 新需求 ① | 【一键授权 · 新装应用自动化】单个/批次两勾选：打开本体或点「全部权限」卡片 → 对水位线之后新装的应用自动执行一键直写全量授权（与强停水位线独立） |
| m2 新需求 ② | 字母索引「隔字母插 #」根治（首字母去重排序、# 垫底，任意排序都不插花）+ 字母/触区放大加底 |
| m2 新需求 ③ | Shizuku binder 迟到重试两轮（1.5s/4s），探到活自动弹授权；通道页加换签名提示文案 |

## 五、待办路线（余项）

| # | 需求 | 状态 |
| --- | --- | --- |
| ⑤后半 | 无障碍管理器本体加自动刷新 + 手动刷新 | 待做（LSPosed 混合工程，单独一版） |
| ⑥后续 | ShizukuRunner v17+13 融合（五挂钩，基线已定稿） | 待做（FUSION_v17_m1_作业图.md） |
| ⑦ | 三上游定期镜像同步 | **已完成**：`scripts/sync_adb_mirrors.py` + 每周一 09:00 定时任务 |

## 六、仓库结构


```
├── README.md / 光实验室.md        本说明 + 需求原件
├── ShizukuRunner-main.zip          用户上传的上游原始 zip（存档）
├── ShizukuRunner-mod/               m1 增强版完整源码（= shizukurunner-mod 分支快照）
├── guanglab_mod.p12 / KEYING.md      光实验室 m1 签名钥 + 两钥台账
├── docs/                            分析结论与增强说明
└── scripts/sync_adb_mirrors.py      镜像周更脚本（定时任务调用）
```
