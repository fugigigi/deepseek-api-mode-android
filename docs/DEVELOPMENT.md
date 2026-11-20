# 开发说明

本文面向想修改或适配本项目的开发者。用户向的说明见 [README](../README.md)。

## 构建流水线

`scripts/Build-ApiMode.ps1` 依次执行：

1. 校验 `input/deepseek-2.8.0.apk` 及其暂存副本的 SHA-256，从暂存副本重新解包。后续编译桩、注入及引用检查都使用这同一份宿主。
2. 运行 `scripts/Test-ApiMode.ps1`：
   - `New-HostStubs.ps1` 从宿主 smali 生成**仅供编译**的 Java 桩。桩只覆盖胶水层需要的公开成员，只在本机生成，不入库，也不打进 DEX。
   - 用 javac 编译 `src/`，用 d8 生成 `classes.dex`。
   - 运行 `scripts/Test-Core.ps1`（会话树、请求组装、SSE、价格、发送状态、草稿、SQLite、引用检查器），以及宿主动作补丁的组装检查 `Test-LocalActions.ps1`。
3. 在本次解包目录按唯一匹配的锚点注入 smali。任何锚点匹配 0 次或多次，构建都会失败。
4. 用 apktool 反汇编新 DEX，交给 `Check-HostRefs.py` 逐条核对：胶水层引用的每个宿主类、方法和字段都必须存在，并检查构造器归属、静态和实例访问、类和接口调用。
5. apktool 重建 APK，去掉原始 DEX 对应的两份 ART 基线配置，加入 `classes4.dex`，然后执行 16 KiB 对齐和 v2/v3 签名，再验签并检查对齐。
6. 输出到 `dist/`，并删除 `build/` 下本次创建的中间目录。加 `-KeepStage` 参数时保留这些目录，便于排查。

所有工具路径集中在 `scripts/Tools.ps1`，都可以用环境变量覆盖（`APIMODE_TOOLS`、`APIMODE_HOST_APK`、`APIMODE_JAVA_HOME` 等）。

## 思考与工具历史回传

