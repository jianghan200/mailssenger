# Mailssenger

> **把邮箱当聊天来用。**  
> 2013 年伯明翰大学学生的 Android 邮箱实验，2026 年按第一性原理重新实现。

Mailssenger 原本是一个 2013–2014 年的 Eclipse/ADT 学生项目：想用“聊天”的方式处理传统邮件，支持伯明翰大学邮箱、Gmail、163，中文/英文界面，IMAP/SMTP 直连。旧版只完成了半条链路，且依赖已经停服的百度云推送和 Umeng SDK。

这个仓库保留了原项目的产品意图、包名、视觉语言与图标，把数据层、邮件引擎、后台同步和所有主流程按现代 Android 重新实现；没有 Mailssenger 服务器，不依赖任何已停服的后端。

- 应用 ID / namespace：`com.mailssenger`
- 版本：`2.0.0`（versionCode 8）
- 技术栈：Java 17、AndroidX AppCompat、JavaMail for Android、SQLiteOpenHelper、WorkManager、Android Keystore、SAF
- 构建：Gradle 8.13 / Android Gradle Plugin 8.13，`compileSdk 36`、`minSdk 23`、`targetSdk 35`

## 现在它能做什么

- **直连邮箱**：配置 IMAP/SMTP 登录并校验两个服务器；内置 Gmail、163、126、Yeah、QQ、Foxmail、Outlook/Microsoft 365、iCloud、Yahoo 以及伯明翰大学（旧邮件服务器）预设，任何其他邮箱都可以手动填写服务器、端口和安全方式。
- **聊天式收件箱**：本地缓存的邮件按联系人聚合成会话列表，显示最近一封的摘要、时间和未读数。
- **邮件即聊天气泡**：每个气泡都是真实的 MIME 邮件，收到的在左侧、发出的在右侧；点开是完整邮件详情。
- **完整收发**：同步收件箱和已发送文件夹（若服务器提供）；撰写、回复、全部回复、转发；回复会携带 `In-Reply-To` / `References` 线程头；回复遵守 `Reply-To`。
- **服务器 Sent 保存**：发送成功后搜索服务器 Sent 中是否已有同 `Message-ID` 的自动保存副本，没有则通过 IMAP APPEND 写入；服务器没有 Sent 文件夹或 APPEND 失败时，发送仍然成功，但邮件会明确标记为“仅保存在本机”。删除本地尚未同步的已发送邮件时会按 Message-ID 清理服务器副本，并用 tombstone 防止之后的 Sent 同步把它复活。
- **IMAP 正确性**：记录每个文件夹的 `UIDVALIDITY`，在标已读、删除、下载附件前校验缓存 UID 是否仍属于当前 epoch；变更后下一次同步重新绑定 UID，避免对错误邮件执行操作。
- **聊天输入框**：输入一句话点发送，实际通过 SMTP 发出一封回复邮件并保存到本地已发送；不需要任何 IM 服务器。
- **附件**：用系统文件选择器（SAF）选择多个附件（总计 15 MB 上限）发送；收到的附件按需通过 IMAP 下载，再通过 `FileProvider` 交给系统选择的应用打开。
- **安全展示邮件正文**：`TextView + HtmlCompat` 渲染，不用 WebView，不执行脚本、不自动加载远程图片；支持可点击链接。
- **已读/未读、删除**：打开邮件即标记已读（本地立即更新、服务器后台同步）；手动标记未读/已读；删除会同步到服务器（服务器失败时保留本地邮件并报错）；同步不会仅因读取正文而把服务器上的未读邮件标成已读（IMAP `peek`）。
- **回复/转发收件人正确**：转发不会预填原发件人；回复全部会排除自己并包含原参与者；删除本地已发送/收件邮件后不会被下一次同步重新拉回（tombstone）。
- **联系人与搜索**：从往来邮件自动收集联系人，支持拼音首字母分组、按姓名/拼音/邮箱过滤和手动添加；全局搜索本地邮件（主题/正文/发件人/收件人/联系人）与联系人。
- **通知与后台同步**：WorkManager 约每 15 分钟检查一次收件箱，新未读邮件触发通知（Android 8+ 通知渠道、Android 13+ 运行时权限）；点击通知直接打开最新那封新邮件；权限被拒绝时开关回退为关闭并引导到系统设置；通知可在设置里关闭，可切换声音/振动。
- **设置与退出**：查看账号与 IMAP/SMTP 摘要、立即检查邮件、开关通知/声音/后台同步/头像、版本与关于信息；退出会清除设备上的凭据、缓存邮件、联系人和附件。
- **中英双语**：默认英文（`values/strings.xml`），简体中文（`values-zh-rCN/strings.xml`），全部界面字符串本地化。
- **凭据安全**：密码用 Android Keystore 中的 AES-256/GCM 密钥加密后存入私有 `SharedPreferences`，不写日志；`allowBackup="false"`。

