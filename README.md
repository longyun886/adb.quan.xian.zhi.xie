# 光 · 实验室

<p align="center">
  <img src="assets/cover.png" width="180" alt="光 · 实验室" />
</p>

<p align="center">
  <b>科技不再是高高在上，而是服务于人民</b><br />
  <b>让科技触手可及，终极 Android 工具箱</b>
</p>

<p align="center">
  <a href="https://nekotype.top/starlight/"><img src="https://img.shields.io/badge/%E5%AE%98%E7%BD%91-nekotype.top-4A7DFF?style=flat-square" alt="官网" /></a>
  <a href="https://github.com/Yukstarlight/guang-lab/releases/latest"><img src="https://img.shields.io/github/v/release/Yukstarlight/guang-lab?style=flat-square&label=Release&color=C8A2FF" alt="Release" /></a>
  <img src="https://img.shields.io/badge/minSdk-26%20(Android%208.0)-green?style=flat-square" alt="minSdk" />
  <a href="LICENSE"><img src="https://img.shields.io/github/license/Yukstarlight/guang-lab?style=flat-square&color=blue" alt="GPL-3.0" /></a>
</p>

---

Android **系统级权限工具箱**（minSdk 26 / targetSdk 34）。所有操作都是 **shell 直写**：不弹设置页、不做模拟点击、不依赖无障碍去点开关。

装好之后大致能干这些事：**一次把某个应用的基础权限配齐**、**冻结 / 卸载平时不用的应用**（还能一键装回来）、**随手跑一条 shell** 验证系统行为——全过程**不需要连电脑**。

## 三条通道（自动降级）

| 通道 | 前提 | 实现 |
|---|---|---|
| **Shizuku** | 装好并启动 Shizuku，本应用获授权 | `IShizukuService.newProcess()` 让服务端以 shell 身份 fork `sh -c <脚本>` |
| **无线调试 ADB** | Android 11+，开发者选项开「无线调试」 | 用 6 位配对码与本机 adbd 做 SPAKE2 配对，之后本机直连 shell（`libadb-android`），**不需要 root、不需要电脑** |
| **Root** | 有 `su` | `su -c <脚本>` |

设置页可指定优先级；任一通道失败自动降级到下一条。

## 功能

**授权**

- 一键直写：解除停用 → 目标清单里可授予的权限（`pm grant`）→ 20 项 AppOps（`appops set`）→ 无障碍服务 → 通知使用权 → 设备管理员 → 电池白名单
- 每项写完都在同一段脚本里**回读系统真值**（`appops get` / `settings get` / `dumpsys`）再判定 ok/fail，不信退出码
- 反向「撤销」同法；详情页逐权限开关（Switch 勾选即 grant）

**应用管理**

- 冻结 / 解冻：`pm disable-user --user 0` / `pm enable`（Hail 的做法）
- 卸载 / 恢复：`pm uninstall --user 0` / `cmd package install-existing --user 0`（Canta 的做法），「已卸载」筛选可一键装回
- 强停 `am force-stop`、清数据 `pm clear`、启动 `monkey`

**实验台**

- 手动命令：走当前通道执行任意 shell，输出原样返回

**其他**

- 系统级（priv-app）：通道页可用 Root 生成 Magisk 模块（含 `privapp-permissions-guanglab.xml` 白名单），重启后冻结走系统 API
- 屏幕灰度：`accessibility_display_daltonizer` 单色开关，可逆、不改亮度与分辨率

## 结构

```
app/src/main/java/com/guang/lab/
├── MainPage.kt        5 页主界面（首页/应用/通道/记录/设置）+ 底部导航
├── DetailActivity.kt  单应用详情：操作网格 + 逐权限开关 + 组件能力
├── Priv.kt            通道门面：Shizuku / ADB / Root，自动降级
├── Adb.kt             无线调试：mDNS 找端口 + 6 位码配对 + ADB shell
├── Ops.kt             脚本工厂（字符集校验 + 占位符替换）+ 回执解析
├── Core.kt            AppEntry / Target / Repo（清单与状态）/ Log / Prefs
└── Ui.kt              控件工厂、结果对话框、选应用对话框
app/src/main/res/raw/
├── grant.sh           一键授权合并脚本
├── revoke.sh          撤销合并脚本
└── ops.sh             单动作脚本（冻结/卸载/无障碍/AppOps/权限…）
```

