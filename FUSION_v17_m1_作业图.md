# ShizukuRunner 17+13-m1 融合 · v17 落点作业图（2026-12-24 勘察定稿）

> 基座 = v17 解码树 `v17_decoded/`（versionCode 17, package com.shizuku.uninstaller, 165 类）
> 增强源 = `v13m1_src/`（4 java: CmdUtil 全新增 / MainActivity+adapter+Exec 插桩）
> 密钥 = `shizukurunner_mod.p12`（runnerglm1 / runner-glm-2026, 台账见 KEYING.md, 已留仓）

## 基线事实（本轮实测）
- v17 基树 apktool b **可构建**（/tmp/sr_v17_baseline.apk 80,985B），但 roundtrip **非逐字节稳定**：
  与 GitHub 原包（ShizukuRunner_81963.apk 85,728B, sha256 75345577…）差 23 项
  （manifest/classes.dex/drawable-anydpi-v24 全系 $cat__N/$icon__N 分裂产物）。
  → **下轮质检不能靠 dex 哈希对照**，改用：smali_lint 零越界 + smali_verify 触点 0 新增
  + method_check/type_check + 签名安装冒烟（fiinote/mahjong 模式不适用于此树）。
- v13m1 已发版（adb 仓 Release v13-m1, ShizukuRunner_v13_m1.apk 63,242B）。

## 五挂钩 v17 落点（对 12-24-c 计划的 v13 行号 → v17 实际类名映射）
| # | m1 增强(v13) | v17 落点 |
|---|---|---|
| ① | adapter.init(ViewHolder,sp) 三监听: 长按复制 L111-118 / 运行前 strip L175-185 / 单击复制分流 L190-198 | `MainActivity$adapter.smali` + 监听器内类 `MainActivity$adapter$1$1…$1$7`（7 个槽位监听全在此）+ `MainActivity$adapter$ViewHolder.smali` |
| ② | 一次性模式剪贴板导入 ex() L277-303 | 候选 = `MainActivity$PopFragment.smali`（弹窗宿主）+ `MainActivity$6$1/6$2/6$3/6$4`（对话框按钮组）；**实施前先读 PopFragment 确认一次性流** |
| ③ | 一次性执行 exe() L316 组 Intent 前 strip | 同②所在链路；Exec 由 Intent 拉起 |
| ④ | Exec.ShizukuExec(cmd) 双读流线程插 keepTail(3000 截断)+zhHint 彩色标题 | **已定位** `Exec.smali:56 ShizukuExec(Ljava/lang/String;)V`；读流线程 = `Exec$1…Exec$6` + `Exec$MyHandler`（标题控件走 MyHandler） |
| ⑤ | 设置 SP 文件 "data" 键 autoexec/clickcopy/autocopy 三开关 | v17 布局无现成三 Switch（v13 res 无快照）→ 需在 v17 res 自建设置页 + MainActivity 读 SP 接线 |

## m1 已知 bug 拍板项（下轮实施时定）
- v13-m1 `ex()` 开头每次 `lastImported=null` → 去重判断恒真 = 每次进一次性模式都重导剪贴板。
  移植时**建议保留原样**（行为=每次重导, 用户已习惯）, 在 Release 说明里写明; 若要真去重, 移植时去掉该行即可。

## 实施顺序（下轮）
1. CmdUtil.java 整拷 → javac + d8 → classes 注入 v17 树（smali_classes2）或直接手写 CmdUtil.smali
2. ④ Exec 读流 keepTail（v17 落点最明确, 先做冒烟闭环: 改→签→装）
3. ① adapter 三监听（对照 adapter$1$1…$1$7 逐槽插桩）
4. ②③ PopFragment 流确认后接剪贴板导入/strip
5. ⑤ 设置三开关（res 自建）
6. shizukurunner_mod.p12 签名发版（adb 仓 Release v17-m1, 迁移说明: 卸载原版再装）