## 截图

所有截图来自本地 Android 8.1（API 27）模拟器 + GreenMail 测试服务器，并非设计稿。当前主题使用应用原有的珊瑚色 ActionBar（`app_main_color`），而非早期迁移截图里的深色默认栏。

| 登录（自动识别/手动配置） | 收件箱（聊天式会话） |
| --- | --- |
| ![登录](docs/screenshots/login.png) | ![收件箱](docs/screenshots/inbox.png) |

| 聊天线程（真实邮件气泡） | 回复（带引用和附件） |
| --- | --- |
| ![聊天](docs/screenshots/chat.png) | ![回复](docs/screenshots/reply.png) |

| 邮件详情（附件列表） | 联系人（拼音分组） |
| --- | --- |
| ![邮件详情](docs/screenshots/mail_detail.png) | ![联系人](docs/screenshots/contacts.png) |

| 搜索 | 设置 |
| --- | --- |
| ![搜索](docs/screenshots/search.png) | ![设置](docs/screenshots/settings.png) |

中文界面（系统语言设为简体中文后）的同一组界面在 [`docs/screenshots/zh/`](docs/screenshots/zh/)；通知截图在 [`docs/screenshots/notification.png`](docs/screenshots/notification.png)。

## 快速开始

### 环境

本次开发与验证使用的环境（macOS x86_64）：

- JDK 17（本机：`/Users/Han/Library/Java/JavaVirtualMachines/corretto-17.0.13/Contents/Home`）
- Android SDK：`/Users/Han/Library/Android/sdk`，已安装 `platforms;android-36` 与 `build-tools;36.0.0`
- Gradle Wrapper 8.13（仓库自带，无需全局 Gradle）
- 本机环境、模拟器修复、旧项目迁移的踩坑记录：[docs/REVIVING_OLD_ANDROID.md](docs/REVIVING_OLD_ANDROID.md)

`local.properties` 不进版本库，按本机 SDK 路径创建：

```properties
sdk.dir=/Users/Han/Library/Android/sdk
```

### 构建与测试

```bash
export JAVA_HOME=/Users/Han/Library/Java/JavaVirtualMachines/corretto-17.0.13/Contents/Home

./gradlew :app:assembleDebug          # APK 输出到 app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest      # 32 个测试：JVM 单元/GreenMail 集成 + Robolectric SQLite/Repository
./gradlew :app:assembleRelease        # 未签名 release 构建
./gradlew :app:lintDebug              # 0 error；warning 记录见验证文档
```

> 默认 shell 的 `java` 可能是 Java 8；AGP 8.13 需要 JDK 17，请显式设置 `JAVA_HOME`。

### 安装到设备/模拟器

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.mailssenger/.activity.WelcomeActivity
```

首次启动进入登录页。输入邮箱和密码后：

- 如果能识别域名（Gmail、163、QQ、Outlook、iCloud、Yahoo、伯明翰大学等），IMAP/SMTP 会自动填好，直接点 **ADD EMAIL ACCOUNT**。
- 其他域名会自动展开“高级 IMAP/SMTP 设置”。填写服务器、端口并选择安全方式（`SSL/TLS`、`STARTTLS`、`None`）后登录。
- `Gmail / QQ / 163 / 126 / iCloud` 需要使用**应用专用密码/授权码**，不是账号登录密码；`Gmail`、`Microsoft 365/Outlook` 等已逐步要求 OAuth 的服务可能拒绝密码登录（见[已知边界](#已知边界与取舍)）。
- 若服务器只接受不带 `@domain` 的用户名（旧版伯明翰大学邮箱），勾选“使用不含 @域名 的用户名登录”。

### 用本地 GreenMail 完整试玩

没有真实邮箱时，可以用 JVM 测试服务器验证完整收发链路。本仓库的集成测试就是这么跑的；也可以手动起一个：

```bash
# 在宿主机（不是模拟器）启动 GreenMail，监听 0.0.0.0 以便模拟器通过 10.0.2.2 访问
java -Dgreenmail.setup.test.smtp -Dgreenmail.setup.test.imap \
     -Dgreenmail.hostname=0.0.0.0 \
     -Dgreenmail.users=alice:secret@example.com -Dgreenmail.users.login=email \
     -jar greenmail-standalone-1.6.15.jar