## 安全模型

脚本正文全在 `res/raw/*.sh`，Kotlin 侧只做两件事：**字符集校验**（包名 `[A-Za-z0-9._]`、组件名额外允许 `$`）+ **占位符替换**。任何用户输入都不可能变成任意命令；唯一的任意命令入口是「通道」页的手动命令台，属于显式功能。

## 构建

需要 JDK 17+ 与 Android SDK（`ANDROID_HOME` 指向 SDK 目录）。

```bash
# 1) 签名配置（本仓库不含任何签名文件）
cat > keystore.properties <<'EOF'
storeFile=your.jks
storePassword=******
keyAlias=******
keyPassword=******
EOF

# 2) 构建
./gradlew assembleRelease
```

> 仓库里**没有** `*.jks` 与 `keystore.properties`（签名口令不进版本库），自己生成一份就能本地构建。

`test/` 下是本地行为测试：把 `res/raw` 的脚本按 App 内同一套规则展开，在**假 `pm` / `appops` / `settings` / `dumpsys`** 上跑，检查回执协议与无障碍列表的追加/摘除回读。

```bash
node test/expand.mjs
bash test/run.sh
```

## 更新记录

### 模组版 m 系列（guanglab-mod 分支）

#### 1.60-m9

- **配对后自动返回光实验室**（用户需求：把 ShizukuX 里剩下手动的事也自动化）：轮椅模式配对成功 → 自动跳回本应用主页（ShizukuX 同款 `getLaunchIntentForPackage + NEW_TASK|CLEAR_TOP`），通知照发、记录页留痕
- **配对端口从弹窗里直读，根治 BufferOverflowException**（m5 真机报「无线 ADB：BufferOverflowException」根因）：无线调试每次重开端口都会变，mDNS 常把旧端口交出来——连错端点后库里的配对帧解析直接 `BufferOverflowException`。三层对策：
  - **轮椅读码同时读端口**（ShizukuX 候选择优同款）：全树收集 IP:端口候选，HyperOS 弹窗与页面共用窗口（树里两对 IP:端口），优先取「6 位码之后出现的那对」（弹窗把地址印在码下方），平手取最后一对；`Adb.pair(code, portHint)` 先直连弹窗端口，没成再回落 mDNS
  - **连接走系统属性直连**（ShizukuX「激活提速 2 分钟→9 秒」同款）：`connect()` 先反射读 `service.adb.tls.port`（无线调试开着时就是当下连接端口）直连，读不到/没成再回落 mDNS autoConnect
  - **BufferOverflowException 人话提示**：异常沿因链识别（库可能包一层），提示「端口已变/mDNS 给了旧端口——关掉无线调试再开一次、重点一次轮椅模式」
- **本体自预设**（用户裁定：无论哪条通道，光实验室自身也要拿到全部相应权限）：通道活了就把「一键授权」脚本跑给自己——manifest 补齐 shell 可授的高价值权限（`WRITE_SECURE_SETTINGS`/`READ_LOGS`/`DUMP`/`PACKAGE_USAGE_STATS`/`CHANGE_CONFIGURATION`/`BATTERY_STATS`/`SET_ANIMATION_SCALE`/`READ_PRECISE_PHONE_STATE`），`Repo.describe(self)` 带出来后一次配齐：运行时权限 + AppOps 全量 + 自己的无障碍监听（Shizuku↔无障碍回环的正手）+ 电池白名单 + Shizuku API_V23。幂等（每进程成功一次即止），触发点：配对成功（轮椅/手动/通知栏）、Shizuku 授权成功、首页探活发现通道可用
- mDNS 组播权限补声明（`CHANGE_WIFI_MULTICAST_STATE`，ShizukuX 同款）——缺了部分 ROM 会剪掉组播应答

