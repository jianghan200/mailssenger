# Mailssenger 旧版第一性原理分析

> **分析对象**：`ca61736`（旧 Eclipse ADT 工程，源码位于 `A.UniBirham/`）及其可构建的 Gradle 基线 `235a0ee`（源码已迁移到 `app/src/main/java`，包名/applicationId 仍为 `com.mailssenger`）。
>
> **目的**：从第一性原理回答三个问题——旧产品到底想做什么、它实际做到了哪里、今天从零重构时应该保留什么、替换什么、如何验收。
>
> **阅读约定**：本文默认文件路径与行号均指 `ca61736`。例如 `activity/LoginActivity.java:186-225` 是 `ca61736:A.UniBirham/src/com/mailssenger/activity/LoginActivity.java` 的简写；`res/layout/send_mail.xml:28` 是 `ca61736:A.UniBirham/res/layout/send_mail.xml` 的简写。只有明确写“基线/当前”时才指 `235a0ee` 的工作区文件。
>
> **安全声明**：本文**不复制**任何真实密码、API key/secret、token 或个人/第三方邮箱地址。这些内容确实存在于旧代码、旧资源与 git 历史中；本文只指出位置（见 §3.5），并警告：**不要使用、不要复制、不要提交到新代码或文档；对外发布前应轮换/吊销并清理历史**。

---

## 0. 摘要（TL;DR）

| 维度 | 结论 |
| --- | --- |
| 产品意图 | 为一个在伯明翰大学读书/交换、同时使用学校邮箱与 Gmail/163 的学生，做一款“像聊天一样处理邮件”的单账号 Android 邮箱客户端；核心卖点是把邮件的异步、正式与 IM 的轻快结合（受 Hop 启发）。 |
| 旧版真正做到的 | 一条能跑通但很脆弱的 IMAP/SMTP 主链路：硬编码的 bham/Gmail/163 登录、拉取最近 10 封到本地 xUtils 数据库、按联系人聚合的“最近会话”列表、聊天气泡式阅读、邮件正文在 WebView/TextView 展示、基础发信。 |
| “社交”部分的真相 | 不是邮件能力，而是一个依赖百度云推送的专有 IM 原型：只有双方都安装 App 且拿到百度 `userId` 才能发文本消息；好友来自“新用户广播”；没有服务器源码、没有真实好友关系。今天该后端与 SDK 均已不可依赖。 |
| 为什么不能直接修旧版 | 现代 Android（目标 35、AndroidX）下旧服务/通知/权限/导出组件全部不成立；明文密码与日志泄密；IMAP 循环与 UID/未读标志逻辑有确定性 bug；SMTP 硬编码 465/SSL 且吞异常造成“假成功”；附件按钮是空实现；HTML 直接交给启用 JS 的 WebView；核心邮件功能（回复、回复全部、转发、草稿、已发送保存）缺失。 |
| 重构方向 | 保留 Java + AndroidX、现有 XML 视觉语言、包名、单账号、直连 IMAP/SMTP、聊天气泡式线程 UI、中英双语、Gmail/163/QQ/Bham 预设与手动配置、本地缓存/通知/搜索/联系人/设置；移除 Umeng、百度推送、占位远程后端、反射任务服务和 xUtils；邮件本身作为第一类数据，聊天式发送就是发送真实 MIME 邮件并保存已发送副本。 |
| 当前基线 | `235a0ee` 已完成 Gradle/AndroidX 迁移并能构建（见 §6），但业务代码与三个遗留 jar（xUtils、Umeng、百度推送）仍在，未添加测试。 |

---

## 1. 第一性原理的产品目标

### 1.1 原始文档中的目标

[LEGACY_README.md](./LEGACY_README.md)（即旧仓库根目录 `README.md`）原文：

> “Mailssenger 是我在伯明翰交换期间（2013年12月）独自写的android应用，其特点是结合社交网络与传统邮件的优点，开发出适合现代人处理信息方式的新型邮箱客户端”
>
> “能切好表达这个想法的，AppSolution在7月4日介绍了一款叫Hop的移动应用” （原文“切好”疑为“恰好”；Hop 是当时主打的“把邮件做成聊天”的应用。）

[LEGACY_APP_README.md](./LEGACY_APP_README.md)（即旧 `A.UniBirham/ReadMe.md`）的要点：

- “A email client for University of Birmingham”
- “Support Chinese and English”
- “Using IMAP and SMTP with support for GMail of Google and 163 Mail of NetEase of China”
- “You may try whether it support you email server too, but it has not been tested …”（明确承认其他邮箱未测试、不保证可用）
- 署名与日期：2013 年 11 月
- 列出的 “Related Dev Tool”：Umeng SDK、AFinal、JavaMail-Android、AFileChooser、SlidingMenu。

值得注意的第一处“文档与代码不一致”：README 列出的 AFinal、AFileChooser、SlidingMenu 在旧 app 源码中**零调用**，实际 ORM 是 xUtils，推送是未列出的百度云推送，附件选择器也从未接上（详见 §3.4）。这份自述更多是当时的技术选型愿望清单。

### 1.2 真实用户与 JTBD（Jobs To Be Done）

**人物画像**：2013 年一名在伯明翰大学的中国留学生/交换生，手机是 Android 4.x。他有一个主邮箱（`bham.ac.uk` 学校邮箱，或 Gmail，或 163 邮箱），每天在手机上处理学校通知、课程邮件、个人邮件；电脑不总在手边，移动网络不总稳定。中文联系人名需要按拼音排序，界面最好中英都能用。

**他真正想完成的事**：

1. **邮件到达时尽快看到并安全读完**：不用开电脑、不用反复手动刷新，知道是谁发的、主题是什么、正文是什么，读完自动标为已读。
2. **直接用自己的邮箱地址回信/发信**：不必切换到网页邮箱，也不要求对方使用任何新服务；对方收到的必须是普通邮件。
3. **把常用联系人当“聊天对象”一样快速触达**：按联系人看历史邮件，用熟悉的聊天界面降低写信/回信的心理门槛；这也是“社交 + 邮件”的真实诉求——**降低沟通摩擦，而不是再建一个社交网络**。
4. **离线/弱网可用**：已看过的内容留在本地，重新打开不必全部重新下载。
5. **中文场景可用**：中文联系人、拼音检索、中英文界面与正确的中文邮件编码。

**旧版满足与未满足**：第 4 点只做了很浅的本地表缓存；第 5 点基本没做完（见 §3.2 P1-2）；第 2 点发信能通但无发送记录与失败提示；第 3 点用专有推送取代了“普通邮件”，反而制造了兼容性问题；第 1 点的后台通知服务从未真正启动。

### 1.3 “社交 + 邮件”在代码里究竟对应什么

| 产品设想 | 代码中的对应物 | 证据（`ca61736`） | 实际状态 |
| --- | --- | --- | --- |
| 像聊天一样按联系人看邮件 | `ConvModel` 以 email 为主键，一条会话只存最后一条消息与时间；`RecentAdapter` 渲染最近会话；`ChatActivity` 用左右气泡展示该联系人的消息 | `model/ConvModel.java:13-29`；`adapter/RecentAdapter.java:136-189`；`activity/ChatActivity.java:180-198` | **已实现，但模型错误**：把“联系人”当成“邮件线程”，同一发件人的所有邮件被压成一条会话；首屏之外无分页。 |
| 邮件消息显示成聊天气泡 | `MsgModel` 有 TEXT/IMG/FILE/MAIL 类型；`MessageAdapter` 对 MAIL 类型使用左侧邮件卡片，对 TEXT 使用左右气泡 | `model/MsgModel.java:11-18`；`adapter/MessageAdapter.java:120-186` | **部分实现**：邮件只渲染在左侧，发出的邮件从不落库，所以没有“右侧已发送邮件”；图片/文件类型没有实现。 |
| 和 App 用户即时聊天 | 对方 `UserModel.userId` 非空时，把 `MsgModel` JSON 交给 `SendMsgAsyncTask` → `BaiduPush.PushMessage`；本机通过百度推送广播接收 | `activity/ChatActivity.java:330-354`；`push/BaiduPush.java:345-356`；`push/MyPushMessageReceiver.java:175-267` | **真实存在过的原型，依赖专有服务**：双方都得安装 App、绑定百度推送并拿到 `userId`；不是邮件，也无法在对方未安装 App 时工作。 |
| 对没有 App 的联系人也能“聊” | `userId == null` 时走 `sendMailRunnable`，用 SMTP 发一封主题为 `" no topic "` 的模板邮件（问候 + 正文 + 落款） | `activity/ChatActivity.java:434-500`（441、445-457 行） | **半成品**：能发出纯文本邮件，但不保存、无主题、无线程、无成功/失败的真实判定。 |
| 好友/联系人网络 | 百度推送绑定成功后，把新用户信息通过“全员推送”广播给所有 App 用户；接收方回发自己的 `UserModel`；联系人才写入 `UserDB` | `push/MyPushMessageReceiver.java:307-377`（354、362 行的全员广播） | **假社交**：没有关系链、没有隐私许可、没有服务器端好友表；联系人只能从收到的邮件或推送里被动积累；“Add Contact” 菜单是 `not implemented yet`。 |
| 个人资料与头像 | 头像从内置 19 张图按邮箱字符哈希选取；`UserModel` 里的 region/sex/emotion/avatar/userType 等字段基本不参与 UI | `CommonApplication.java:76-81`；`adapter/RecentAdapter.java:157`；`adapter/MessageAdapter.java:137,213`；`activity/UserInfoActivity.java:62-72` | **装饰性占位**：头像与邮箱绑定但非用户上传；`UserInfoActivity` 只展示邮箱/头像/头图，无编辑能力。 |
| 新邮件通知 | 推送聊天有新 `Notification`；后台 `NotificationService` 试图轮询新邮件，但从未被启动 | `push/MyPushMessageReceiver.java:269-299`；`service/NotificationService.java:42-62`；`CommonApplication.java:359-384` | **部分/失效**：IMAP 新邮件没有可用通知；旧通知 API 在现代 Android 不工作。 |

**结论**：旧版真正的产品主干是“单账号邮件客户端 + 聊天气泡呈现”；“社交网络”只是附着在百度云推送上的 IM/好友原型，既没有形成可迁移的资产，也无法在 2026 年继续使用。因此重构时保留“像聊天一样读信/回信”的交互与视觉，不必保留专有社交后端。**聊天式发送应当就是发一封真正的邮件**：通过 SMTP 发出，对方用任何邮箱客户端都能收到；发出的邮件写入已发送，对方回信经 IMAP 同步后回到同一线程。

### 1.4 今天的最小可爱产品（Minimum Lovable Product）

一句话定义：**在一台手机上、用一个邮箱账号，像聊天一样读邮件、像发消息一样回邮件，而且对方收到的是真正的邮件；断网能看缓存，新邮件有可靠通知，中文可用。**

最小可爱产品必须闭合的核心循环：

1. **配置账户**：选择 Gmail / 163 / QQ / 伯明翰大学（Bham）预设，或手动填写 IMAP/SMTP 主机、端口、TLS 方式；同时验证 IMAP 登录与 SMTP 发信能力；说明各服务商“应用专用密码/授权码”的要求；秘密安全保存；单账号可注销/更换。
2. **收信与缓存**：同步收件箱与已发送，分页拉取，元数据先落库、正文按需下载；离线可读已缓存内容；下拉/手动刷新和后台定时同步都能把新邮件带进列表与线程。
3. **阅读**：以现有聊天气泡/卡片视觉展示邮件线程；安全渲染纯文本与 HTML；附件可查看/下载/分享；已读/未读状态在本地与服务器双向正确；点开即读，不需要退出重进才刷新。
4. **写信与回信**：新邮件、回复、回复全部、转发；To/Cc/Bcc 校验；主题/正文；SAF 选择附件；本地草稿自动保存与恢复；SMTP 发送（UTF-8 MIME）；成功后在本地与服务器“已发送”留副本；失败明确提示并可重试。
5. **找人、找信与提醒**：联系人从邮件往来自动积累，支持拼音排序/检索；本地搜索邮件（发件人/主题/正文）；后台定时同步并通过带渠道的通知提醒新邮件，点击进入对应邮件/线程。
6. **设置与双语**：账户信息、通知开关、同步频率、语言（英文/中文真正本地化）、关于与注销；保留旧版蓝色标题栏、气泡、头像和拼音侧边栏等视觉识别，但清理演示数据与玩具页面。

**第一版明确不做**（详见 §4.4）：OAuth2 登录、多账号、POP3/Exchange、服务器端推送/IMAP IDLE、自建后端、社交/好友/专有 IM、云端草稿同步、日历/加密邮件等。

---

## 2. 旧版实现盘点（证据驱动）

### 2.1 工程结构与总体架构