普通追问沿发送目标的父链取历史。即使模型上轮没有搜索，只要 assistant 行有思考，也会回传 `reasoning_content`。搜索回复的 `server_tool_calls` 原样回传，每个工具步骤各自携带思考。顶层字段只携带末步思考。手机仍保存整轮思考供展示，并在收到 `step_reasoning_done` 时记录末步在字符串中的起点 `replay_start`。停止或断流后沿用已收到的内容。[思考模式](https://api-docs.deepseek.com/zh-cn/guides/thinking_mode.md) · [联网工具](https://api-docs.deepseek.com/zh-cn/guides/web_tools.md)

缺少起点的旧记录按顺序匹配工具步骤的思考前缀，全部匹配才截取后缀。官网导入行及缺少思考的旧行省略该字段。普通前缀续写关闭思考和工具，末条 assistant 只提供正文前缀；以后正常追问仍能回传该行原先保存的思考。搜索回复沿用新增续写回合的方式。

## 代码分层

| 层 | 文件 | 说明 |
| --- | --- | --- |
| 模块 | `src/local/apk2/apimode/Conversation.java` | 不可变的本地会话树（id/parent/head），schema 2，自动迁移 schema 1。负责分支、编辑、重新生成、继续生成，附件状态，以及请求消息组装（file 内容块、`server_tool_calls` 回传、`prefix`） |
| | `DeepSeekClient.java` | 基于 `HttpsURLConnection` 的 SSE 客户端：处理 thinking/effort/联网搜索、`reasoning_content`、`server_tool_event`、annotations 和用量，支持中断时保留已收到的部分。另含 Files API 上传和 `/user/balance` 查询 |
| | `LocalStore.java` | 存储目录是 `noBackupFilesDir/local-apimode/`。API 密钥用 Android Keystore AES-GCM 加密；会话分块存在 SQLite，另有设置项表，并支持列出和删除会话 |
| | `HostSnapshot.java` | 只读：沿 parent 链导入宿主当前已加载的分支，不读写官方数据库 |
| | `ApiViews.java` | 密钥和付费确认对话框、设置读取、异步执行器 |
| | `src/Apk2Settings.java` | 设置入口、API 子页和本地会话页。按宿主「数据管理」复用 `SettingItem`、组下说明、value 槽开关、`AppAlertDialog` 单选框和删除确认；会话页按「我共享的链接」复用列表行、`AppContextMenu` 和空状态 |
| 胶水（默认包，直接引用混淆后的宿主类） | `src/Apk2Hooks.java` | smali 调用的静态入口。用 Compose 快照状态 `vb8` 保存当前 API 会话，把官方会话对象替换成本地会话，并实现工具栏「API」开关、设置行和设置页路由内容 |
| | `src/Apk2Session.java` | 一个聊天屏对应一段本地会话：维护宿主行和本地 id 的映射；负责发送、确认、流式、停止，以及重新生成、继续、切分支、编辑、分享 |
| | `src/Apk2Draft.java` | 为原输入控件提供 API 专用的文本、附件和编辑状态。切换时原官方草稿仍由宿主管理 |
| | `SendState.java`、`SendPlan.java` | 管理一次付费发送的确认、取消和网络连接，预检选中的分支并固定实际请求参数 |
| | `src/Apk2Rows.java` | 构造宿主消息行：`jy`/`ly`、片段 `wha`/`zha`/`gia`，附件对象 `ls`，以及引用的 Markdown |
| | `src/Apk2Route.java`、`src/Apk2SessionsRoute.java` | API 子页和本地会话页的导航路由（`@ju9` 可序列化对象，`vb4` 对象序列化器） |
| 测试 | `test/local/apk2/apimode/CoreTest.java` | 会话树、请求组装、SSE 解析、取消 |
| | `test/HostSnapshotTest.java` + `test/wk2.java`、`test/zr.java` | 用假宿主类测试分支导入 |

模块层不依赖宿主类，可以在 JVM 上测试。胶水层只在 Android 上运行，靠桩编译、靠 `Check-HostRefs.py` 核对引用。

## 注入点与宿主约定

类名都是 2.8.0 的混淆名，路径相对构建时解包出的宿主目录（`build/host-decoded/`）。

| 注入点 | 方式 | 宿主语义 |
| --- | --- | --- |
| `smali/wk2.smali` `V(Lck2;)V` | 方法入口守卫 → `Apk2Hooks.event` | 聊天事件分发：`vj2`/`kj2` 发送、`yj2` 语音、`ak2` 停止、`sj2` 重新生成、`jj2`/`tj2` 继续、`bk2` 切分支、`oj2`/`mj2`/`zj2` 反馈、`lj2` 导出、`qj2` 朗读 |
| `wk2` `W(Ldk2;)V` | 守卫 → `citation` | 搜索引用点击 |
| `wk2` `c(Lb82;)V` | 守卫 → `input` | 输入动作：`a82` 选文件、`z72`/`x72` 图片、`s72` 移除、`u72` 编辑用户消息 |
| `wk2.y/F/P`、`wk2.S`、`bf2.A` | 输入流、退出编辑和宿主切换 | 原输入区切换至会话专用状态。离开旧宿主时作废确认及网络回调 |
| `scripts/Patch-LocalActions.ps1` | 刷新和复制的宿主回调 | 在本地会话阻止官方刷新与已定位的复制埋点，保留剪贴板动作 |
| `wk2` `k(Lsc2;)V` | 守卫 → `ui` | `jc2` 分享 → 系统分享 |
| `wk2` `t(Li73;…)Ly12;`、`h(Li73;…)Ljava/lang/Object;` | 守卫 → `attach` | 相机和粘贴的图片只在本地加入，不上传 `/api/v0/file/upload_file` |
| `smali_classes3/oy5.smali` `i(Lg72;Lbf2;Lm98;ZLem7;Lh25;I)V`，`:goto_9` | 替换 `v5`（`at`）和 `v6`（是否显示列表） | ChatSessionContent：把本地 `at` 交给原消息列表 `p42` |
| `smali/wz1.smali` `Lg72;->e()Luga;` 之后 | 替换会话 flow | 发送/停止按钮的状态跟随本地会话 |
| `smali/s8b.smali` `n(...)`、`rz6.smali` `e(...)` | 守卫 → `localRow` | 本地消息不显示反馈和朗读按钮 |
| `smali/f32.smali` `j` 的 `check-cast p1, Llm6;` 后 | 插入 → `chip` | 输入区工具栏 LazyRow 的首项是「API」开关（`s37.i`） |
| `smali/sz6.smali` `l`（SettingsPageContent）第一组原生设置项前 | 插入 → `settings` | 用同组的导航控制器打开 API 子页，入口整行显示链接图标、标题、说明与右箭头 |
| `smali/c0.smali` `j` 中注册 `az9` 之后 | 追加 → `route` | 设置导航图：用 `t27.p` 注册 `Apk2Route` 与 `Apk2SessionsRoute` 页面（`g27.b` Scaffold + `x4b.b` 居中顶栏） |

关键宿主约定：

- **消息行**：
  - 用户行用 `jy`，片段是 `ty1.b(text, files)`（REQUEST 加可选 FILE）。
  - 助手行用 `jy`，片段是 `gia`（THINK）和 `zha`（RESPONSE）。流式时用 `ly(jy)`，再改 `k54.d` / `m54.d`（`wga`）的值。
  - 状态值有 `WIP`、`FINISHED`、`INCOMPLETE`、`INTERRUPTED`、`CONTENT_FILTER`。
- **会话对象**：`at.a(zr, true)` 插入行，`at.x(false, head)` 重建可见分支，`at.H(ns.a)` / `at.I()` 设置和清除忙碌状态。`wz1.a` 取得最终 `z22` 后，活动 API 请求使用宿主 `y22.a` 停止按钮。附件的显示标识按消息 ID 与附件位置生成。
- **草稿**。官方模式使用 `wk2.c0()` 的文本、附件及编辑状态。API 模式使用 `Apk2Draft` 的独立 `xm2` 和编辑状态，原输入控件经 `wk2.y/F` 订阅它们。
- **开关**：`p82.a`（`anb`）上，`c()` 是深度思考，`a()` 是联网搜索。

## 设置页与宿主组件

API 子页参照宿主原生的「数据管理」和「个性化」设置页排版，本地会话页参照「我共享的链接」页。

| 元素 | 宿主组件与参数 |
| --- | --- |
| 页面框架 | `g27.b` Scaffold，背景 `so3.d.g`。`x4b.b(null, back, null, title, h, 3072, 21)` 居中标题。内容 padding 为 `lz9.a` = 16/12/16/16，宽度上限 `lz9.b` = 768dp |
| 分组 | 子页无分组标题。组间距 28dp。组为 16dp 圆角，行间无分隔线。组下说明为 `Spacer(8)` + `py9.c`，水平内边距 16 |
| 设置行 | `py9.b`，最小高 48。无前置图标时 padding 为 16/8/16/8。主文字使用宿主 `so3.a.f`，值为次要色。箭头 `sz6.b`。加载圈 `d41.I` 放在 28dp 的 trailing 槽 |
| 开关 | 放在 value 槽，不放在 trailing 槽：`sx5.c → 32dp`，`qgc.u(…, width 52, enabled=false, iqa.a(…), hl3)`，行本身不可点 |
| 单选 | 一行显示当前值和箭头，点击弹出 `dc8.b` 对话框：分隔线、`oy5.t` 单选行（8/4/8/4，间距 4）、单个「确认」（`da.h` 类型 1） |
| 删除 | 「⋯」或长按弹出 `rz6.b`（AppContextMenu），菜单项为 `rz6.q`，红色取自 `so3.f.b`。确认框 `dc8.b` 用「取消」（类型 2）和红字「删除」（类型 3） |
| 会话行 | 第一行和最后一行圆角，行间分隔线缩进 16。行 padding 为 16/12/8/12。标题 16/24sp，最多两行；时间 14/22sp。右侧是旋转 90° 的 `ic_ellipsis_outline`，放在 `f11.H` 中 |
| 空状态 | 32dp 图标、12dp 间距、15/25sp 次要色文字 |
| 防重复导航 | 只有当前项处于 RESUMED（`nav.b.h().k.h == qo6.e`）时才导航，与 `t10.R`、`e6` 的判断相同 |

写法约束（离线测试和构建查不出来，只在真机上出现）：

- 懒列表按 key 缓存每项第一次的 lambda，所以项内容要从 `Page` 的当前列表读取，不能依赖创建 lambda 时捕获的值。
- `SettingItem` 在同一位置会沿用首帧的插槽。值、加载状态或可点状态改变时，要换一个 group key（`Item.state`）来重新组合。开关行使用固定 key，以保留滑块动画。
- 插槽用 `new f43(content, false, key)`，不要用 `pac.N`。后者在 `SettingItem` 里会递归，直到栈溢出。
- 传给 `AppContextMenu` 的 `onDismiss`、`show` 和 `sq0` 定位器必须 remember，否则菜单一打开就会关闭。

## 侧边栏历史

默认混排官方和本地会话，切换入口在「设置 → API 模式 → 侧边栏显示」。独立分组沿用顶部置顶区。两种排法都用同一份本机历史，支持长按单条改名、置顶和删除。

- [列表适配](../src/Apk2Drawer.java) 在显示阶段组合官方历史和本地摘要，复用宿主日期分类、列表行和菜单。官方列表分页仍使用宿主数据。侧边栏使用独立的本地打开动作，设置页继续使用原有返回导航。
- [侧边栏补丁](../scripts/Patch-Drawer.ps1) 将正常浏览时的分组、空列表判断、行渲染、菜单和点击连接到模块。升级宿主时同时核对官方空历史、分页、批量选择和点击当前官方记录的情况。
- 本地 SQLite 第 4 版新增 `api_drawer`，保存聊天活动时间、侧边栏可见性、置顶状态和改名。旧数据用原保存时间初始化，检查所有分支和在导入回复上追加的 API 内容。单纯打开或切分支保留排序时间。数据库事务和删除标记覆盖快照与侧边栏索引。
- 从官方转入 API 时保存当时的标题。旧版 `Local API chat` 占位名在侧边栏读到对应官方记录后补全。手动改名有优先权。

## 数据与隐私

- 密钥只存在本机，用 Keystore 加密，只发往 `api.deepseek.com`。密钥对话框设置了 `FLAG_SECURE`，并禁止自动填充。
- API 会话存在本机数据库，在侧边栏显示时合并官方历史和本地摘要。从官方对话导入时，只复制文本，不保留官方文件 ID。
- 本地会话拦截 `rj2` 和标题／列表的官方历史刷新，也拦截复制相关埋点。`nj2` 仅放行滚动信号 `nj2.b`。这些守卫覆盖已追踪的交互，宿主其他后台网络活动仍需真机观察。

## 回归测试入口

| 检查对象 | 测试文件 |
| --- | --- |
| 付费发送防重、退出后的旧回调、上传中停止、确认参数与请求一致 | `test/local/apk2/apimode/SendStateTest.java` |
| 会话树、请求组装、仅含旧附件的历史回合、搜索后续写、分支和流式解析 | `test/local/apk2/apimode/CoreTest.java` |
| 价格与 token 估算、`latest_reminder`、上下文截断窗口、请求参数 | `test/local/apk2/apimode/PricingTest.java` |
| 官方和 API 草稿隔离、编辑时保留附件、发送失败后恢复 | `draft-test/Test-Draft.ps1` |
| 删除后旧连接尝试写回、删除事务回滚、远端文件删除队列 | `test/test_local_store_deletion.py` |
| 本地刷新和复制的宿主调用顺序、缺失成员检查 | `scripts/Test-LocalActions.ps1` · `test/Test-HostRefs.py` |

## 宿主升级（新版本 DeepSeek）时

混淆名几乎一定会变，所以按下面的顺序适配：

1. 更新 `scripts/Tools.ps1` 里的 `$HostApkSha256`，把新版本 APK 放到 `input/`，删除 `build/host-decoded/` 后重新解包。
2. 用上表「宿主语义」一列和 smali 里的 `const-string "…kt:NN"` 源码位置（例如 `ChatSessionContent`、`ChatInputToggleableToolView`、`SettingsPage`、`TermsOfServicePage`）定位新的类名和方法。设置页组件按「设置页与宿主组件」表中的源码名定位，例如 `DataControlsSettingsPage`、`DarkThemeDialog`、`SingleChoiceItem`、`AppContextMenu`、`ShareLinksManagementPage`、`AppAlertDialogV2`。
3. 按新的类名修改胶水层和 `$hostClasses` 列表，然后运行 `scripts/Test-ApiMode.ps1`。签名不符的地方会在编译时报出来。
4. 运行 `scripts/Build-ApiMode.ps1`：锚点不唯一时会报出具体的方法；`scripts/Check-HostRefs.py` 会列出缺失的成员。
5. 在真机上逐项验证：切换 API、发送与流式、停止与续写、附件、搜索、编辑与分支、设置页、侧边栏。

## 已知限制

- 余额值只显示各币种的总额，不再显示赠金和充值的明细。完整明细仍保存在 `DeepSeekClient.Balance.summary` 中。
- 联网搜索没有使用原生搜索卡片，进度以斜体文字显示，引用作为「参考来源」链接附在回复末尾。
- 上下文按估算 token 计（中文 0.6、其他 0.3、图片 1,024，见 `Pricing.java`），附件解析内容与工具结果无法预先计量，靠 64K 余量兜住。超出预算时只发最近若干轮，起点存于会话 JSON 的 `context_from`。价格表为 2026-11-20 的官方价格，调价后需与 deepseek-api-mode-web 的 `src/core/pricing.ts` 一同更新。
- 顶栏「开启新对话」在 API 模式下由 `bf2.n(gd2)` 的补丁交给 `Apk2Hooks.newChat`：本地 API 会话挂在宿主空白页上，宿主自己会判定「已经在新对话中」而不动作。
- 删除会话时远端文件经 `api_file_deletes`（SQLite v5）排队删除；编辑时移除附件不删远端文件，因为原提问仍引用它。
- 不支持朗读和点赞/点踩。续接官方对话时，官方附件无法取回，会在确认时提示跳过。
- 搜索回复点击「继续」会创建可见的续写回合，使用 flash 和已有分支上下文，不触发新搜索。普通回复使用前缀续写。确认框显示该次实际使用的模型和开关。
- 微信登录会报签名不符，因为测试包用的是本地证书。本项目没有修改任何身份或签名校验。