#### 1.60-m8

- **轮椅模式按 ShizukuX 架构重做**（真机反馈：m7 后「轮椅模式还是不正常」——找不到无线调试 / 滚到已配对列表依旧）。深挖 ShizukuX 源码（`AdbPairingAccessibilityService` + `SettingsPage`）后的核心结论：**它从头到尾不滚一行屏**。真根因与对策：
  - **导航**：第一击的 intent 带上 `:settings:fragment_args_key=toggle_adb_wireless`——设置应用自己滚到「无线调试」行并高亮（设置搜索跳转同款机制，全 ROM 通用，ShizukuX 注明 HyperOS/小米实测可用）。m6/m7 让无障碍自己滚，而无障碍一滚一整页，要么跳过行「找不到无线调试」，要么滚进详情页落进「已配对设备」段——rolling 逻辑整体删除，开发者选项页仅留**兜底**滚动（fragment_args_key 失效的 ROM 才会走到：2 秒一屏、最多 12 屏、5 屏一轮回 3 前 2 后），**详情页上绝不滚动**
  - **一次性点击 + 事后验证**（ShizukuX one-shot + verification 同款）：点行/点总开关/点「使用配对码配对设备」各带一次性标志，点过不重点；验证（2.5s/8s）失败才自动作废标志重试（行/开关 ≤3 次、配对码入口 ≤2 次），替代 m6/m7 的「6 秒节流反复点」——节流式重打会把 ON 点成 OFF
  - **补扫 burst**（ShizukuX readAgain 同款）：配对码弹窗在 HyperOS/Android 17 上**一个无障碍事件都不发**，事件停了码还没读到就每 400ms 重读活动窗口（一轮 12s，新事件重开），只认设置应用窗口；没有补扫就读不到码，也让卡住的步骤自动重试
  - **总开关按类名找**（ShizukuX findWirelessSwitch 同款）：全树收集 Switch 类节点（`android.widget.Switch`/`SwitchCompat`/ROM 变体全认），从开关上爬 ≤4 层行文字带「无线」优先、详情页单开关独苗直认——不再依赖「文字节点行子树浅搜」这种 HyperOS 布局不稳的结构
  - **无障碍服务配置补 flags**（ShizukuX 同款）：`flagIncludeNotImportantViews`（设置偏好项说明文字常被标 not-important，不带会被框架剪枝——读不到配对码的隐形根因之一）+ `flagRetrieveInteractiveWindows`；事件节流 100→300ms
  - 配对端口照旧 mDNS 现发现（不怕详情页连接端口与弹窗配对端口串门）；配对码识别放宽为「文本中找 6 位数字」（"123 456"/"配对码：123456" 都认，带数字边界防误中长数字串）
  - 全链每步在「记录」页留痕（第几次点击/验证失败原因），下轮真机反馈可直接对照

#### 1.60-m7

- **轮椅模式滚动导航重做**（真机反馈：不黑屏了但「找不到无线调试」「手动进详情页却滑到已配对设备列表」）。根因 1：设置页的行文字在子 TextView、点击容器在父行、开关是行的「兄弟」——m6 的 findClickable/findSwitch 要求「文字+可点击/可勾选」同一节点，真机永远匹配不上。重写为 findRow（命中文字→向上爬最近可点击祖先）与 findSwitch（全树收集命中文字→3 层内爬出所在行→行子树浅搜可勾选）。根因 2：滚动只会 `ACTION_SCROLL_FORWARD` 整页跳，把「使用配对码配对设备」直接跳到屏外落进「已配对设备」段——加**页识别**（只有开发者选项页才点「无线调试」行，详情页点同名标题会把总开关点灭）与**过头回滚**（见到已配对列表而见不到配对码入口时改滚 `BACKWARD`，一进一退必收敛；滚太深认不出页时每 4 屏回摇 1 屏防在底部空转；进详情页滚动预算重置）
- **索引提示高亮**：长按缩放时的状态提示在搜索框里改为金色高亮（accent_gold），松手恢复灰色 hint（应用页 / 选应用弹窗同步）
- **❓ 操作说明按钮**：刷新按钮旁新增「❓」，点开弹「操作说明」——首页控件（刷新/徽章/搜索历史/长按快捷菜单）、索引条手势（点字母跳段、长按缩放 7–30f、自适应全可见、金色提示）、轮椅模式两击流程、设置页预设一页说清