- 旧工程：Eclipse ADT，`A.UniBirham/AndroidManifest.xml:1-3` 声明 `package="com.mailssenger"`、`versionCode="6"`、`versionName="1.0"`、`minSdkVersion="8"`、`targetSdkVersion="19"`。
- 应用只有一个 `applicationId`/模块；`CommonApplication` 是全局状态中心（静态账号、数据库、通知、Gson、Handler，并在 `onCreate` 初始化百度 Frontia）。
- 没有 ViewModel/Repository 层；Activity 直接 new 数据库 DAO、直接向 `MainService` 投递反射任务、直接起线程发 SMTP、直接读写 SharedPreferences。
- 依赖：`xUtils-2.6.10.jar` 做 ORM；JavaMail（`mail.jar`/`activation.jar`/`additionnal.jar`）做 IMAP/SMTP；Gson 做 JSON；Android Support v7 appcompat（旧工程内嵌源码）做界面；Umeng SDK 做统计/更新/反馈；百度 Push SDK 做推送。根目录还带了未引用的 `library-afinal`、`library-aFileChooser`、`library-SlidingMenu`。

```mermaid
flowchart TB
  subgraph UI["界面层（Activity / Fragment / Adapter）"]
    Welcome --> Login
    Login --> Main["MainActivity + ConvFragment / RecentAdapter"]
    Main --> Chat["ChatActivity + MessageAdapter"]
    Main --> MailContent["MailContentActivity"]
    Main --> SendMail["SendMailActivity"]
    Main --> Search["MySearchableActivity / ContactsActivity"]
    Chat --> UserInfo["UserInfoActivity"]
    MailContent --> Chat
  end
  subgraph Core["任务与全局状态"]
    Base["BaseActivity"] --> Svc["MainService 反射任务队列"]
    App["CommonApplication 静态账号 / DB / Handler"] --> Prefs
    Base --> Umeng["Umeng 统计 / 强制更新"]
  end
  subgraph Net["邮件与推送"]
    MailAccount["MailAccount (IMAPS 993)"]
    MailReciver["MailReciver (MIME 解析)"]
    MailSender["MailSender (SMTP 465 SSL)"]
    BaiduPush["BaiduPush / RestApi"]
    Receiver["MyPushMessageReceiver"]
  end
  subgraph Store["本地存储"]
    UserDB[(UserDB)]
    ConvDB[(ConvDB)]
    MsgDB[(MsgDB)]
    MailDB[(MailDB)]
    Prefs[(SharedPreferences)]
  end
  IMAP[(IMAP 服务器)]
  SMTP[(SMTP 服务器)]
  Baidu[(百度云推送)]
  Login -- "Task(authentication)" --> Svc
  Main -- "Task(getLatestMails)" --> Svc
  MailContent -- "Task(getOneMailContent / markSeen)" --> Svc
  Svc --> MailAccount
  MailAccount --> MailReciver
  MailAccount --> IMAP
  MailAccount --> UserDB
  MailAccount --> ConvDB
  MailAccount --> MsgDB
  MailAccount --> MailDB
  MailSender --> SMTP
  SendMail --> MailSender
  Chat -- "无 userId 或邮件模式" --> MailSender
  Chat -- "有 userId 的文本" --> BaiduPush
  BaiduPush --> Baidu
  Baidu --> Receiver
  Receiver --> Chat
  Receiver --> Main
  Receiver --> UserDB
  Receiver --> MsgDB
  Receiver --> ConvDB
  Receiver --> Notif["系统通知栏（旧 API）"]
  Login --> Prefs
  App --> Prefs
  UserDB --> Search
  MsgDB --> Chat
  ConvDB --> Main
  MailDB --> MailContent
```

### 2.2 页面与流程清单

下表路径均省略前缀 `ca61736:A.UniBirham/src/com/mailssenger/`（布局文件省略 `ca61736:A.UniBirham/`）。

| 页面/组件 | 它试图做什么 | 关键证据 | 判定 |
| --- | --- | --- | --- |
| `activity/WelcomeActivity.java`（120 行） | 全屏启动页，停留 2100ms；读 `isLogin()` 决定去 `LoginActivity` 还是 `MainActivity`；带中文调试菜单项（“主页面/登录页面/发邮件”）；Umeng 统计 | `:23,35-36,45-71,76-105,111-119` | **真实入口**。调试菜单与中英混杂是残留。 |
| `activity/LoginActivity.java`（521 行） | 输入邮箱/密码；按邮箱后缀识别 Bham/Gmail/163 并设置 IMAP/SMTP 主机；投递 `Task(MailAccount.authentication)`；成功回调里把登录状态、账号、密码、昵称、主机、服务器账号写入 SharedPreferences；帮助面板动画；网络提示；实现推送 `EventHandler` 但回调全空 | `:76-91` 初始化；`:155-245` 登录点击；`:186-225` 三个服务商分支；`:227-235` 投递认证任务；`:377-439` 成功/失败回调；`:463-510` 网络状态 | **真实但问题集中**：仅 IMAP 认证、不验证 SMTP；写死 3 家服务商；密码明文存储并打印日志；`etHost` 声明但未绑定；`rova-tech` 分支可绕过认证直接进入主页（`:161-169`）；注释中还留有真实账号密码（`:118-120`，值不在此复述）。 |
| `activity/MainActivity.java`（441 行）+ `fragment/ConvFragment.java`（75 行）+ `adapter/RecentAdapter.java`（203 行） | 以 `ConvDB.getRecentList()` 展示最近会话；onCreate 启动百度推送（`:69-71`）并投递 `getLatestMails("inbox", 10)`（`:89-91`）；PopupMenu：写新邮件、加联系人（`not implemented yet`）、新群组（`not implemented yet`）（`:423-434`）；搜索按钮启动 `MySearchableActivity`（`:391-397`）；接收推送文本并写库（`:145-214`）；双击返回键把 App 转入后台并显示常驻通知（`:291-307`） | `:63-91,103-128,145-214,320-358,363-434` | **真实但刷新不可靠**：`updateChatListView()` 是空实现（`:331-335`）；`getLatestMails` 完成后界面不主动刷新，靠 onResume 的 `updateConvFragment()`；`new_group`/`add_contact` 未实现；`initialUserDB()` 为空（`:337-342`）。 |
| `activity/ChatActivity.java`（516 行）+ `adapter/MessageAdapter.java`（298 行） | 读取 `MsgDB.getAllMsgWith(联系人邮箱)`，用左右气泡/邮件卡片展示；发送文本时若有 `userId` 走百度推送并把消息存本地，否则或切到“邮件模式”时用 `Thread` 调 `MailSender` 发 SMTP；`MsgListView` 支持下拉刷新（`onRefresh` 重新查全库），`onLoadMore` 为空；收到推送消息后保存并更新会话 | `:73-118` 接收处理；`:177-198` 加载历史；`:316-362` 发送分支；`:402-420` 刷新/加载更多；`:434-500` 邮件发送；`:206-212` 列表设置 | **真实主界面，但“聊天”是两套系统拼在一起**：`face_btn` 实际用作“切换邮件模式”的按钮（`:295-315`），图标语义错乱；发送邮件不落库、不更新会话、不检查结果却提示成功（`:456-458`）；下拉刷新无分页、无排序。 |
| `activity/MailContentActivity.java`（255 行） | 从 Intent 取邮件 JSON 的 `messageId`，查 `MailDB` 取完整记录；显示主题/发件人/时间；正文为空则投递 `getOneMailContent`；正文含 `</` 时用 WebView 加载 HTML，否则 TextView 显示；查看后投递 `markMailAsSeenToServer` | `:73-94,122-147,155-184,188-240` | **真实但危险**：WebView 默认启用 JS 且无任何清洗（`:210,228`）；用 `content.contains("</")` 猜测 HTML（`:204`）；刷新回调里用 `==` 比较字符串 `"yes"`（`:178`）；重复发送标记已读任务（`:165-167` 与 `:235-237`）；收藏按钮无逻辑。 |
| `activity/SendMailActivity.java`（119 行）+ `res/layout/send_mail.xml` | To/Cc/Subject/Body 四个输入框 + Send/Attachment 按钮；发送时从 `CommonApplication` 静态变量取 SMTP 账号，新线程调用 `MailSender.sendMail(subject, message, sendAddr, email, ccAddr, attachment)` | `:41-49` 绑控件；`:54-94` 点击；`:98-118` 线程；布局 `send_mail.xml:21-80` | **半成品**：Attachment 按钮是空分支（`:56-58`）；没有 Bcc、输入校验、加载态、成功/失败反馈、发送记录；布局预填了演示收件人/抄送地址和示例正文（`:28,39,51,62`）。 |
| `search/MySearchableActivity.java`（290 行） | 系统搜索入口 + 复用联系人列表（`fragment_contacts`）；按姓名原文或拼音前缀过滤；点联系人进入聊天；处理 `ACTION_SEARCH` 并保存搜索词；点击时清空该联系人新消息计数 | `:45-91,99-152,154-169,177-238,253-273` | **部分实现**：只能搜联系人姓名/拼音，不能搜邮件；它与 `ContactsActivity` 几乎重复。 |
| `activity/ContactsActivity.java`（218 行） | 独立的拼音联系人页（`CharacterParser` + `PinyinComparator` + `SideBar`），数据来自 `UserDB`；点击进聊天并清零新消息数 | `:61-127,139-198` | **实际不可达**：Manifest 中没有声明该 Activity（旧 Manifest 只声明了 `MySearchableActivity`），且它直接继承 `ActionBarActivity` 而非 `BaseActivity`；属于被搜索页取代的重复实现。 |
| `activity/UserInfoActivity.java`（76 行） | 根据 Intent 里的 `hisEmail` 查 `UserDB`，显示 KenBurns 头图、邮箱与默认头像 | `:56-72` | **占位页**：无编辑、无资料字段；`hisUserModel` 为空会 NPE。 |
| `activity/MainActivityDrawer.java`（188 行）+ `fragment/PlanetFragment.java`（34 行） | Android Studio 导航抽屉模板（行星列表）；在 `selectItem()` 里 new `PlanetFragment`，却注释掉了 `setArguments(args)` | `MainActivityDrawer.java:56-103,145-161`；`PlanetFragment.java:22-33` | **废弃演示代码**：`PlanetFragment` 依赖 `getArguments()`，从 `MainActivityDrawer` 进入会 NPE；没有从正常 UI 入口到达；Manifest 仍声明了它。 |
| `activity/BaseActivity.java`（105 行） | 所有页面的基类：登记 Activity 栈、设置 ActionBar、**每次 onCreate 都 `startService(MainService)`**、调用 `UmengUpdateAgent.update()` 强制更新、Mobclick 统计 | `:42-84,86-103` | **真实但过时**：把后台任务托付给 Service + 反射队列；现代 Android 的后台限制下不可靠；Umeng 强制更新回调可关闭页面。 |
| `adapter/MainListViewAdapter.java`（150 行） | 早期主列表适配器 | 仅自身定义，无任何引用 | **死代码**。 |
| 资源残留 | 大量字符串/布局属于设置、关于、反馈、引导页（如 `first_set_layout`、`about`、`feed_back_view`、`accout_set_view`、`set_*` 字符串），但没有任何 Activity 加载它们 | `res/layout/*.xml`、`res/values/strings.xml`、`res/values-zh/` | **设置页/引导页只有文案没有实现**；双语资源也没有真正补齐（见 §3.2 P1-2）。 |

**Manifest 层面的额外事实**（`A.UniBirham/AndroidManifest.xml`）：声明了 `MainActivityDrawer`、`ContactsActivity` 未声明、`InfoRetrieveService` 没有对应源码、Umeng 的 Feedback/Update 组件和百度推送的 4 个组件全部注册；`targetSdkVersion=19` 时代所有组件默认导出，没有任何 `android:exported`；申请了 `READ_PHONE_STATE`、`WRITE_EXTERNAL_STORAGE`、`WRITE_SETTINGS`、`ACCESS_COARSE_LOCATION`、`DISABLE_KEYGUARD`、`RECEIVE_BOOT_COMPLETED` 等大量超出邮件客户端需要的权限（`:3-29`、`:32-155`）。

**支撑包（`util` / `xlistview` / `contacts` / `search`）**