```

模拟器登录参数：

- 邮箱：`alice@example.com`，密码：`secret`
- 高级设置：IMAP 服务器 `10.0.2.2`、端口 `3143`、安全 `None`；SMTP 服务器 `10.0.2.2`、端口 `3025`、安全 `None`

GreenMail 默认只有 `INBOX`；不创建 `Sent` 时，发送的邮件会保存在本机并标记“仅保存在本机”。要验证服务器 Sent APPEND，先在 GreenMail 中创建 `Sent` 文件夹（步骤见 [docs/REVIVING_OLD_ANDROID.md](docs/REVIVING_OLD_ANDROID.md)，验证证据见 [docs/VERIFICATION.md](docs/VERIFICATION.md)）。

## 与原项目的关系

- 保留了：应用名、包名、欢迎页/登录页/聊天/联系人/设置等原有视觉元素与头像资源、单账号模型、直连 IMAP/SMTP、中英双语目标、面向伯明翰大学学生的定位。
- 重写了：邮件引擎、存储（SQLiteOpenHelper 替代 xUtils ORM）、认证与加密、后台同步（WorkManager 替代旧的常驻 Service/反射 Task 队列）、通知、附件、搜索、设置。
- 删除了：百度云推送 SDK、Umeng SDK、依赖已失效远程后端的“好友/聊天消息”API、xUtils、AFinal、SlidingMenu、AFileChooser、Eclipse 工程文件、生成的 `bin/`/`gen/` 产物，以及旧代码里硬编码的账号/密码。
- 详细的第一性原理分析（旧版到底想做什么、实际做了什么、哪些是假象、为什么这样取舍）见 **[docs/LEGACY_ANALYSIS.md](docs/LEGACY_ANALYSIS.md)**。

## 已知边界与取舍

这些是主动的范围决定，不是遗漏：

- **单账号**：与原版一致；切换账号需要先“移除账户并退出登录”（会清空本机缓存）。
- **不做 OAuth 2.0**：本版本只支持密码/应用专用密码登录。Gmail、QQ、163、iCloud 可用应用专用密码；Microsoft 365/Outlook 和迁移到 Microsoft 365 的学校邮箱可能必须用 OAuth，届时需要手动配置或等下一版支持。
- **只同步 INBOX 与已发送（若存在）**：不浏览其他文件夹、不拉取更早的历史邮件（INBOX 最近 50 封、已发送最近 30 封），不做服务器端搜索、推送（IMAP IDLE）或 POP3。
- **Sent APPEND 的去重时序**：Gmail 等服务商可能在 SMTP 返回后才异步写入 Sent；应用会先按 Message-ID 搜索再 APPEND，但在极端时序下仍可能在服务器 Sent 中留下两封相同邮件。该情况只在 GreenMail 上验证过手动预置副本路径，未在真实 Gmail 验证。
- **会话按联系人聚合**，而不是按主题/References 分线程：与某联系人的所有邮件都在同一个聊天里。群发邮件按主收件人归属（发出的）或发件人归属（收到的）。
- **不保存草稿**：离开撰写页即丢弃未发送内容。
- **附件**：发送总计不超过 15 MB，可在发送前追加但不能单独移除；收到的 HTML 邮件优先显示纯文本，HTML 仅作为回退，不加载远程图片。**转发不会自动附带原邮件附件**，需要在撰写页重新选择。
- HTML 邮件里的链接点击前会弹出确认。
- **旧版数据不迁移**：新版使用独立的 `mailssenger-v2.db`，首次同步会从服务器重建缓存。
- **Android 15 边到边**：目前通过 `values-v35` 主题选择退出强制边到边（原布局没有处理 WindowInsets），未来版本应改为正确处理 insets。
- **只在 Android 8.1（API 27）模拟器上做过端到端运行验证**；targetSdk 35 的运行时行为（Android 15 的边到边、Android 13+ 通知权限弹窗）是通过代码路径审查实现的，没有在 API 33/35 镜像上实测。详见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。
- **未在 2.0.0 中实现**：草稿自动保存/恢复、应用内语言切换（当前跟随系统，含 `en` 与 `zh-rCN`）、同步频率设置（固定 15 分钟）、多账号、OAuth 2.0、文件夹浏览、推送/IDLE。这些连同其他后续项记录在 [docs/ROADMAP.md](docs/ROADMAP.md)，不属于本版本已交付范围。

更完整的后续计划见 [docs/ROADMAP.md](docs/ROADMAP.md)。

## 项目结构

```text
app/
  src/main/java/com/mailssenger/
    activity/      Welcome, Login, Main(收件箱), Chat, MailContent, SendMail,
                   Contacts, UserInfo, Settings
    adapter/       RecentAdapter(会话列表), MessageAdapter(邮件气泡)
    core/          AccountStore(Keystore 加密), Prefs, NotificationHelper,
                   SyncScheduler, SyncWorker
    data/          DbHelper, MailDao, ContactDao, MailRepository
    mail/          AccountConfig, ProviderPresets, MailClient(IMAP/SMTP/MIME),
                   MailParser, OutgoingMail
    model/         MailModel, ContactModel, Conversation, AttachmentInfo, ComposeMode
    contacts/      CharacterParser(拼音), SideBar, SortAdapter 等
    search/        MySearchableActivity(本地邮件+联系人搜索)
    util/          TimeUtil, AvatarUtil, ErrorUtil, ContactDialog, Async 等
    xlistview/     旧版 XListView 下拉刷新控件（保留并本地化）
  src/main/res/    layout / menu / drawable / values / values-zh-rCN / values-v35
  src/test/java/   ProviderPresetsTest, AccountConfigTest, MailParserTest,
                   MailClientIntegrationTest, MailDaoRobolectricTest,
                   MailRepositoryRobolectricTest
