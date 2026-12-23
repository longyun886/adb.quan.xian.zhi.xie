# adb.quan.xian.zhi.xie · ADB 全权限工具集（光实验室 / ShizukuRunner / 无障碍管理器）

本仓库是「光实验室」系 ADB 全权限工具的**需求中心 + 镜像中心 + MOD 工作区**。
需求原件见 [光实验室.md](光实验室.md)（未改动，作为唯一事实来源）。

## 一、三上游仓与镜像分支（需求⑦）

上游删库不影响使用：三个上游仓库已全量镜像为本仓库分支，并有每周自动同步任务兜底。

| 上游 | 镜像分支 | 状态 |
| --- | --- | --- |
| [Yukstarlight/guang-lab](https://github.com/Yukstarlight/guang-lab) 光·实验室 | `mirror/guang-lab` | 已镜像，8 commits |
| [luqijun9/AccessibilityManager](https://github.com/luqijun9/AccessibilityManager) 无障碍管理器 | `mirror/accessibility-manager` | 已镜像，451 commits |
| [WuDi-ZhanShen/ShizukuRunner](https://github.com/WuDi-ZhanShen/ShizukuRunner) Shizuku 命令执行器 | `mirror/shizukurunner` | 已镜像，14 commits |
| —（本仓增强版） | `shizukurunner-mod` | 上游之上 + m1 增强提交 |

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

## 四、待办路线（需求①-⑤，光实验室本体改造）

| # | 需求 | 状态 |
| --- | --- | --- |
| ① | 强制停止卡片：新装应用自动定位/自动执行（单选+批次两勾选） | 待做（前置：③ 的持久化 + ② 的最新置顶） |
| ② | 未勾选时：卡片打开自动刷新、最新安装置顶、搜索历史记忆/排序/字母索引；手动刷新🔄兜底 | 待做；**手动刷新按钮有必要**——Repo 快照不会自己更新，见 docs 结论 |
| ③ | 危险操作拦截/确认/提示；最近操作持久化（退出后台/重启不丢） | 待做（Log.all() 目前只存内存） |
| ④ | ROM 不接受 AppOp 写入的处置提示 | ShizukuRunner m1 已给中文提示；光实验室本体待做 |
| ⑤ | 用无障碍管理器补足光实验室无障碍缺陷 + 管理器加自动/手动刷新 | 待做（镜像已就位） |
| ⑥ | ShizukuRunner 六项增强 | **已完成，见上** |
| ⑦ | 三上游定期镜像同步 | **已完成**：`scripts/sync_adb_mirrors.py` + 每周一 09:00 定时任务 |

## 五、仓库结构

```
├── README.md / 光实验室.md        本说明 + 需求原件
├── ShizukuRunner-main.zip          用户上传的上游原始 zip（存档）
├── ShizukuRunner-mod/               m1 增强版完整源码（= shizukurunner-mod 分支快照）
├── docs/                            分析结论与增强说明
└── scripts/sync_adb_mirrors.py      镜像周更脚本（定时任务调用）
```