| 包 | 内容与引用 | 关键证据 | 判定 |
| --- | --- | --- | --- |
| `util` | `SharedPreferencesUtil`（账户/设置读写，明文密码）；`TimeUtil`（日期解析/显示）；`NetUtil`（联网判断）；`T`/`L`（Toast/日志）；`UIHelper`（页面跳转）；`DialogUtil`（连接中弹窗）；`TaskHelper`（封装任务投递）；`SendMsgAsyncTask`（推送发消息）；`HttpClientUtil`/`MultipartEntity`（远程资料上传）；`CryptUtil`（坏掉的 AES，未用）；`LoginAsyncTask`（未被使用）；`HomeWatcher`（ChatActivity 中注释掉）；`KenBurnsView`（UserInfo 头图） | `SharedPreferencesUtil.java:53-73`；`TimeUtil.java:13-41`（用 `yy-MM-dd HH:mm` 文本格式存日期再解析，解析失败时 `date.getTime()` NPE）；`CryptUtil.java:21-88`；`HomeWatcher.java:14-91`；`ChatActivity.java:154-156,169-170`；`UserInfoActivity.java:65-66` | 工具包是全局静态/Activity 依赖的杂物箱；`TimeUtil` 的年/时区/空值处理不可靠；`LoginAsyncTask`、`CryptUtil` 为死代码。 |
| `xlistview` | 从开源 XListView 改出的下拉刷新列表：`MsgListView`（聊天页使用，禁用上拉加载）、`XListView`/`XListViewHeader`/`XListViewFooter`/`MsgHeader` | `ChatActivity.java:43-44,206-212,402-420`；`xlistview/MsgListView.java`；`xlistview/MsgHeader.java:75,80`（硬编码中文提示） | 真实使用但仅覆盖聊天页；只实现 `onRefresh`（重查全库），`onLoadMore` 为空；主页面没有下拉刷新。 |
| `contacts` | `CharacterParser`（汉字转拼音）、`PinyinComparator`、`SideBar`、`SortAdapter`、`ClearEditText`、`UserSortModel` | `search/MySearchableActivity.java:99-152,177-238`；`activity/ContactsActivity.java:139-198` | 拼音联系人的可用部件，来源仅 `UserDB`；随联系人页一起保留/重做。 |
| `search` | `MySearchableActivity`（见上表）；`SearchSuggestionProvider` 继承 `SearchRecentSuggestionsProvider`，只保存历史查询词 | `search/SearchSuggestionProvider.java:5-18`；Manifest `:68-76` | 搜索历史可用但无内容建议；无法搜索邮件正文/主题。 |

### 2.3 服务、推送与远程 API

| 组件 | 作用与机制 | 关键证据 | 状态 |
| --- | --- | --- | --- |
| `Task` / `MainServiceCallback` | `Task` 保存目标 `Class`、方法名、参数、优先级、`WeakReference<Context>`；回调接口仅 `refresh(Object... args)` | `Task.java:12-96`；`MainServiceCallback.java:5-9` | 旧式反射任务总线 |
| `service/MainService.java`（196 行） | `BaseActivity` 通过 `startService` 启动；`onCreate` 起一个死循环线程，每 100ms 轮询静态 `allTask`，按优先级取任务，用 `getInstance()` 从静态实例表取对象并反射调用 `getMethod`；结果封装进 `HashMap` 经 `Handler` 回调 `MainServiceCallback.refresh`；异常只打印日志 | `:27-33,58-65,68-97,100-128,132-150,158-194` | **能工作但脆弱**：无任务取消/超时/重试/持久化；依赖精确的形参类型（`getMethod`），`Context` 可能已被回收；进程被杀即丢失所有任务；Android 8+ 后台启动限制下随时被停。 |
| `service/NotificationService.java`（176 行） | 设计为通过 `AlarmManager` 定时启动，投递 `getNewUnreadMailSet`，有新邮件时再排一个高优先级任务拉信并弹通知；内部还有一个未使用的死循环 `checkAndNotify`；`notifyNewMail` 用已废弃的 `Notification.setLatestEventInfo` | `:27-62,65-96,101-132,148-174`；`CommonApplication.java:359-384` | **基本未启用**：`startNotificationService()` 在 `CommonApplication.onCreate` 中被注释（`:147-148`），全仓库没有调用者；即使启动，用的也是旧 API 与 `AlarmManager.setRepeating`。 |
| `CommonApplication.java`（386 行） | 静态 `ACCOUNT/PASSWORD/SACCOUNT/IMAP_HOST/SMTP_HOST`；启动时 `loadUserBaseData()` 从 SharedPreferences 还原到静态变量；`onCreate` 初始化百度 Frontia、持有各 DAO、Gson（带 `@Expose` 过滤）、通知管理器、媒体播放器；`showNotification()` 生成常驻后台通知；硬编码百度 API key 与 secret | `:47-51`（密钥，不复述值）；`:62-73` 全局变量与占位 `SERVER_URL/OAUTH_TOKEN`；`:116-149` 启动；`:158-164` 载入账号；`:305-353` 通知 | 全局单例状态使测试困难；账号密钥在内存中全局可见。 |
| `push/MyPushMessageReceiver.java`（402 行） | 百度推送广播接收器：`ACTION_MESSAGE` 解析 `MsgModel` JSON；普通消息（type<10）播放声音、分发给静态 `ehList` 中的前台监听者，若无监听者则弹通知并写 DB；`MESSAGE_TYPE_NEW_USER` 把用户 JSON 落库并回发自己的 `UserModel`；`MESSAGE_TYPE_NEW_USER_RESPONSE` 存对方资料；`ACTION_RECEIVE` 处理绑定结果、设置 appId/channelId/userId 并广播“新用户”；`CONNECTIVITY_CHANGE` 分发网络状态 | `:75-172,175-267,269-299,307-401` | **旧社交核心**；强耦合百度推送与静态 Activity 监听表；在无人监听时通过 `mUserDB.getById(fromEmail)` 取用户再访问，若用户不存在会 NPE（`:200-207`）。 |
| `push/BaiduPush.java`（503 行）+ `push/RestApi.java`（84 行） | 手写百度云推送 REST 客户端：拼接 `apikey/method/timestamp` + secret 做 MD5 签名，HTTP POST 到 `channel.api.duapp.com`；提供按用户/标签/全员推送；`RestApi` 里也硬编码了 API key | `BaiduPush.java:19,42-46,81-166,345-392`；`RestApi.java:66-74` | **不可用**：旧百度云推送服务与 SDK（2014 年的 `pushservice-3.2.0`）已不适合作为新项目基础；明文 HTTP、硬编码密钥、依赖 `.so`（见 §3.4）。 |
| `api/UserAPI.java`（150 行）+ `api/MailssengerAPI.java`（12 行）+ `util/HttpClientUtil.java` + `util/MultipartEntity.java` | 通过 Apache `DefaultHttpClient` 调 `SERVER_URL` 的 `set_info/get_info/set_avatar/set_background`，带上 `token=OAUTH_TOKEN`，上传资料与头像 | `UserAPI.java:25-150`；`CommonApplication.java:69-70`；`HttpClientUtil.java:29-130` | **死代码**：`UserAPI` 在全仓库没有调用者；`SERVER_URL` 与 `OAUTH_TOKEN` 是占位 URL（与真实服务器无关）；仓库里没有服务端代码；`HttpClientUtil` 还把 `HttpClient` 对象置 `null` 后依赖 finally，实现粗糙；`UserAPI` 在 `:95` 直接打印 token。 |
| 资源/清单中的第三方组件 | Umeng Feedback/Update/统计、百度推送 Service/Receiver；`InfoRetrieveService` | `AndroidManifest.xml:74-147`；`BaseActivity.java:68-82`；`WelcomeActivity.java:111-119` | 第三方 SDK 与幽灵组件见 §3.4。 |

### 2.4 数据模型（xUtils ORM + SharedPreferences）

**ORM**：`db/BaseDB.java:41-47` 每个 DAO 构造时都调用 `DbUtils.create(context, "mailssenger_db")`；`save()` 实际调用 `saveOrUpdate()`，`update()` 失败只打印异常（`:52-101`）。没有跨表事务，也没有外键；后台任务线程和 UI 线程并发访问同一个 SQLite 文件。

| 实体 | 字段/主键 | 用途与问题 | 证据 |
| --- | --- | --- | --- |
| `model/UserModel.java` | `@Id(column="email")`，另有 userId、channelId、nickName、emotion、avatar、region、sex、userType | 联系人/用户。社交字段多数未用；新邮件发件人会自动建用户，推送好友则来自广播；没有设备通讯录导入 | `:17-58` |
| `model/ConvModel.java` | `@Id(column="email")`，avatar、name、message、newNum、time | “最近会话”。每个联系人仅一行，覆盖式保存最后消息；`newNum` 永远写 0；`compareTo` 返回 `(int)(another.time - this.time)`，时间差超过约 24.8 天会整数溢出导致排序错乱 | `:13-29,35-43,102-121` |
| `model/MsgModel.java` | 无业务主键，自动 id；receiver、sender、msgType、message、time、isNew | 统一消息流：邮件（MAIL=4）的 `message` 存 `MailModel` 的 JSON；文本消息为纯文本；图片/文件/好友请求类型只有常量 | `:10-18,28-48,59-84` |
| `model/MailModel.java` | `@Id(column="messageId")`；fromWho、toWho、ccWho、bccWho、sendDate、subject、content、attachment、flags、account、folder、uid | 完整邮件记录（`MailDB` 直接按字段存）；只有 `messageId/subject/content/attachment/flags` 标注 `@Expose`，因此被嵌入 `MsgModel.message` 的 JSON 只含这 5 个字段；`MailDB` 才是完整来源 | `:14-61` |
| `model/EntityBase.java` | int id | 仅被 MsgModel 继承；`id` 没有 xUtils 注解，依赖 xUtils 对 `id` 字段名的默认约定 | `:9-21` |

**DAO 行为**：

- `UserDB`：`getById(email)`、`getAll()`（`db/UserDB.java:21-27`）。
- `ConvDB`：`getRecentList()` 读全表后 `Collections.sort()`（依赖 `compareTo`）；`delRecent()` 与私有 `isExist()` 基本未用（`db/ConvDB.java:28-79`）。
- `MsgDB`：`getAllMsgWith(email)` 查 `sender=email OR receiver=email`，**没有 ORDER BY/LIMIT**；`getNewCount(email)` 统计 `isNew=1 AND sender=email`；`clearNewCount(email)` 把该发件人的所有新消息置旧（`db/MsgDB.java:26-95`）。新消息计数与发件人绑定，不区分收件人。
- `MailDB`：`loadUIDSet(folder)` 取某文件夹全部 uid（不区分已读/未读）；`getMailByMessageIDFromLocal`；`updateMailContent(uid, content)` 在找不到记录时会 NPE；`markMailAsSeenToLocal(uid)` **是空实现**，只 new 了一个 MailModel 就结束（`db/MailDB.java:38-45,53-70,75-124`）；`loadMailData/saveMailData` 基本未被主流程使用。
- 共享首选项 `SharedPreferencesUtil`（文件名 `mailssenger_sp`）：保存 `isLogin`、`email`、`password`（明文）、`IMAPHost`、`SMTPHost`、`mailServerAccount`、`nick`、通知/声音开关、百度 appId/channelId/userId 等；`isFirst()` 读取的 key 拼错为 `"isFisrt"` 而 setter 写 `"isFirst"`，永远返回默认 `true`（`util/SharedPreferencesUtil.java:41-49`）；`getMailServerPassword/setMailServerPassword` 有定义但没人用（`:181-189`）。
- `util/CryptUtil.java`：AES 工具，但 `encrypt()` 返回 `byte[].toString()`（对象地址字符串），`decrypt()` 用 `content.getBytes()` 当密文，硬编码密钥，本身不可逆；**全仓库没有任何调用者**。因此“没有密码加密”是字面事实（`:32-88`）。

### 2.5 关键数据流

#### A. 登录：Task(authentication) → SharedPreferences + 静态全局变量

```text
WelcomeActivity (isLogin=false)
  → LoginActivity 点击登录
    → 校验网络；按邮箱后缀设置 CommonApplication.{ACCOUNT,SACCOUNT,PASSWORD,IMAP_HOST,SMTP_HOST}
    → Task.setMethod(MailAccount.class, "authentication")
    → MainService.newTask(task) → 反射调用 MailAccount.authentication()
        → Session("imaps", host, 993, SSL) → getStore("imaps").connect(username, password)
        → 打开 INBOX（READ_ONLY）→ 返回 true/false
    → MainService Handler → LoginActivity.refresh("authentication", Boolean)
        → true：写入 SharedPreferences {isLogin,email,password,nick,IMAPHost,SMTPHost,mailServerAccount}
                 → UIHelper.showMainActivity() → finish LoginActivity
        → false：Toast “Email addrress or password is not correct…”
```

证据：`activity/LoginActivity.java:155-245,227-235,377-439`；`mail/MailAccount.java:67-109`；`service/MainService.java:68-97,158-194`。

要点：登录只验证 IMAP；SMTP 配置与凭据只写不验；所有配置都在静态变量和明文 Prefs 中各存一份；应用下次启动由 `CommonApplication.loadUserBaseData()` 从 Prefs 恢复静态变量（`CommonApplication.java:158-164`）。登录不检查密码是否为空，也不检查邮箱属于哪个服务商；不匹配任何分支时仍会用上一次留在静态变量里的主机/凭据发起认证。

#### B. 收信与阅读：getLatestMails → saveInChatDatabase → MailDB/MsgDB/ConvDB/UserDB → ChatActivity / MailContentActivity

```text
MainActivity.onCreate
  → Task.setMethod(MailAccount.class, "getLatestMails", "inbox", Integer(10))
  → MainService → MailAccount.getLatestMails("inbox", 10)
      → openIMAPFolder("inbox", readOnly=false) → getMessages()
      → for 最后 10 封（倒序遍历）:
            uid = folder.getUID(msg)
            if uid 不在 MailDB.loadUIDSet("inbox") 中:
                getOneMail(folder, uid, false)
                  → MailReciver: getFrom/getMailAddress/getSentDate/getSubject/getMailContent
                  → flags = "read" / "unread"（按服务器 \Seen）
                MailDB.save(mail)                  // 完整邮件
                saveInChatDatabase(mail)
                  → 解析 fromWho 的 "名字<email>" → 查/建 UserModel（发件人是自己则跳过创建）
                  → MsgModel{msgType=MAIL, sender=发件人, receiver=当前账号,
                              message=JSON(mail), isNew=…}
                  → MsgDB.save(msg)
                  → ConvModel{email=发件人, message=JSON(mail), time=now, newNum=0}
                  → ConvDB.saveOrUpdate(conv)
  → MainService 回调 MainActivity.refresh("getLatestMails") → updateChatListView()（空实现）
```