docs/              LEGACY_ANALYSIS.md, ARCHITECTURE.md, VERIFICATION.md,
                   SECURITY.md, ROADMAP.md, REVIVING_OLD_ANDROID.md,
                   LEGACY_README.md, LEGACY_APP_README.md
gradlew, gradle/   Gradle 8.13 Wrapper
```

## 文档索引

- [docs/LEGACY_ANALYSIS.md](docs/LEGACY_ANALYSIS.md)：旧版第一性原理分析（产品意图、实现盘点、缺陷与取舍）
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)：新版架构、数据模型、同步与线程模型
- [docs/VERIFICATION.md](docs/VERIFICATION.md)：构建、单元/集成测试、模拟器端到端验证与复现步骤
- [docs/SECURITY.md](docs/SECURITY.md)：威胁模型、凭据与缓存保护、权限与遗留凭据处理
- [docs/ROADMAP.md](docs/ROADMAP.md)：已知限制与后续优先级
- [docs/REVIVING_OLD_ANDROID.md](docs/REVIVING_OLD_ANDROID.md)：本机复活老 Android 项目的操作手册（环境、构建迁移、测试、模拟器、UI 自动化与踩坑清单）
- [CHANGELOG.md](CHANGELOG.md)：版本变更记录
- [docs/LEGACY_README.md](docs/LEGACY_README.md)、[docs/LEGACY_APP_README.md](docs/LEGACY_APP_README.md)：2013 年原始自述，原样保留

## 署名与许可

原始应用与视觉设计由 **Han Jiang** 于 2013 年在伯明翰大学交换期间创建（见两份 LEGACY README）。2026 年的现代化实现保留原有产品身份与个人署名。

旧仓库没有附带 `LICENSE` 文件；如果要在组织内或公开发布二进制/源码，请先补充明确的许可证。