#### 1.60-m6

- **轮椅模式黑屏根除**：m5 直跳 `SubSettings + :settings:fragment` 在 HyperOS 上会「启动成功却黑屏」（真机反馈：轮椅黑屏而 ShizukuX 不黑——ShizukuX 走的是正常页面）。m6 改为打开正常开发者选项页，其余交给无障碍五步链：**自动向前滚动**找「无线调试」行（屏外的行不在节点树里，m5 卡在这里）→ 代点进开关页 → 代开总开关 → 代点「使用配对码配对设备」→ 读码自动配对（滚动 2.5s 节流、限 24 屏）
- **索引条自适应**：字母按父容器可用高度**等分行高、字号取「用户值与放得下值」较小者**——弹窗矮自动缩小，**全部字母恒可见、可点**（真机反馈：到 T 后面的看不见），彻底删除 m5 的平移/拨动（不再可能超出屏幕，也修好了 m5 手势实际完全失灵的缺陷——长按后 onTouch 在 DOWN 未消费，MOVE 事件根本不会派发）
- **索引提示进搜索框**：长按索引条缩放的状态提示不再弹气泡（悬浮窗一挡就看不见、不同页面遮挡各异），直接显示在当前页的**搜索框 hint** 里（应用页 / 选应用弹窗通用），松手自动还原
- 长按手势为全接管触摸流：DOWN 消费 + 450ms 自判长按；未长按抬手 = 点字母跳转；长按后上下滑 = 缩放（7–30f 实时），全程不弹任何窗

#### 1.60-m5

- **配对崩溃根因修复**：libadb-android 配对要反射平台隐藏接口 `Conscrypt.exportKeyingMaterial`（com.android.org.conscrypt 在隐藏 API 黑名单域），m4 真机报 `NoSuchMethodException`。m5 起进程早期经 [LSPosed HiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass)（Maven Central 6.1）调 `VMRuntime.setHiddenApiExemptions` 全量解封，`Adb.pair/connect` 前再兜底一次
- **轮椅模式直达无线调试**：第一击 / 「立即配对」没填码时，先试 `SubSettings + :settings:fragment`（多数 ROM 直接落到无线调试页），失败退开发者选项；armed 状态的无障碍会把「无线调试」开关代开、代点进入开关页、再代点「使用配对码配对设备」，全链收敛（每目标 6 秒节流）
- **索引条恒显**：m4 在「最近安装」排序下整条隐藏（真机反馈“首页索引不见了”），m5 两种排序都显示，位置按当前顺序取首现段位，跳得准
- **索引条自适应手势**（替代 m4 弹窗横条）：长按索引条直接进入调整态——上下滑=缩放（7–30f 实时生效）；缩放顶格后继续滑=整条上下平移，放大超出屏幕的部分也能拨回来点到；松手持久化字号+位置
- **设置页开关整行可点**：`android.widget.Switch` 只有右侧拨片响应点击，点文字没反应（“自动授权开关无法关闭”的根因）——全部 7 处开关改成整行点击切换
- **Stellar 授权页兜底**：专用 action 打不开时直接打开 Stellar 主界面人肉一步到位
- 编译链上云：`.github/workflows/build.yml`（推分支出 APK 构件；推 `v*` tag 自动建 Release）

#### 1.60-m4

轮椅模式两击配对 · 索引数字/符号开头归末尾「#」段（有才显示）· AppOp 拒写三连处置（`appops`/`cmd appops` 重试链 + 报告一键去系统设置 + Root 补写）· 保活（双前台服务互拉 + 开机/心跳/静态广播兜底 + 静默渠道，新装强停/授权后台化）· POST_NOTIFICATIONS 自请求