打开邮件：`RecentAdapter` 点击会话 → `UserDB.getById(email)` → `ChatActivity`；`MessageAdapter` 点击邮件卡片 → 把 `MsgModel.message`（邮件 JSON）传给 `MailContentActivity` → 用 `messageId` 查 `MailDB`；若 `content` 为空再投递 `getOneMailContent(folder, uid)` 下载全文并 `MailDB.updateMailContent`；展示时若含 `</` 则 WebView，否则 TextView；随后（且重复）投递 `markMailAsSeenToServer`，服务器 `\Seen` 置位，本地调用空实现 `markMailAsSeenToLocal`。

证据：`activity/MainActivity.java:89-91,320-358`；`mail/MailAccount.java:579-615,475-572,618-683,431-470,290-317`；`adapter/RecentAdapter.java:136-189`；`adapter/MessageAdapter.java:120-186`；`activity/MailContentActivity.java:155-240`。

关键缺陷（详见 §3）：

- `getLatestMails` 的循环写成 `for (i = messages.length - 1; i > messages.length - num; i--)`；当文件夹里的邮件数**少于** `num` 时会继续访问 `messages[-1]` 抛 `ArrayIndexOutOfBoundsException`（`MailAccount.java:592`）。它还把本地 UID 集写死为 `"inbox"` 而不是 `folderName`（`:597`）。
- `getOneMail` 的 `withContent` 参数被无视，列表阶段就下载全文（`:522-526`）。
- 服务器未读 UID 减去本地 UID 集合得到“新邮件”（`getNewUnreadMailSet`），所以**别的客户端标为已读的邮件永远不会被本机拉取**；本地“已读”状态又因空实现永不落库。
- `saveInChatDatabase` 用 `substring(indexOf("<")+1, lastIndexOf(">"))` 强行拆地址；遇到没有尖括号的纯地址/空发件人会抛异常（`:632-633`）；Gson 会把展示名两侧的引号、空白一起存成昵称。
- `isNew` 的判定是 `if (mail.getFlags().indexOf("unread") > 0) setNew(false) else setNew(true)`（`:657-661`）：`"unread"` 的 `indexOf` 是 0 不大于 0，`"read"` 是 -1，于是**所有邮件都被标记为新邮件**；而 UI 的未读角标又按 `MsgDB.getNewCount(sender)` 统计，与真实服务器未读并非同一概念。

#### C. 发信：SendMailActivity → MailSender（不落库）

```text
SendMailActivity 点击 Send
  → 从 CommonApplication 静态变量取 SACCOUNT / PASSWORD / ACCOUNT
  → 读取输入框（布局自带演示地址/正文）
  → new Thread(sendMailRunnable).start()
      → new MailSender(username, password)
          → mail.transport.protocol=smtp, mail.host=SMTP_HOST, 固定 port=465,
            SSL socketFactory, mail.smtp.auth=true, 使用 Session.getDefaultInstance
      → sender.sendMail(subject, message, sendAddr, email, ccAddr, attachment)
          → 构造 MimeMessage；From=sender；setDataHandler(text/plain body)
          → 若 attachment 满足 attachment != null && attachment != ""：改成只含附件的 Multipart（正文丢失）
          → 设置 To / CC（逗号拆分）；Transport.send(message)
          → 任何异常在 MailSender 内部被 catch，仅打印，不向上抛出
  → 不写 MailDB / MsgDB / ConvDB，不保存到服务器 Sent 文件夹，不提示成功/失败
```

聊天页内的邮件发送路径（`ChatActivity.java:434-500`）额外做了两件事：用固定主题 `" no topic "`，套上“Dear 昵称 / Best wishes 落款 / This mail is send by Mailssenger”的模板，并在 `sendMail` 返回后**无论真实成败**都弹 `Mail has been send successfully!`（`:458`）。

证据：`activity/SendMailActivity.java:53-118`；`activity/ChatActivity.java:434-500`；`mail/MailSender.java:58-149`。

#### D. IM 文本聊天：本地落库 + 百度推送 + 前台监听/后台通知

```text
ChatActivity 点击发送（联系人 userId 非空且未切到邮件模式）
  → 构造 MsgModel{sender=我的邮箱, receiver=对方邮箱, msgType=TEXT, message=文本}
  → MessageAdapter/列表立即追加气泡；MsgDB.save(msg)；ConvDB.saveOrUpdate(conv)；清空输入框
  → SendMsgAsyncTask(json, 对方 userId).send()
      → 后台线程 BaiduPush.PushMessage(json, userId)
      → HTTP POST channel.api.duapp.com（签名、api key、secret）
  → 对方设备：MyPushMessageReceiver.onReceive(ACTION_MESSAGE)
      → Gson 解析 MsgModel → parseChatMessage():
          · msgType < 10：播放声音；若静态 ehList 非空则逐个 onChatMessage
          · 若 ehList 为空：弹旧式 Notification，写 MsgDB，写/更新 ConvDB
  → 前台 MainActivity/ChatActivity 的 EventHandler.onChatMessage
      → ChatActivity 过滤 receiver，把消息追加到气泡并落库；MainActivity 更新会话
```

“好友发现”流程（`MyPushMessageReceiver.java:217-265,307-377`）：百度绑定成功 → 保存自己的 `UserModel` 并把它作为 `MESSAGE_TYPE_NEW_USER` **推送给所有用户** → 收到该广播的客户端保存对方并回复 `MESSAGE_TYPE_NEW_USER_RESPONSE`，携带自己的 `UserModel` → 对方落库。没有用户列表接口、没有同意流程、没有删除好友逻辑；`add_contact` 菜单项是 `not implemented yet`。这也是“自建后端”实际上只剩占位 URL 与百度推送的原因。

#### E. 通知（设计意图 vs 实际）

- 设计意图：`NotificationService` 用 `AlarmManager.setRepeating(..., 2*60*1000, ...)` 每 2 分钟启动（`CommonApplication.java:359-384`），查未读 UID 集合 → 有新邮件就拉取并弹 `"you got N new mail!"`（`NotificationService.java:65-96,148-164`）。
- 实际：`startNotificationService()` 只在 `CommonApplication.onCreate` 的注释里出现（`:147-148`），无其他调用者，所以**新邮件 IMAP 轮询通知从未运行**。唯一真实工作的通知来自百度推送消息（`MyPushMessageReceiver.showNotify`）与“双击返回键进入后台”的常驻通知（`CommonApplication.showNotification`）。
- 两者都使用已废弃的 `new Notification(...)`/`setLatestEventInfo`/`RemoteViews`，没有通知渠道，`PendingIntent` 也没有现代可变性标志；在 Android 8+ 无渠道的通知无法显示，在 Android 12+ 目标 31 以上无 mutability 的 `PendingIntent` 还会直接抛异常。

### 2.6 “真实 / 部分 / 虚假或失效”总表

| 能力 | 判定 | 依据 |
| --- | --- | --- |
| 启动页与登录跳转 | 真实 | `WelcomeActivity` + `SharedPreferencesUtil.isLogin` |
| IMAP 登录认证（仅 bham/Gmail/163，硬编码） | 真实但过时 | `LoginActivity.java:186-235`；`MailAccount.authentication()` |
| 拉取收件箱最近 10 封并缓存 | 部分 | 循环/UID/已读逻辑有 bug；只取最近 10 封 |
| 最近会话列表 | 真实（模型错误） | `ConvModel` 按联系人聚合；`newNum` 恒 0；刷新空实现 |
| 聊天式邮件气泡 | 部分 | 只展示收到的邮件；发出的邮件不落库；文本消息才是真“聊天气泡” |
| 发邮件（To/Cc/Subject/Body） | 部分 | 可发但无校验/记录/反馈；附件空实现 |
| 附件收发 | 虚假 | 发送按钮空分支；解析类有附件方法但从未调用 |
| 邮件正文下载/HTML 展示 | 真实但危险 | 按需 `getOneMailContent`；WebView 无清洗、JS 开启 |
| 标记已读 | 部分/失效 | 服务器置位可用；本地为空实现，状态不同步 |
| 联系人列表/拼音检索/联系人搜索 | 部分 | 仅来自邮件发件人与推送好友；搜不了邮件；`ContactsActivity` 不可达 |
| 中文/英文双语 | 部分/名义上 | 只有默认英文资源；`values-zh` 仅 Umeng 文案；Java 中散落中文 |
| 设置页 | 虚假 | 只有字符串/布局残留，没有设置 Activity |
| 新邮件后台通知 | 失效 | `NotificationService` 从未启动；旧通知 API 不适用 |
| App 内 IM 文本聊天 | 原为真实（依赖百度），现不可用 | 需要双方绑定百度推送；无服务器源码 |
| 好友/加好友/群组 | 虚假 | 广播式“新用户”问候；菜单项 `not implemented yet` |
| 用户资料/头像编辑 | 虚假/占位 | 哈希头像 + 只读 `UserInfoActivity` |
| 远程资料 API（UserAPI） | 死代码 | 无调用者、占位 URL、无服务端 |
| 统计/更新/反馈 | 真实（第三方，已过时） | Umeng SDK 调用与 Manifest 组件 |
| 调试菜单、抽屉/行星页、MainListViewAdapter | 死代码/演示残留 | 见 §2.2 |

---

## 3. 缺口、失效与风险（按优先级）

优先级定义：**P0** 不解决就无法完成核心任务或会造成凭据/隐私泄露；**P1** 功能存在但不可靠或严重损害体验；**P2** 工程清理项。

### 3.1 P0：阻断性问题

**P0-1 专有的“社交后端”不可用，且复刻无意义**
- 证据：`push/BaiduPush.java` 调 `channel.api.duapp.com`（`:19`），`pushservice-3.2.0.jar` 与三个 ABI 的 `libbdpush_V1_0.so`/`libbspatch.so` 是 2014 年的百度云推送 SDK；`CommonApplication` 启动时调 `FrontiaApplication.initFrontiaApplication`（`:123`）；`api/UserAPI.java` 的所有接口指向占位 `SERVER_URL` 且无调用者；仓库没有后端源码；`RestApi`、Manifest 与源码中硬编码了百度/Umeng 密钥。
- 影响：IM 文本、好友发现、绑定、推送通知全部依赖已失效的第三方服务；新设备（尤其 arm64 设备，因 `.so` 只提供 armeabi/mips/x86）可能根本无法加载。
- 要求：整体删除，不尝试续用；聊天气泡发送改为真实 SMTP 邮件，接收改为 IMAP 同步，通知由本地同步/WorkManager 驱动。

**P0-2 凭据与隐私泄露（旧代码与 git 历史均有，本文不复述值）**
- 明文密码：`LoginActivity.java:389-396` 把密码写入 `SharedPreferences`；`SharedPreferencesUtil.java:64-73` 原样保存；`CommonApplication.java:63,160` 放进静态变量；`AndroidManifest.xml:32` 设置 `allowBackup="true"`，可被系统备份带走。
- 日志泄密：`LoginActivity.java:180-181` 打印账号/密码；`:199-224` 三处 `System.out.println` 再打印密码；`MailAccount.java:73-75` 构造时打印用户名/密码；`MailSender.java:98-100` 打印收件人、主题与完整正文；`UserAPI.java:95` 打印 token。
- 硬编码密钥：`CommonApplication.java:50-51` 的百度 API key/secret；`push/RestApi.java:66` 的 API key；`AndroidManifest.xml:148-156` 的 Umeng/百度 meta-data。密钥均为公开/默认值级别的硬编码，且已进入历史。
- 真实账号与个人邮箱：`LoginActivity.java:118-120` 的注释里留有一组真实邮箱账号+密码；`res/values/strings.xml:69` 留有个人邮箱地址；`res/layout/send_mail.xml:28,39` 预填了第三方邮箱地址；`push/MyPushMessageReceiver.java:354` 写死了一个全员广播用的伪收件地址。**这些值已在 git 历史和旧提交中出现，移除当前文件并不能让它们消失。**
- 无效加密：`util/CryptUtil.java` 实现的 AES 不可用（`byte[].toString()` 不是密文），且零调用者。
- 要求：新实现使用 Android Keystore 保护密码；日志中禁止出现密码/token/正文；关闭或排除备份；清理演示文案与地址；**在外部发布前轮换/吊销已暴露的 key 与账号密码，并视发布范围清理 git 历史**。

**P0-3 服务商支持写死，现代邮箱认证现实未处理**
- 证据：`LoginActivity.java:186-225` 只按 `contains("bham.ac.uk")`、`endsWith("gmail.com")`、`endsWith("163.com")` 三个分支设置主机；没有 QQ 预设；`etHost` 字段声明却未绑定，无手动主机/端口/TLS 配置；IMAP 永远 993+`imaps`（`MailAccount.java:79-89`）；SMTP 永远 465+SSL（`MailSender.java:68-73`）；登录只验 IMAP，不验 SMTP。
- 现代现实：Gmail 对开启两步验证的账号使用“应用专用密码”，强制 OAuth 的账号无法用密码登录；163/QQ 邮箱通常需要先在网页端开启 IMAP/SMTP 并使用“授权码/客户端专用密码”而非登录密码；学校和自建服务器可能要求 587+STARTTLS 或 143+STARTTLS。旧版既没有这些提示，也没有 OAuth，因此大量真实账号登录/发信会失败（且 SMTP 失败会被吞掉，见 P0-5）。
- 要求：预设（Gmail/163/QQ/Bham）+ 手动主机/端口/安全模式；保存前同时验证 IMAP 与 SMTP；明确引导应用专用密码/授权码；**OAuth 明确不在第一版范围，并在 UI/README 中如实说明限制**。

**P0-4 收信正确性与同步机制存在确定性 bug**
- `getLatestMails` 的倒序循环在邮件数 < 请求数时越界（`MailAccount.java:592`）；`messages` 也可能为 null。
- 本地 UID 集硬编码为 `"inbox"`（`:597`）；`getNewUnreadMailSet` 在异常路径返回 `null`（`:236`），上层直接 `size()`；`checkNewMailFromServer` 只处理未读，且用“未读 UID − 本地 UID”判断新邮件，导致**其他客户端已读的新邮件永远不会被下载**（`:172-237`）；阅读时本地标记为空实现（`MailDB.java:38-45`），所以本地已读/未读状态永远不真实。
- 所有邮件 `isNew` 都被算成 true（`MailAccount.java:657-661`），未读角标与已读状态是两套不一致的口径；`MsgDB.clearNewCount` 按“发件人”清未读，只覆盖该联系人全部消息。
- 列表抓取时就下载全文（`withContent` 被忽略，`:522-526`），10 封之外无分页；每个 `getOneMail` 都新建/关闭 Store 的管理缺失（`getIMAPStore` 连接失败仍返回对象，后续可能 NPE）；`openIMAPFolder` 未关闭文件夹与连接；无连接/读超时；读取时以 `READ_WRITE` 打开 INBOX（`getLatestMails` 里 `openIMAPFolder(folderName, false)`）。
- 地址解析脆弱：`saveInChatDatabase` 在没有 `<`/`>` 时会抛 `StringIndexOutOfBoundsException`（`:632-633`）；发件人为空/多地址也会出错。
- 拉取完成后 `MainActivity.refresh` 调用的 `updateChatListView()` 是空的（`:331-335`），新邮件不会立即出现在首页，必须切走再回来触发 `onResume → updateConvFragment()`。
- 要求：按 UID/UIDVALIDITY 分页同步元数据、按需下载正文；以服务器 `\Seen` 为准并在本地持久化；修复循环与空值；刷新后即时更新 UI；对地址/MIME 解析使用 JavaMail 的 `InternetAddress`，不再手切字符串。

**P0-5 发信与附件链路不可靠 / 虚假成功**
- `MailSender.java:68-76` 写死 465+SSL，无 587+STARTTLS/其他端口；使用 `Session.getDefaultInstance`，同一进程内可能复用首次的 Session/Authenticator，换账号或改密码后凭据可能陈旧；没有连接/写超时。
- 异常在 `MailSender.sendMail` 内部被 `catch` 并只打印（`:145-148`），调用方无从判断失败；`ChatActivity.java:456-458` 仍提示“发送成功”；`SendMailActivity` 既无成功也无失败提示；`Transport.send` 前不校验 To/Cc/邮箱格式，空收件人异常同样被吞。
- 附件：`SendMailActivity.java:56-58` 的点击分支为空；`MailSender` 用 `attachment != ""` 做引用比较（`:114`），有附件时 `setContent(_multipart)` 覆盖了先前的正文（`:105-118`，**正文丢失**），`addAttachment` 只接受文件路径/`file://`（`:41-48`），无法处理 SAF `content://`；收信侧 `MailReciver.saveAttachMent` 硬编码写 `/mnt/sdcard/<fileName>` 且无权限、无文件名清洗、从未被调用（`:274-365`）。
- 发出的邮件不写任何本地表，也不 `APPEND` 到服务器 Sent 文件夹；界面没有“已发送”入口；SMTP 正文用平台默认编码的 `body.getBytes()` 且未显式声明字符集（`MailSender.java:106-107`），中文主题/正文编码不可靠；`ChatActivity` 固定主题 `" no topic "`。
- 要求：重写发信为可观测的发送流程（验证→MIME 构建→SMTP→本地/服务器 Sent→失败状态可重试）；显式 UTF-8；SAF 附件；为附件与正文同时存在于 MIME multipart 中编写测试。

**P0-6 WebView 与邮件内容处理存在安全与正确性风险**
- 证据：`MailContentActivity.java:204-228` 只要正文包含 `</` 就 `loadDataWithBaseURL(null, content, "text/html", "utf-8", null)`，没有 `WebSettings.setJavaScriptEnabled(false)`、没有 `setAllowFileAccess(false)`、没有 HTML 清洗、没有远程图片拦截、没有 `WebViewClient`（链接可能在 WebView 内跳转）；邮件正文来自外部发件人，等同加载不可信 HTML/脚本。
- 其他内容问题：`MailReciver.getMailContent` 把 `multipart/alternative` 里的纯文本与 HTML 全部拼接进同一个 `StringBuffer`（`:160-186`），既不区分也不保证顺序/字符集；`MailReciver.isNew()` 的语义与返回值相反（`:213-236`）且未被使用；`getFrom()` 假定 `getFrom()` 非空（`:48-58`）；`getSentDate()` 对空日期会 NPE（`:130-134`）；`MailDB.updateMailContent` 在 uid 查不到时 NPE（`:58-63`）。
- 要求：按 MIME 结构解析（prefer HTML 或纯文本，按 `Content-Type` 判断，显式处理 charset）；对 HTML 做白名单清洗、禁用 JS/文件访问、默认阻止远程图片，外部链接先确认再用系统浏览器打开；`getMailContent` 与内容下载失败要有明确错误状态。

**P0-7 现代 Android 平台不兼容（基线仍带着旧实现）**
- 旧 Manifest `targetSdkVersion=19`、`minSdkVersion=8`（`:3`），无运行时权限申请；`checkSelfPermission/requestPermissions` 在旧源码中零出现。危险权限（`READ_PHONE_STATE`、`WRITE_EXTERNAL_STORAGE`、`ACCESS_COARSE_LOCATION`、`WRITE_SETTINGS`）多数是推送/统计遗留，用户一启动就会被要求授予与邮件无关的敏感权限（旧系统安装时全部授予）。
- 通知：`setLatestEventInfo` 已废弃且不可用（`NotificationService.java:159`；`MyPushMessageReceiver.java:294`；`CommonApplication.java:318-352`）；没有 `NotificationChannel`；`PendingIntent.getActivity(..., 0)` 在 target 31+ 缺可变性标志；没有 `POST_NOTIFICATIONS` 运行时权限处理。
- 后台：`BaseActivity` 每次创建都 `startService(MainService)`（`:56-58`）；`MainService` 用 `onStart(Intent,int)` 与长驻线程轮询，无前台通知、无 `onStartCommand` 返回值；Android 8+ 后台执行限制、Doze、进程回收都会让任务丢失。`AlarmManager.setRepeating` 轮询同样不可依赖。
- 清单：旧 Manifest 没有 `android:exported`；`SearchSuggestionProvider`、各 Service/Activity 默认导出，`BaseActivity` 也被声明为 Activity。基线虽补了部分 `exported`，但组件/权限仍是旧的。
- 要求：迁移到 AndroidX 组件模型；删除多余权限、只保留必要权限；通知用 `NotificationCompat`+渠道+运行时权限；同步改用 `WorkManager`；扫描合并后的 Manifest 确保每个组件显式 `exported` 且最小暴露；不再使用 `org.apache.http.legacy`（基线 `app/build.gradle:30-31` 仍启用）。

**P0-8 核心邮件能力缺失**
- 没有回复（Reply）、回复全部（Reply All）、转发（Forward）、草稿（Draft），也没有在阅读页提供任何回复入口；`SendMailActivity` 只有新邮件且没有 Bcc。
- `MainActivity` 的“Add Contact”“New Group”只弹 `not implemented yet,please use send new mail` / `not implemented yet`（`:423-434`）。
- 没有“已发送”视图；没有已读/未读切换；没有邮件搜索（搜索页只查联系人）；没有分页/加载更早邮件；没有手动刷新入口（`XListView` 只在聊天页）。
- 要求：把回复/回复全部/转发、已发送保存、草稿（至少本地自动保存与恢复）、邮件搜索纳入第一版核心流（见 §4.4/§5）或明确记录延后项，不能用未实现按钮冒充功能。

### 3.2 P1：正确性、数据与体验问题

**P1-1 数据模型与一致性**
- `ConvModel` 以联系人为主键覆盖最后消息（`ConvModel.java:13-29`），把同一发件人的不同主题、不同线程混成一条会话；`newNum` 始终写 0；按时间排序的 `compareTo` 有 `int` 溢出风险（`:117-121`）。
- `MsgModel` 不排序（`MsgDB.getAllMsgWith` 无 ORDER BY），聊天记录顺序依赖 SQLite 隐含顺序；`MsgDB.getNewCount` 只看 sender（`:59-69`），多收件人/自己给自己发信时会失真。
- 邮件正文下载后只更新 `MailDB`，嵌入 `MsgModel.message` 的 JSON 快照仍是旧内容；`MailModel` 的 `@Expose` 只导出 5 个字段（`MailModel.java:14-52`），导致快照缺 from/to/date/uid，后续想靠快照恢复会丢信息。
- 四个 DAO 各自创建 `DbUtils` 实例并分别写表，没有事务；后台同步线程与 UI 同时读写，`saveInChatDatabase` 中途失败会留下半套数据（有 Msg 无 Conv 等）。
- 空值崩溃点（示例）：`RecentAdapter.java:145` 对 `item.getMessage()` 无空判断；`:179-183` 找不到 User 时 `u.getEmail()` NPE；`MainActivity.java:189-199` 推送文本找不到用户仍访问 `user.getAvatar()`；`MessageAdapter.java:266-270` 的 `getFaceMap()` 在为空时返回 `null`，任何形如 `[xx]` 的短文本都会在 `.containsKey` 处 NPE（`CommonApplication.java:295-299`，`mFaceMap` 从未被填充）；`MessageAdapter.java:137,213` 对 `sender.charAt(1)` 假设邮箱至少 2 字符；`MailContentActivity.java:80-82` 对可能为 null 的查询结果直接 `.size()`；`UserInfoActivity` 对可能为 null 的 `hisUserModel` 直接解引用；`PlanetFragment.java:26` 对 null `getArguments()` 解引用。
- `MessageAdapter` 里邮件卡片每次 `getView` 都重新 inflate（`:120-121`），文本气泡用 `setTag(int key)` 缓存 holder，类型复用逻辑不完整；`RecentAdapter` 用 `email.charAt(1)%18` 取头像（`:157`）。
- 要求：邮件/联系人/线程/附件/草稿使用清晰 schema 与事务；避免在 UI 层做可能抛异常的解析；为空、格式异常、短邮箱、无网络等建立防御式测试。

**P1-2 双语与本地化名不副实**
- README 声称 “Support Chinese and English”，但旧 `res/values-zh/` 只有 `umeng_common_strings.xml` 与 `umeng_update_string.xml` 两个 Umeng 文件（合计 25 条 `<string>`），**没有应用自身的中文 `strings.xml`**；应用文案只存在默认英文 `res/values/strings.xml`。
- 同时 `ca61736` 的 Java 源码中有约 424 行含中文字符（硬编码 Toast、菜单、注释如“主页面/登录页面/发邮件”“网络连接已断开”“账号已过期，请重新登录”），而 `MsgHeader.java:75,80` 等控件又硬编码中文；结果既不是完整英文也不是完整中文。
- 设置相关字符串（通知、声音、头像显示、隐私、退出登录、关于等）大多没有对应页面。
- 要求：全部用户可见文案进入资源：`values/` 英文 + `values-zh/` 中文；处理通知渠道名、错误信息、日期/时间格式；清理演示字符串并替换为真实设置页。