#### 1.60-m3

Shizuku 授权根因修复（API_V23 + Provider 保护权限）· 徽章红绿对齐原版 · 去开屏读秒/推广 · 字母索引拼音归组 · 索引大小拨块（7–30f）

#### 1.60-m2

原版 v1.60 未推码功能全量回移 · 新装应用自动授权（单个/批次）· 字母索引根治并放大 · Shizuku binder 迟到重试

#### 1.60-m1

新装自动化 / 列表刷新置顶索引历史 / 记录持久化 / ROM 拒写提示 / 无障碍兜底

### v1.42

- **守护进程启动脚本重做**：用 pm path 解析真实 APK 路径（失败写日志退出）、进程名固定 --nice-name=guang-daemon、日志统一 /data/local/tmp/guang-daemon.log\n- 界面文案无新增或删减；四通道与 1.40 的冻结 / 解冻修复保持一致

### v1.40

- **修复冻结 / 解冻模块**：冻结状态改读系统真值（显示「当前：已停用（冻结中）」/「当前：已启用」），不再按本地记录猜
- **解冻不再误判**：禁用 / 挂起 / 隐藏三种方式一起解，任一种残留都视为未解冻

### v1.39

- **新增通道「电脑 ADB 守护进程」**：电脑跑一行 `adb shell sh …/files/start.sh`，手机以 `uid=2000(shell)` 常驻并监听 `127.0.0.1:47901`；没无线调试（Android 10 及以下）、没 root 也能用。重启后重跑脚本即可
- **通道探测 15 秒 → 40 毫秒**：不再现场做 TLS 握手、线程池 1 → 4、端口先读缓存、`ps -A | grep` 换 `pidof`；每次 exec 日志带耗时
- **首页刷新按钮**（右上角 `⟳`）：重探通道 + 重读应用列表
- **应用列表加载动画**：转圈 + 7 行骨架流光
- **修复**：组件能力卡片重复、Shizuku+ADB 双申请时 ADB 级权限被漏补、授权改为一次批量补完

### v1.23

- **应用内语言选择器**：简体中文 / 繁體中文 / 跟随系统，整套界面补了繁体文案
- **Stellar 支持**：进程检测同时识别 Shizuku 与 Stellar
- **无线调试引导**：配对码配对后本机直连 adbd，拿到 `shell(2000)` 权限，不需要 root / 电脑
- **运营商相关模块下线**：国家/地区配置与 carrier_config 路径整段移除

### v1.13

- **应用预设 · 无障碍静默授权**：给指定应用绑定它的无障碍服务，那个应用一回到前台就静默把服务打开——走 Shizuku 直写 `secure settings`，不弹设置页
- 映射可增可删（添加时从已装应用里挑，「已绑定」列表可删）；本应用自己的监听服务会被自动开启

### v1.0.7

- **AppOps 写入兼容性**：同时执行 `appops set` 与 `cmd appops set`（部分 ROM 只有其中一条生效），回读改成**最多 6 次、间隔 0.5 秒轮询**——EMUI 一类的系统 AppOp 写入是异步的，一次读不到就报 `skip` 属于误判

## 已知限制

- **签名级 / 系统专属权限** shell 也无权授予，报告里的 ✕ 属正常
- **恢复只对预装（系统）应用有效**；第三方应用 `--user 0` 卸载是**真删**
- **无线调试通道需要 Android 11+**，且要求同一 Wi-Fi 下能连到本机 adbd
- 冻结的「隐藏 / 挂起」依 ROM 而异，部分深度定制系统会拦截或重启后回滚
- 各通道主要在脚本层与单元层验证过，**不同机型请自行实测**

## 免责声明

本工具会修改系统的应用状态与权限配置，属于**高风险操作**。请只在你自己的设备上、明确知道每个按钮含义的前提下使用；由此造成的数据丢失、应用异常、系统不稳定等后果由使用者自行承担。

## 协议

[GPL-3.0](LICENSE) © 2026 Yukstarlight