**P1-3 演示数据、死代码与产品残留**
- `res/layout/send_mail.xml:28,39,51,62` 预填第三方邮箱与示例正文；`res/values/strings.xml` 留有旧版本号/关于/个人联系方式；`activity/WelcomeActivity.java:76-105` 有中文调试菜单；`MainActivity.java:400` 的 “Hello” Toast。
- `MainActivityDrawer`/`PlanetFragment` 是 Android Studio 模板；`MainListViewAdapter`、若干未使用布局（`first_set_layout`、`about`、`feed_back_view`、`accout_set_view` 等在 Java 中零引用）以及随库带入的资源增加维护成本；`InfoRetrieveService` 无源码；`ContactsActivity` 未注册；`MailSetting`、`MainListViewAdapter`、`CryptUtil`、`LoginAsyncTask`、`UserAPI`、`MailssengerAPI`、大量工具方法无调用者。
- 版本口径不一致：旧 Manifest `versionName="1.0"`，`strings.xml` 写 `V1.2.3`，git 历史有 `Milestone 0.31`；基线 `app/build.gradle` 已改为 `versionName '2.0.0'`。
- 要求：删除死代码/死资源/演示数据；保留的每个页面与按钮都必须可达且有真实行为。

**P1-4 连接与资源管理**
- `MailAccount` 的 `getIMAPStore()` 在 `connect` 失败后仍返回 store（`NoSuchProviderException` 后继续用 null）；`openIMAPFolder` 在 `getFolder` 失败后直接 `imapFolder.isOpen()`，可能 NPE；`getOneMailContent`/`getOneMail`/`getLatestMails` 没有在 finally 关闭 Folder/Store；无超时；多次登录/同步并发可能各自开连接。
- 没有网络可用时的错误展示仅靠 `NetUtil`/Toast；没有重试策略、退避或离线队列；Service 被系统杀死时正在执行的任务静默消失。
- 要求：连接生命周期集中管理（try-with-resources 语义），设置连接/读超时；使用 WorkManager 重试与唯一任务名；对离线/超时/认证失败分别建模。

### 3.3 P2：工程清理项

- `Task` 反射任务机制无类型安全、无取消/超时、参数必须精确匹配；`MainService` 每 100ms 轮询浪费电量。
- `SharedPreferencesUtil` 的 `editor` 复用单例、所有写入都 `commit()` 同步落盘；键名 `isFisrt` 拼写 bug；`getMailServerPassword` 冗余。
- 大量 `System.out.println` 与 `printStackTrace` 留在生产路径；BuildConfig/DEBUG 日志未区分；异常被吞（`MainService`、`MailSender`、`UserAPI`、`MyPushMessageReceiver` 等）。
- 旧 `AndroidManifest.xml` 有重复权限声明（`INTERNET`、`READ_PHONE_STATE`、`WRITE_EXTERNAL_STORAGE`、`ACCESS_WIFI_STATE` 等重复出现）；`BaseActivity` 也在 Manifest 注册为可启动 Activity。
- 基线仍保留过期文档引用：`app/build.gradle:30` 注释提到的 `docs/ROADMAP.md` 不存在。
- 要求：随重构一起清除；不把“以后再说”留成公开秘密。

### 3.4 遗留依赖与库清单（是否真的被引用）

| 依赖/库 | 旧版位置 | 是否真正被引用 | 处置建议 |
| --- | --- | --- | --- |
| Umeng SDK（统计/更新/反馈） | `umeng_sdk.jar`；`BaseActivity.java:18-21,68-82,94-102`；`WelcomeActivity.java:6,111-119`；`MailContentActivity.java:16,108-117`；Manifest `:86-98,148-151` | **是**。统计、强制更新（每次 Activity 创建）、Feedback Activity 都在编译与运行路径中；基线仍有 3 个源文件引用并列入 `app/build.gradle:60` | **删除** jar、所有调用、Manifest 组件/meta-data、相关布局/动画/字符串/`values-zh` Umeng 文案。新需求没有统计/强制更新要求。 |
| 百度云推送 SDK + 原生库 | `pushservice-3.2.0.jar`；`armeabi/libbdpush_V1_0.so`、`libbspatch.so`；`mips/...`；`x86/...`；`push/*`；`CommonApplication.java:26,35-36,122-126,237-243`；`MainActivity.java:19-20,69-71,112-113`；Manifest `:100-145,154-155` | **是**。MainActivity 一启动就 `PushManager.startWork`，接收器与 REST 客户端均在使用；基线仍有 3 个源文件引用，并保留 `app/libs/pushservice-3.2.0.jar` 与 `.so` | **删除**整个 `push` 包、jar、`.so`（仅三套旧 ABI，无 arm64-v8a）、Manifest 的 Service/Receiver/Activity/meta-data、权限。 |
| xUtils ORM 2.6.10 | `xUtils-2.6.10.jar`；`db/BaseDB.java` 等 4 个 DAO；4 个 model 的 `@Column/@Id/@Expose` 相关注解 | **是**。全部本地持久化都依赖它（8 个源文件）；基线仍引用并列入 `app/build.gradle:59` | 用 `SQLiteOpenHelper` + DAO/事务替换；移除 jar 与 xUtils 注解；旧数据库无迁移价值（尤其不能迁移明文密码），升级直接重建。 |
| JavaMail（`mail.jar`、`activation.jar`、`additionnal.jar`）与 `JSSEProvider` | `A.UniBirham/libs/`；`mail/MailAccount.java`、`MailReciver.java`、`MailSender.java`；`JSSEProvider.java` | **是**。IMAP/SMTP 唯一实现；基线已改为 Maven 的 `com.sun.mail:android-mail:1.6.7` / `android-activation:1.6.7`（`app/build.gradle:55-56`），旧 `mail.jar` 已不在当前 `app/libs` | 保留“JavaMail 直连”方向，但删除 `JSSEProvider`（引用不存在的 Harmony 内部类）并从 Maven 依赖获取；不要使用 `Session.getDefaultInstance`/硬编码 SSL provider。 |
| Gson | `gson-2.2.4.jar` | **是**。消息/邮件 JSON 序列化 | 基线已升级到 `com.google.code.gson:gson:2.11.0`（`app/build.gradle:54`），保留。 |
| Android Support v7 appcompat / support-v4 | 旧工程内嵌 `android-support-v7-appcompat/` 与 `libs/android-support-v4.jar`；`project.properties:15` 只显式引用了 appcompat 库工程 | **是**（appcompat 被引用；旧 `.classpath` 同时列出 support-v4.jar） | 基线已迁 AndroidX（`androidx.appcompat:1.7.0`、`androidx.drawerlayout:1.2.0`）；旧的 vendored 源码不必保留。 |
| SlidingMenu | 根目录 `library-SlidingMenu/` | **否**。app 源码零 import；`project.properties` 不引用；只有颜色/尺寸字符串残留 | 未使用；不迁移。抽屉实际来自 Support/AndroidX DrawerLayout 示例。 |
| AFileChooser | 根目录 `library-aFileChooser/` | **否**。零引用，附件按钮是空实现 | 不迁移；用 SAF（`ACTION_OPEN_DOCUMENT`）。 |
| AFinal | 根目录 `library-afinal/` | **否**。只在 README 里被列为工具；实际 ORM 是 xUtils | 不迁移；删除。 |
| Apache HttpClient（`org.apache.http`、`HttpClientUtil`、`MultipartEntity`、`UserAPI`） | `util/HttpClientUtil.java`、`util/MultipartEntity.java`、`api/UserAPI.java`；基线 `app/build.gradle:30-31` 仍 `useLibrary 'org.apache.http.legacy'` | **半引用**：`HttpClientUtil`/`MultipartEntity` 只被无调用者的 `UserAPI` 使用，`UserAPI` 本身零调用 | 删除 `api`、`HttpClientUtil`、`MultipartEntity` 与 `useLibrary`；新代码无 HTTP 后端调用。 |
| XListView / MsgListView（vendored 源码） | `xlistview/*`；`ChatActivity.java:43-44,206-212` | **是**（聊天页的下拉刷新） | 不是已失效的第三方服务；可在保留视觉的前提下用 AndroidX `SwipeRefreshLayout` 替换，或保留但需适配现代触摸/嵌套滚动。 |
| 第三方示例布局/动画/字符串 | Umeng 的布局、动画、`values-zh` 文案；`umeng_*` 资源 | 是随 SDK/Manifest 一起打包 | 随 Umeng 删除而清理。 |

**`235a0ee` 基线仍保留的遗留依赖**（`app/build.gradle` 与基线源码）：`umeng_sdk.jar`、`pushservice-3.2.0.jar`、`xUtils-2.6.10.jar` 仍作为 `files(...)` 依赖编译（`app/build.gradle:58-61`），`MainActivity.java:19-20,70-71` 仍调用百度 Push，`BaseActivity.java:68-82` 仍调用 Umeng 更新，8 个类仍 import xUtils。迁移只解决了“用 Gradle 能编译”，并未移除这些依赖。

### 3.5 凭据/隐私泄露点速查（仅位置，不含值）

| 类型 | 位置（`ca61736`） | 处理 |
| --- | --- | --- |
| 真实邮箱账号 + 密码（注释） | `LoginActivity.java:118-120` | 不复述、不使用；视为已泄露并轮换 |
| 密码写入日志 | `LoginActivity.java:180-181,199-224`；`MailAccount.java:73-75` | 新代码彻底删除 |
| 密码明文持久化 | `LoginActivity.java:389-396`；`SharedPreferencesUtil.java:64-73`；`CommonApplication.java:63,160` | 改为 Keystore 加密存储 |
| 邮件正文/收件人日志 | `MailSender.java:98-100` | 删除或仅在调试构建做脱敏日志 |
| token 日志 | `UserAPI.java:95` | 模块整体删除 |
| Umeng/百度 API key、secret | `CommonApplication.java:50-51`；`push/RestApi.java:66`；`AndroidManifest.xml:148-156` | 删除并轮换；清理 Manifest |
| 个人邮箱地址 | `res/values/strings.xml:69` | 替换为占位/联系入口或删除 |
| 演示收件人/抄送/正文地址 | `res/layout/send_mail.xml:28,39,51,62` | 清空布局演示值 |
| 应用备份开关 | `AndroidManifest.xml:32`（`allowBackup="true"`）；基线 Manifest 仍是 true | 关闭备份或配置排除规则（并禁止备份凭证） |
| git 历史 | 上述内容存在于 `ca61736` 及更早提交 | 对外发布前评估过滤历史；至少轮换全部密钥/密码 |

---

## 4. 若今天从零重构会如何取舍（接下来的实现计划）

原则：**保留产品的“感觉”和已验证可行的技术方向，替换所有依赖专有服务、过时 Android API 与不可靠数据模型的部分。** 不为了“兼容旧代码”复制旧架构。

### 4.1 保留

| 保留项 | 具体做法 | 为什么 |
| --- | --- | --- |
| Java + AndroidX | 继续 Java 17、AndroidX、Gradle；`AppCompatActivity`、`ViewModel/LiveData`（或等价观察者）、`RecyclerView`、`SwipeRefreshLayout` 等按需使用 | 现有代码与团队路径延续；AndroidX 是当前唯一可维护的基线，避免引入 Kotlin 重写成本 |
| 应用身份 | 应用名 `Mailssenger`、`applicationId/package com.mailssenger`；保留旧图标与蓝色标题栏/气泡/头像/拼音侧边栏的视觉语言，并补齐加载态、空态、错误态 | 延续产品识别与 2013 年的设计资产；旧界面本身是其最完整的资产 |
| 单账号 | 与原版一致：同时只配置一个活动邮箱账号，支持注销与重新登录 | 符合原始定位，显著降低凭证存储、同步与 UI 复杂度；多账号不是第一版目标 |
| 直连 IMAP/SMTP（JavaMail） | 使用 `com.sun.mail:android-mail`/`android-activation`；IMAPS/STARTTLS 与 SMTPS/STARTTLS 都支持；保存前同时验证 IMAP 与 SMTP | 不依赖任何中间服务器；对方收到的是普通邮件；这是旧版唯一真正成立的主干 |
| 聊天气泡式线程 UI（按联系人/线程进入） | 保留气泡、邮件卡片、时间分组与联系人入口；但展示内容来自真实邮件线程 | “像聊天一样处理邮件”是产品差异点，不需要专有协议也能实现 |
| 真正的双语 EN/ZH | 默认 `values/` 英文、`values-zh/` 中文覆盖全部用户可见文案（含通知、错误、日期、设置）；不再只翻译 Umeng | README 承诺与真实用户需求；成本低、收益高 |
| 服务商预设 + 手动配置 | 预设 Gmail、163、QQ、Bham（Bham 的旧主机作为预设起点并允许修改）；提供手动 IMAP/SMTP 主机、端口、TLS 模式；在设置/引导中说明应用专用密码/授权码 | 覆盖原始三家 + QQ + 任意学校/自建邮箱；旧版硬编码与不支持 QQ 是明确缺口 |
| 本地缓存 | 邮件元数据/正文、联系人、草稿与同步状态落入 SQLite；离线可读已缓存邮件 | 移动网络不可靠；也是搜索与通知的数据来源 |
| 通知 | `NotificationCompat` + 渠道 + 运行时权限；新邮件/同步失败可通知；点击直达对应邮件/线程 | 邮件客户端的核心价值之一是及时提醒 |
| 搜索与联系人 | 本地搜索邮件（发件人/主题/正文缓存）与联系人（姓名/拼音/邮箱）；联系人从往来邮件自动维护 | 修复旧版“只能搜联系人”的缺口；拼音是中文用户强需求 |
| 设置 | 账户信息/注销、通知开关、同步频率、语言（跟随系统或应用内）、关于/版本；让旧字符串中的设置项真正落地 | 旧版只有字符串没有页面；这些是完整产品所必需 |
| 手动刷新 + 视觉反馈 | 列表下拉刷新与重试；同步中、失败可重试；不再依赖“退出再进”刷新 | 旧版刷新 bug 与体验缺陷的直接修复 |

### 4.2 替换 / 移除

| 旧实现 | 新方案 | 理由与要点 |
| --- | --- | --- |
| Umeng 统计/强制更新/反馈；百度推送 IM/好友/通知；`CommonApplication` 里的 Umeng/百度初始化与密钥 | **全部移除**：无统计、无强更、无反馈 SDK、无百度推送、无 Frontia、无 `.so`/jar/Manifest 组件；不引入新统计 SDK | 旧服务不可用、密钥泄露、权限/隐私负担大；新需求不依赖它们 |
| `push/*`、`SendMsgAsyncTask`、`LoginAsyncTask`、`CommonApplication` 的 `SERVER_URL/OAUTH_TOKEN`、`api/UserAPI`、`HttpClientUtil`、`MultipartEntity` | **全部移除**；不设自建后端、不做远程好友/资料 | 无服务器源码、占位 URL、零调用；避免在客户端重新造一个聊天协议 |
| “聊天消息” | **一条聊天气泡 = 一封真实的 MIME 邮件**：通过 SMTP 发给联系人；接收方可用任意邮箱客户端收取；发出的消息保存为 Sent 邮件（本地 + 服务器 `APPEND`），并写线程关系（`In-Reply-To`/`References`）；接收的回复经 IMAP 同步回到同一线程 | 这才是“社交 + 邮件”的正确实现：不要求对方装 App，也不需要专有后端；也是旧版“无 userId 时走邮件兜底”的彻底化 |
| 邮件按联系人聚合（`ConvModel` 主键=email） | **拒绝“一个联系人 = 一条会话”的存储模型**：每封邮件独立记录（`message_id`、folder、`uidvalidity`、`uid`、`from/to/cc/bcc`、subject、date、body 引用、flags、`in_reply_to`/`references`）；线程按 RFC 邮件头（缺失时按规范化主题）归并；联系人可以从往来邮件派生。UI 仍从联系人/线程进入聊天式视图 | 旧模型会把不同主题、不同对话混在一起，丢失群发/抄送关系，无法正确回复/转发；邮件语义以邮件头为准，展示层再“聊天化” |
| 反射 `Task` + `MainService` + `BaseActivity.startService` + Handler 回调 | **Repository + 后台 `Executor`（单线程 IO 或固定线程池） + `WorkManager`**：周期同步（最小 15 分钟，受系统调度）、手动一次性刷新、通知 Worker；UI 订阅结果/状态，主线程更新 | 去掉反射、静态任务队列与常驻 Service；满足后台限制、可重试、可测试；取消“每次打开 Activity 都 startService” |
| xUtils ORM 与模型注解 | **SQLiteOpenHelper + DAO + 事务**：账户/配置（非密码）、mails、mail_bodies、attachments、contacts、drafts、sync_state；唯一约束 `(account_id, folder, uidvalidity, uid)` 与 `message_id`；UIDVALIDITY 变化时重置该文件夹的 UID 映射并重同步 | 旧 ORM 已停更、注解侵入模型、无事务；新 schema 明确支持分页、线程、附件、已发送与草稿；不迁移旧库（尤其不迁移明文密码） |
| SharedPreferences 明文密码 + 静态 `CommonApplication.PASSWORD` + 模型内密码 | **Android Keystore 加密存储**：Keystore 生成不可导出 AES 密钥，对密码做 AES-GCM 加密，密文+IV 存于私有存储；只在网络操作时短暂解密；不写日志/不备份；注销时清除密文与密钥别名。`allowBackup=false` 或排除敏感文件 | 满足“无明文凭据、无泄漏日志”；共享静态密码改为 `CredentialStore` 注入 |
| `CryptUtil` | 删除；不为加密而加密；使用 Keystore + Android 标准加密 API | 旧实现不可逆且无调用者 |
| 旧通知（`new Notification`、`setLatestEventInfo`、`RemoteViews`）与 `AlarmManager.setRepeating` | **NotificationCompat.Builder + NotificationChannel + PendingIntent（`FLAG_IMMUTABLE`）+ `POST_NOTIFICATIONS`（API 33+）**；通知由同步结果触发；提供通知开关 | 现代 Android 必需；通知内容需本地化、点击进入正确邮件；避免常驻“后台运行”通知与不可靠轮询 |
| 附件按钮空实现 / `FileDataSource` / `/mnt/sdcard` | **Storage Access Framework**：发送用 `ACTION_OPEN_DOCUMENT`（多选）读取 `content://` 流、`OpenableColumns` 拿文件名与大小、`ContentResolver.getType` 拿 MIME；草稿保存持久 URI 权限；接收附件写入应用私有缓存后通过 `FileProvider` 分享/打开；MIME 用 `MimeMultipart` 正确组合正文+附件，显式 UTF-8 | 无需存储权限；适配分区存储；修复正文丢失与路径硬编码；可测试 |
| 用 `content.contains("</")` 判断 HTML、WebView 直加载 | **按 MIME Content-Type 解析**：`text/plain` 与 `text/html` 分开保存/展示；HTML 经白名单清洗（去 script/事件属性/危险 URL），WebView 禁用 JS、文件访问与不受控内容；默认阻止远程图片或给出“显示图片”选择；链接由用户确认后用外部浏览器打开；无法安全渲染时退化为纯文本 | 防止邮件 HTML 执行脚本/访问本地文件/跟踪像素；修复正文拼接与字符集问题 |
| To/Cc/Subject/Body 全部手填、无校验；`no topic` | 地址用 `InternetAddress.parse`/`validate` 校验并规范化；To/Cc/Bcc 至少一个有效收件人；主题为空时提示（回复/转发自动 `Re:`/`Fwd:`）；回复/回复全部/转发自动带 `In-Reply-To`/`References` 与原引用正文；Bcc 不写入发送头；SMTP 失败显示原因并可重试/保留草稿 | 完整邮件流程的基础；避免静默失败和错误提示 |
| 硬编码服务商与端口 | 预设对象包含 `imapHost/imapPort/imapSecurity`、`smtpHost/smtpPort/smtpSecurity`；手动模式可编辑；**保存前分别验证 IMAP 与 SMTP**；错误分类（网络/TLS/认证/配置）；首次引导解释应用专用密码/授权码；OAuth2 不在第一版，界面/README 如实说明 | 覆盖真实服务商差异；避免旧版“后缀写死、SMTP 永远 465、假成功” |
| 演示数据、行星抽屉、调试菜单、未使用布局/资源/适配器 | 删除 `MainActivityDrawer`/`PlanetFragment`、`MainListViewAdapter`、旧 setting/feedback 布局和资源、预填地址与正文、`rova-tech` 分支、调试菜单；保留/重做与真实功能对应的 XML 布局；补齐空态/加载态/错误态并做基本可访问性与触控尺寸打磨 | 降低维护成本；让每个可见按钮都有真实行为；保留旧版视觉身份而非旧版残留 |
| 历史遗留的密钥与账号 | 删除所有硬编码；轮换/吊销 Umeng/百度 key；更换/停用已泄露的邮箱密码；对外发布前清理或重建 git 历史；用 secret 扫描做门禁 | 旧值已进入历史，不轮换等于持续泄露 |

### 4.3 目标架构（建议）

```mermaid
flowchart LR
  UI["AndroidX UI\nActivities / Fragments / RecyclerView"] --> VM["ViewModel / 状态暴露"]
  VM --> Repo["MailRepository / AccountRepository\n线程、草稿、联系人、搜索"]
  Repo --> DB[("SQLiteOpenHelper + DAOs\nmails / bodies / attachments / contacts / drafts / sync_state")]
  Repo --> Cred["CredentialStore\nAndroid Keystore (AES-GCM)"]
  Repo --> Mail["JavaMail 客户端封装\nIMAP / SMTP，TLS + 超时"]
  Mail --> Servers[("IMAP / SMTP 服务器")]
  Repo --> WM["WorkManager\nSyncWorker / NotifyWorker"]
  WM --> Repo
  WM --> Notif["NotificationCompat + Channel"]
  UI --> SAF["SAF 选择/保存附件"]
  SAF --> Repo
```

建议的职责边界：

- **数据层**：`MailDao`、`ContactDao`、`DraftDao`、`SyncStateDao` 只做 SQL 与映射，不开网络；`MailRepository` 负责合并数据库与网络结果，写入在事务中完成。
- **同步**：`SyncWorker`（`CoroutineWorker` 不适用则用 `Worker`）周期性执行，约束网络可用；手动刷新用一次性 `OneTimeWorkRequest`；同一时间只允许一个同步任务（唯一工作名 + `ExistingWorkPolicy.KEEP/REPLACE`）。同步流程：先取服务端 UID/FLAGS 元数据 → 与本地 diff → 拉取缺失正文（按需/分页）→ 写入事务 → 发通知事件；写操作（标已读、发送、APPEND Sent）失败可重试，不与拉取互相阻塞。
- **认证/凭据**：`CredentialStore` 只暴露“保存密码/读取密码/清除”，不向 UI 泄露明文；账户验证同时测试 IMAP 与 SMTP，而不是只测 IMAP。
- **网络**：JavaMail 是唯一网络客户端；设置连接/读超时；每个操作独立 Store/Folder 生命周期并可靠关闭；不引入自建 HTTP 后端或第三方统计 SDK。
- **UI**：View 层只负责渲染状态与收集输入；不再在 Activity 中拼 SQL/反射/直接起线程；沿用 XML 视觉资源，但用现代组件替换过时控件与 Activity 基类。

### 4.4 第一版范围（供实现与验收对齐）

**必须完成（第一版 DoD 的范围）**

1. 单账号配置：Gmail/163/QQ/Bham 预设 + 手动 IMAP/SMTP；应用专用密码/授权码引导；IMAP 与 SMTP 双重验证；Keystore 加密保存；注销/切换账号。
2. 收件箱与已发送同步：分页（先元数据后正文）、本地缓存、离线阅读、下拉/手动刷新、后台 `WorkManager` 周期同步；以 UIDVALIDITY+UID 正确判断新邮件与已删除/已读状态。
3. 聊天式线程视图：线程按邮件头归并，按联系人/线程进入；收件与发件均以气泡/卡片呈现；时间、未读态、加载/失败态正确。
4. 阅读：安全纯文本/HTML 渲染、标已读/未读（本地 + 服务器）、附件查看/下载/分享、从阅读页回复/回复全部/转发。
5. 撰写：新邮件/回复/回复全部/转发；To/Cc/Bcc 校验；主题/正文；SAF 多附件；本地草稿自动保存/恢复/删除；UTF-8 MIME 发送；成功后写本地 Sent 并 `APPEND` 到服务器 Sent（若服务器不支持/失败则明确标记仅本地已发送并可重试）；失败可见且可重试。
6. 联系人、拼音与搜索：从邮件自动维护联系人；联系人拼音排序/搜索；本地邮件搜索（发件人/主题/正文缓存）。
7. 通知：新邮件通知渠道、权限、点击进入对应邮件/线程、通知开关；不依赖常驻 Service。
8. 设置：账户信息/注销、通知、同步频率、语言（中/英）、关于/版本；全部本地化。
9. 清理：移除 Umeng/百度/UserAPI/xUtils/Apache HttpClient/演示数据/未使用页面；修复 Manifest 权限与导出；基线保留的旧 jar 全部移除。

**第一版明确不做（必须诚实说明）**

- **OAuth2**（Gmail 等）：第一版只用“密码/应用专用密码/授权码”方式；强制 OAuth 的账号不支持，需在引导与 README 中写清，不伪造 OAuth 入口。
- 多账号、账户聚合收件箱。
- POP3、Exchange/EWS、CalDAV/日历、PGP/S/MIME。
- 自建后端、服务器推送/IMAP IDLE、实时在线状态、好友/群组/专有 IM、远程资料 API。
- 云端草稿同步（IMAP Drafts 仅作为后续增强；第一版草稿保存在本地）。
- 完整文件夹管理、标签、规则、富文本编辑器、模板/签名管理（简单固定签名可选，不作为验收项）、附件预览器（先系统打开/分享）。
- 统计/崩溃上报 SDK 与强制更新。

---

## 5. 验收标准（Definition of Done）

以下每条均可验证；命令默认在工作区根目录执行。目标环境：JDK 17、当前 Gradle 项目、Android 模拟器/真机（至少覆盖 API 23、26、33、35 各一台或等价矩阵）。

| # | 验收项 | 可验证方式 |
| --- | --- | --- |
| 1 | **可构建**：干净检出后 JDK 17 下 Gradle 构建成功并产出调试 APK | `./gradlew clean :app:assembleDebug` 退出码 0；产物存在于 `app/build/outputs/apk/debug/app-debug.apk`；构建日志无 error；确认 `compileOptions` 为 Java 17，`compileSdk/minSdk/targetSdk` 与基线一致（36/23/35，或评审通过的更新值） |
| 2 | **测试通过**：纯 JUnit 单元测试 + GreenMail 集成测试 + DB/UI 测试均可运行且全绿 | `./gradlew :app:testDebugUnitTest` 成功；测试报告中用例数 > 0、失败/跳过为 0；CI 或本地脚本可重复执行；集成测试使用本地 GreenMail IMAP/SMTP，不访问真实邮箱 |
| 3 | **无死 SDK/遗留库**：Umeng、百度推送、xUtils、Apache HttpClient 与相关资源/原生库/清单项全部移除 | `app/libs` 不含 `umeng_sdk.jar`、`pushservice-3.2.0.jar`、`libbdpush_V1_0.so`、`libbspatch.so`、`xUtils-2.6.10.jar`；`grep -R "com.umeng\|com.baidu\|com.lidroid.xutils\|org.apache.http" app/src` 无应用代码命中（测试依赖除外）；`app/build.gradle` 无 `useLibrary 'org.apache.http.legacy'`；Manifest 无 Umeng/百度组件与权限；APK 用 `unzip -l` 不含上述 jar/so |
| 4 | **无硬编码凭据/个人数据**：HEAD 中不存在真实密码、API key/secret、token、个人/第三方邮箱地址或演示地址 | 对 `app/src`、`app/build.gradle`、Manifest、资源做正则与人工扫描：无硬编码密码/密钥/token；无旧 Umeng/百度 key（含 meta-data）；`send_mail.xml` 无预填地址/正文；`strings.xml` 无个人邮箱；对旧提交中的凭据已完成轮换/吊销（在发布清单中记录），公开发布前已处理 git 历史 |
| 5 | **密码安全存储与日志洁净**：密码不以明文出现在 Prefs/DB/日志/备份中 | 登录后检查 `shared_prefs` 文件：密码字段为密文或不可读；`adb logcat` 在登录、同步、发信、读信过程中检索不到密码明文/授权码/完整正文；`allowBackup=false` 或备份规则排除凭证文件；注销后旧密文不可解密且被清除；API 28+ 实机验证 Keystore 正常 |
| 6 | **账户配置与验证**：预设+手动均能配置；IMAP/SMTP 均在保存前验证；错误信息可行动；应用专用密码/授权码说明可见 | 对 Gmail/163/QQ/Bham 各预设检查主机/端口/安全模式；手动配置连接本地 GreenMail（如 `localhost` 自定义端口）成功；错误密码、错误主机、只通 IMAP 不通 SMTP 三种情况均有明确错误且不保存半成品配置；引导文案明确应用专用密码/授权码与 OAuth 不在第一版 |
| 7 | **IMAP 收信正确**：分页、新邮件判断、已读状态、UTF-8 与边界情况正确 | 用 GreenMail 预置 >10 封邮件（中文主题/发件人、纯文本、HTML、带附件、已读/未读）：首次同步只拉元数据并按页加载；<10 封不会崩溃；新邮件、移动端已读状态在重新同步后一致；本地标已读后 GreenMail 端 `\Seen` 置位，反向亦然；UIDVALIDITY 变更不重复/不丢失；断网时已缓存邮件仍可打开 |
| 8 | **安全阅读与附件**：HTML 不执行脚本、不自动加载/不访问本地文件；附件可查看/下载/分享 | 用含 `<script>`、`onerror`、远程 `<img>`、`file://` 链接的测试邮件验证：无脚本执行、无本地文件请求、远程图片默认不加载；链接经确认后用外部浏览器打开；附件列表、下载、打开/分享可用；纯文本邮件显示正常 |
| 9 | **发送与线程完整**：新邮件/回复/回复全部/转发、附件、失败重试、Sent 保存均可用，且对方收到的是标准邮件 | GreenMail 接收测试：To/Cc/Bcc 正确（Bcc 不泄露在头部）、中文主题/正文 UTF-8 正确、多附件字节一致、正文与附件同时存在；回复/全部/转发带正确的 `In-Reply-To`/`References` 与收件人集合；发送失败（GreenMail 拒收/断网/错误 SMTP 认证）显示错误并可重试/保留草稿；成功后本地 Sent 有记录且服务器 Sent（若支持）有 APPEND 副本；聊天式气泡发出的邮件到达同一收件箱并在原线程呈现 |
| 10 | **草稿、搜索、联系人与拼音** | 撰写中杀进程/重启后草稿可恢复；发送/删除后草稿消失；联系人从收到/发出的邮件自动出现；按姓名、拼音首字母、邮箱均可找到；邮件搜索覆盖主题/发件人/正文缓存并给出正确结果 |
| 11 | **通知与后台同步符合现代 Android** | 目标 API 上创建通知渠道；Android 13+ 首次请求 `POST_NOTIFICATIONS` 并正确处理拒绝；新邮件同步后通知出现、点击进入对应邮件/线程；通知开关生效；`WorkManager` 周期任务在重连/重启后仍存在且带网络约束；全程无常驻前台服务、无崩溃；Android 12+ 无 `PendingIntent` mutability 异常 |
| 12 | **Manifest 最小权限与组件安全** | 检查合并后 Manifest：仅保留邮件功能必需权限（如 `INTERNET`、`ACCESS_NETWORK_STATE`、`POST_NOTIFICATIONS` 等，无位置/电话状态/存储/写设置/开机启动等遗留权限）；每个 `<activity>/<service>/<receiver>/<provider>` 显式 `android:exported`，不需要导出的均为 false；无 Baidu/Umeng 声明；`InfoRetrieveService` 等幽灵组件不再存在 |
| 13 | **双语与 UI 清理**：英文/中文完整覆盖；无硬编码文案、无演示页；旧视觉语言保留 | 切换系统语言（或应用内语言设置）检查所有页面/对话框/通知/错误文案均为目标语言且无乱码；源码中用户可见字符串只从资源读取；无行星抽屉、调试菜单、预填演示地址/正文或“not implemented yet”占位；空态/加载态/错误态可见；主要页面在 API 23/35 上无布局截断/不可点击 |
| 14 | **端到端验收证据**：本地 GreenMail + 模拟器完成完整主流程并留存证据 | 在模拟器上使用本地 GreenMail：配置手动账号 → 同步 → 阅读 HTML/附件邮件 → 标已读 → 回复全部并附附件 → 发送 → 在 GreenMail 端确认收到并检查线程/已发送 → 触发通知；提交操作步骤、截图（建议 `docs/screenshots/`，只含测试数据，禁止真实账号/邮箱）与结果记录 |
| 15 | **文档与提交**：README 覆盖配置、应用专用密码/授权码、OAuth 限制、构建与测试命令；改动按逻辑提交 | `README.md`（或 `docs/`）说明支持服务商、应用专用密码/授权码步骤、第一版不支持的 OAuth、架构与测试命令；`git log` 有清晰提交；构建产物/密钥/`.env` 不入库；`git status` 干净 |
| 16 | **端到端测试矩阵**：核心测试覆盖以下场景并全部通过 | 单元：地址校验、MIME 构建/解析（正文+附件/UTF-8/HTML/纯文本）、线程归并、服务商预设、同步 diff（含 UIDVALIDITY）、加密存储逻辑；集成：GreenMail 登录/收信/标已读/发信/APPEND；DB：迁移/事务/查询（Robolectric 或 instrumented）；至少 1 条 UI 冒烟测试通过 |

> 说明：验收命令中的 `:app:testDebugUnitTest`、GreenMail/Robolectric 依赖与测试目录在当前基线尚未建立（`app/src/test` 为空），属于本计划要新增的部分；第 1 条是当前基线已经满足的基础构建项。

---

## 6. 当前状态 / baseline

> 本节是 `235a0ee` 基线的快照。工作区随后可能已并行开始重构，实时状态以 `git log` / `git status` / 最新代码为准。

- **基线提交**：`235a0ee`（`build: migrate Mailssenger from Eclipse ADT to Gradle + AndroidX`）。旧 `A.UniBirham/` 源码整体迁移到 `app/src/main/java/com/mailssenger/`，根目录的 `library-*` 与 `android-support-v7-appcompat` 不再纳入当前工程。
- **基线构建**：据基线记录，`./gradlew :app:assembleDebug` 已成功；APK 位于 `app/build/outputs/apk/debug/app-debug.apk`（本次分析未重新运行构建）。Gradle Wrapper 为 `gradle-8.13-bin.zip`，AGP `8.13.0`，`compileSdk 36`、`minSdk 23`、`targetSdk 35`、`versionName '2.0.0'`、Java 17（`app/build.gradle:5-28`、`build.gradle:1-4`）。
- **基线依赖**：AndroidX appcompat `1.7.0`、drawerlayout `1.2.0`、Gson `2.11.0`、`com.sun.mail:android-mail:1.6.7`、`android-activation:1.6.7` 已接入；同时**仍显式编译** `xUtils-2.6.10.jar`、`umeng_sdk.jar`、`pushservice-3.2.0.jar`（`app/build.gradle:50-63`），`app/libs` 仍带三套 ABI 的百度 `.so`。
- **基线代码与测试**：在 `235a0ee` 中，核心业务类仍是旧实现（`LoginActivity/MainActivity/ChatActivity/MailAccount/MailSender` 行数与 `ca61736` 一致），仍有 Umeng/Baidu/xUtils 引用与旧通知/权限/服务代码；Manifest 只局部补了 `android:exported`，目标 API 已提高到 35，但旧实现尚未替换；`app/src/test` 为空，没有任何自动化测试；`docs/` 只有两份旧 README；`app/build.gradle:30` 提到的 `docs/ROADMAP.md` 当前不存在。
- 本文件为 `docs/LEGACY_ANALYSIS.md`，是后续重构与验收的第一性原理基线；本次分析只新增此文件，未改动其他文件、未运行构建、未提交。

---

*完。*

---

## 7. 2.0.0 实现结果与范围对照（2026-12-16 追加）

> 本节是对第 4.4/5 节初始计划的实现后复盘；前文保持分析时的原始视角，不追改历史结论。实际验收证据见 [VERIFICATION.md](VERIFICATION.md)，最终用户文档见 [README.md](../README.md)。

**已交付**：

- 构建现代化：Gradle 8.13/AGP 8.13、JDK 17、AndroidX、JavaMail for Android、WorkManager、Robolectric 测试；旧 jar/SDK/源码模块/生成物删除。
- 账号与安全：单账号预设 + 手动 IMAP/SMTP，IMAP 与 SMTP 双重校验，Keystore AES-256-GCM 密码，退出清理；旧硬编码凭据未带入工作树。
- 邮件引擎：INBOX + Sent 同步（50/30 封），先元数据后正文；未读保持（`peek`）；UIDVALIDITY 记录/校验；Sent APPEND + Message-ID 去重；删除/tombstone；附件按需下载。
- 使用体验：按联系人聚合聊天式线程；邮件详情安全渲染（无 WebView/JS，链接确认）；新邮件/回复/全部回复/转发（Reply-To、线程头）；SAF 多附件；联系人与拼音；本地搜索；通知渠道、权限拒绝回退、通知点击直达邮件。
- 双语：英文 + 简体中文（`zh-rCN`）完整资源；截图见 `docs/screenshots/` 与 `docs/screenshots/zh/`。
- 测试：32 个（18→32）覆盖单元、GreenMail IMAP/SMTP 集成、Robolectric SQLite/Repository；模拟器 API 27 端到端记录见验证文档。

**相对第 4.4/5 节计划的明确偏差（有意延后，不是声称已完成）**：

- 草稿自动保存/恢复/删除未实现（`SendMailActivity` 离开即丢失未发送内容；README/ROADMAP 已写明）。
- 设置中没有应用内语言切换（当前跟随系统）和同步频率选项（后台固定 15 分钟）；“语言支持”通过系统语言 + 双语资源满足。
- 会话按联系人聚合，未按 `References`/主题自动分线程（计划中的“按邮件头归并”是理想方案，最终选择了更简单可靠的聊天模型）。
- 只验证 API 27 模拟器；没有完成计划中的 API 23/26/33/35 测试矩阵、TLS 公共服务器测试、真实 Gmail/QQ/163/Outlook/Bham 账号验证、Robolectric UI/WorkManager 测试与 1 条自动化 UI 冒烟测试（UI 仅手工验证；WorkManager 在模拟器日志中验证）。
- 转发不自动带原附件；草稿箱/Outbox 重试未实现；`Mark all read` 等小功能未做。
- 第 16 项要求列出的 `SyncStateDao`/CoroutineWorker/本地草稿表等设计未按原文实现：最终用 SQLiteOpenHelper + 原生 Worker + JavaMail 同步实现，测试覆盖等价核心路径。
- 旧版登录界面/错误提示/部分旧布局的完全像素级保留不是目标；保留了品牌色（珊瑚色 ActionBar）、头像、气泡与原图标/欢迎页。

**未改变的排除项**：OAuth2、多账号、POP3/Exchange/日历、自建后端、IMAP IDLE/推送、远程资料 API、统计/崩溃 SDK、云端草稿、文件夹管理、富文本编辑等，均按计划第一版不做。
