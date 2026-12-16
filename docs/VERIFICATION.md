# 验证记录（2.0.0）

本文件记录 2026-12-16 实际执行过的构建、自动化测试和模拟器端到端验证。除非明确标注，下面的结果都是本轮真实运行结果；**没有在真实 Gmail/163/QQ/Outlook 账号或 API 33/35 系统上验证**，见文末。

## 1. 环境

| 项 | 值 |
| --- | --- |
| 宿主机 | macOS x86_64 |
| JDK | Corretto 17.0.13（`/Users/Han/Library/Java/JavaVirtualMachines/corretto-17.0.13/Contents/Home`） |
| Android SDK | `/Users/Han/Library/Android/sdk`，`platforms;android-36`，`build-tools;36.0.0` |
| Gradle / AGP | 8.13 / 8.13.0 |
| 应用参数 | `applicationId com.mailssenger`，versionName 2.0.0，versionCode 8，minSdk 23，compileSdk 36，targetSdk 35 |
| 模拟器 | AVD `Nexus_5X_API_27`，Android 8.1（API 27），x86，1080×1920，Google APIs Play Store 镜像 |
| 本地邮件服务器 | GreenMail standalone 1.6.15：SMTP `127.0.0.1:3025`，IMAP `127.0.0.1:3143`，用户 `alice@example.com` / 密码 `secret`（测试专用），登录名=完整邮箱；模拟器通过 `10.0.2.2` 访问 |
| 测试邮箱数据 | 仅 `*.@example.com` 测试账号；手动创建了 Sent 文件夹；无真实账号/密码 |

> 启动模拟器：`emulator -avd Nexus_5X_API_27 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect`（本机先前已修正 AVD 的 skin 配置）。GreenMail 用 `-Dgreenmail.setup.test.smtp -Dgreenmail.setup.test.imap -Dgreenmail.hostname=0.0.0.0 -Dgreenmail.users=alice:secret@example.com -Dgreenmail.users.login=email -jar greenmail-standalone.jar` 启动。

## 2. 自动化构建与测试

```bash
export JAVA_HOME=/Users/Han/Library/Java/JavaVirtualMachines/corretto-17.0.13/Contents/Home
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:assembleRelease
./gradlew :app:lintDebug
```

| 检查 | 结果 |
| --- | --- |
| `:app:testDebugUnitTest` | **BUILD SUCCESSFUL，32 个测试，0 失败 / 0 跳过 / 0 错误** |
| `:app:assembleDebug` | **BUILD SUCCESSFUL**；APK 位于 `app/build/outputs/apk/debug/app-debug.apk` |
| `:app:assembleRelease` | **BUILD SUCCESSFUL**；未签名 APK 位于 `app/build/outputs/apk/release/app-release-unsigned.apk` |
| `:app:lintDebug` | **BUILD SUCCESSFUL**；**0 error，303 warning**（主要是遗留布局 RTL/未用资源与 targetSdk 提示），详见下文 |

### 2.1 测试清单（32）

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `ProviderPresetsTest` | 3 | Gmail/Outlook/iCloud/163/126/QQ/Bham 预设的主机、端口、安全方式、本地用户名；未知/畸形域名返回 null |
| `AccountConfigTest` | 3 | 完整性校验、端口范围、缺失字段、本地部分用户名 |
| `MailParserTest` | 9 | 地址显示/提取/自己排除、primary recipient、Message-ID/References、MIME 纯文本+HTML+附件、中文文件名、GBK 正文、`text/*` 但带文件名的附件、`message/rfc822` 附件、错误分类 |
| `MailClientIntegrationTest`（JVM + GreenMail IMAP/SMTP） | 9 | verify IMAP+SMTP、错误密码/不可达主机分类、发送+接收+回信头部+Bcc 隐私+附件懒下载+已读+删除、无 Sent 文件夹、限制数量返回最新、**Sent APPEND 与 UIDVALIDITY**、**同 Message-ID 已存在时不重复 APPEND**、**过期 UIDVALIDITY 被拒绝且不改 flag**、Reply-To 头解析 |
| `MailDaoRobolectricTest`（Robolectric 4.14.1 + SQLite） | 3 | 新列（uid_validity/server_saved/reply_to）持久化、folder_states UID 失效、tombstone、搜索/线程查询 |
| `MailRepositoryRobolectricTest`（Robolectric + SQLite + 真实 GreenMail 套接字 + 注入测试 AccountStore） | 5 | 同步去重/未读计数/最新未读 id；markThreadSeen 本地立即生效并写服务器；Reply-To 入库；无 Sent 时本地已发送与 tombstone 防复活；Sent APPEND 成功、不重复、同步收养本地 Sent 占位；附件保存与 Sent 副本附件 |

测试发现并修复过的真实缺陷：

1. **同步读取正文会把未读邮件置为已读**：GreenMail 测试暴露 JavaMail IMAP 读取内容触发 `\Seen`；在 IMAP props 加入 `peek=true` 后修复，测试断言未读标志保持。
2. **只有自己的地址时 Reply/primary recipient 选错**：`firstNonSelfAddress` 原来回退到第一个地址（即使就是自己），改为没有非自己地址时返回空，由调用方显式回退；`primaryRecipient` 测试覆盖。
3. **GBK/原始 `byte[]` 正文读取为空**：补充 `byte[]` 分支后解码正确。
4. **Sent APPEND 去重查找**：GreenMail 的 `HEADER` 搜索/信封缓存没有得到已存在副本时，增加对 Sent 最新 100 封的头部扫描回退；集成测试用预先 APPEND 的同 Message-ID 邮件验证不会产生第二份。
5. **DB v1 → v2 迁移**：在模拟器旧库上安装后启动，`mails` 保留、`uid_validity/server_saved/reply_to` 新列可读写，旧本地 Sent 占位被标为 `server_saved=0`。
6. **长按列表/搜索等交互**：未发现崩溃；`adb logcat` 在登录、同步、发送、阅读、删除、通知过程中未出现 `FATAL EXCEPTION`。

### 2.2 Lint

`lintDebug` 退出码 0、0 error、303 warning；报告在 `app/build/reports/lint-results-debug.html`。主要 warning 类别：`UnusedResources`（171，部分历史主题/颜色与字符串仍保留；2.0.0 已删除 175 个完全未引用的资源文件）、`RtlHardcoded/RtlSymmetry`（旧布局使用 Left/Right 对齐；当前未声称支持 RTL）、`Overdraw`（11）、`LockedOrientationActivity`（8，刻意保留竖屏）、`Autofill` 和 `ContentDescription` 少量遗留项。没有把 lint 清零作为本版本目标。

## 3. 模拟器端到端验证

### 3.1 已验证的流程

| 流程 | 结果与证据 |
| --- | --- |
| 欢迎页 → 未登录 → 登录页 | 通过；`WelcomeActivity` 路由到 `LoginActivity`；登录页布局/提示/文案见 `docs/screenshots/login.png` |
| 手动配置 IMAP/SMTP 并登录 | 通过。输入 `alice@example.com` / `secret`，未知域名自动展开高级设置；IMAP `10.0.2.2:3143`、SMTP `10.0.2.2:3025`，安全方式 `None`；IMAP 与 SMTP 双重校验成功后进入收件箱 |
| 密码加密保存 | 通过。`run-as com.mailssenger cat shared_prefs/mailssenger_account.xml` 中无明文密码，只有 `password_enc=Base64(IV):Base64(ciphertext)`；强制停止/重装/重启后仍保持登录，说明 Keystore 解密可用（API 27） |
| 退出登录 | 通过。确认后回到登录页；`shared_prefs/mailssenger_account.xml` 为空 map，`mails/contacts/folder_states/deleted_mail_ids` 均为 0 行，`files/attachments` 不存在；手动重新登录成功 |
| 收件箱同步与未读数 | 通过。GreenMail 中的 Bob/Carol/Dave/Eve/Reply-To 邮件按联系人聚合显示，Eve 未读角标 `1`；手动刷新和自动同步均正常 |
| 会话 / 聊天气泡 | 通过。Bob 线程显示收到的左侧气泡和发出的右侧气泡（内容、时间、主题）；打开后未读消失；聊天输入发送 SMTP 邮件并在本地出现右侧气泡（见 `docs/screenshots/chat.png`） |
| 邮件详情 | 通过。Carol 的 `Project notes` 显示 From/To/Cc/时间/正文/附件 `notes.txt`（见 `docs/screenshots/mail_detail.png`） |
| 附件下载与打开 | 通过。点击收件附件通过 IMAP 下载并弹出系统 chooser（DocumentsUI/应用选择器）；附件缓存到应用私有目录，经 FileProvider 授予临时读权限 |
| 回复 / 回复全部 / 转发 | 通过。回复预填 To、`Re:` 主题、引用原文；带 Reply-To 的邮件回复时 To 取 Reply-To；全部回复的 Cc 包含原发件人/参与者且排除自己；**转发时 To 留空**、主题 `Fwd:`、正文带转发头（截图 `docs/screenshots/reply.png`） |
| 发送 + 服务器 Sent 保存 | 通过。新建 Sent 文件夹后发送回复：GreenMail Sent 中出现且仅出现 1 封，主题 `Re: Reply-To test`，To/Cc 正确，Message-ID 以 `@mailssenger.local` 结尾；`server_saved=1`、`folder=Sent`、`uid=1`、`uid_validity=1797426935`。无 Sent 文件夹时发送成功但提示未保存，本地有“仅保存在本机”标记（已用迁移前本地已发送验证） |
| 转发/写入附件 | 新建或回复时通过 SAF 选择 `/sdcard/Download/hello_mailssenger.txt`（22 B），附件标签显示，发送成功后返回详情页；GreenMail 收到带附件的标准 MIME 邮件（单元/集成测试验证附件字节、中文名、Bcc 剥离）。转发时不会自动复制原邮件的附件（见范围说明） |
| 本地 Sent 占位被 Sent 同步收养 | 通过。手工向 GreenMail Sent APPEND 一封与本地占位同 Message-ID 的邮件后刷新，DB 从 `folder=SENT, uid=-1, server_saved=0` 变为 `folder=Sent, uid=2, server_saved=1`，本地“仅保存在本机”提示消失 |
| 删除与 tombstone 防复活 | 通过。对本地无 UID 的已发送邮件执行删除，UI 从线程消失，DB 写入 `deleted_mail_ids`；随后向服务器 Sent APPEND 同 Message-ID 的副本并刷新，邮件没有被重新加入本地。对收件箱普通邮件删除（有 UID + UIDVALIDITY）后 GreenMail INBOX 数量 6→5，本地行删除且未写 tombstone |
| 全局搜索 | 通过。搜索 `project` 返回 1 条邮件结果 `Project notes`（见 `docs/screenshots/search.png`）；搜索结果/状态文案英文、中文均正确 |
| 联系人 | 通过。收件与已发送邮件的联系人自动出现并按拼音首字母分组；B/C/D/E 显示正常（见 `docs/screenshots/contacts.png`）；手动添加曾在上一版本 UI 验证过；本版本退出重登后缓存清空，联系人从邮件重建 |
| 设置 | 通过。账号/服务器摘要、立即检查邮件、通知/声音/后台同步/头像开关、版本与关于段落渲染正常（见 `docs/screenshots/settings.png`） |
| 中文界面 | 通过。在系统设置中把语言改为“简体中文（中国）”并置顶后，主界面、聊天、邮件详情、回复、设置、联系人、搜索全部为中文；见 `docs/screenshots/zh/` |
| WorkManager 后台同步 | 通过。两次观察到系统按周期实际执行 `SyncWorker`：`12-16 21:03:34` 和 `12-16 21:33:34`，日志 `WM-WorkerWrapper: Worker result SUCCESS`；`last_sync_time` 与通知时间一致。任务为 `ExistingPeriodicWorkPolicy.KEEP`，带 `CONNECTIVITY` 约束，15 分钟周期 |
| 新邮件通知 | 通过。Eve 的邮件与 Grace 的 `Deep link test` 分别触发 `new_mail_sound` 渠道通知，标题 “You have 1 new mail”；通知列表与截图 `docs/screenshots/notification.png` 可查；通知权限在 API 27 自动授予 |
| 通知点击进入对应邮件 | 通过。在应用未运行/后台时点击 Grace 邮件的通知，`MainActivity` 收到 `open_mail_id` 后直接打开 `MailContentActivity`，标题为 `Deep link test`、发件人 `Grace Lin <grace@example.com>`、时间为 21:29、正文为该邮件正文 |
| 离线/错误路径 | 已有实现与错误文案：`ErrorUtil` 将 `auth/network/config/stale/session/unknown` 映射为本地化消息；登录页面在无网络时会检查 `NetUtil` 并提示；登录页/主界面有网络状态栏。未在模拟器上逐一模拟断网登录、过期凭据和服务器 5xx |

### 3.2 截图（提交于 `docs/screenshots/`）

- 英文：`login.png`、`inbox.png`、`chat.png`、`reply.png`、`mail_detail.png`、`contacts.png`、`search.png`、`settings.png`、`notification.png`
- 中文：`zh/inbox.png`、`zh/chat.png`、`zh/reply.png`、`zh/mail_detail.png`、`zh/contacts.png`、`zh/search.png`、`zh/settings.png`

截图均来自本地 API 27 模拟器 + 测试数据（`@example.com`）。截图中出现的 `team@example.com` 会话是回复全部测试发送产生的会话，属于测试数据。

### 3.3 通知与后台时间线（原始日志摘要）

```text
12-16 21:03:33 ... WM-WorkerWrapper: Starting work for com.mailssenger.core.SyncWorker
12-16 21:03:34 ... WM-WorkerWrapper: Worker result SUCCESS
12-16 21:33:34 ... WM-WorkerWrapper: Starting work for com.mailssenger.core.SyncWorker
12-16 21:33:34 ... WM-WorkerWrapper: Worker result SUCCESS
```

两次通知分别由 `NotificationHelper.notifyNewMail` 发出；第二次在通知携带 `open_mail_id=<grace-deeplink-1@example.com>`，点击后验证了深链。

## 4. 未验证 / 有意的限制

1. **没有连接真实邮箱服务商**：Gmail、163、126、QQ、iCloud、Outlook/Microsoft 365、Yahoo、伯明翰大学旧服务器的真实 TLS/认证行为未测试。特别地：
   - Gmail/QQ/163/iCloud 需要应用专用密码或授权码；本版本不提供 OAuth 2.0，Microsoft 365/要求 OAuth 的学校账号可能无法用密码登录。
   - Gmail 发送后“立即搜索 Sent 是否已有自动保存副本”的去重逻辑只在 GreenMail 上覆盖了手工预置副本；真实服务商自动保存的时序（APPEND 前/后）没有在线验证，极端时序下仍可能出现重复 Sent 副本。若发生，删除其中一封即可。
   - 旧 Bham 预设（`mail.bham.ac.uk` / `auth-smtp.bham.ac.uk`）可能已停用；当前学生邮箱通常为 Microsoft 365，需手动配置且可能被 OAuth 要求拦截。
2. **TLS 配置未连真实服务器验证**：代码路径（993/465 SSL、143/587 STARTTLS、`ssl.checkserveridentity=true`）已实现但只通过代码审查和编译；未连接公共 IMAP/SMTP 服务做证书校验实测。
3. **只验证了 API 27 模拟器**：`POST_NOTIFICATIONS` 运行时请求、拒绝后开关回退、系统设置跳转，以及 Android 15 的 `windowOptOutEdgeToEdgeEnforcement` 都没有在 API 33/35 镜像上运行验证。Android 15+ 目前是 opt-out 方案，后续应改为正确处理 WindowInsets。
4. **未做真实断网/服务器错误注入的 UI 验证**：登录失败、发送失败、附件下载失败的对话框和重试路径由代码与 JVM 错误分类测试覆盖，但模拟器没有逐项注入。
5. **未测试多账号**（不支持）、草稿自动保存（未实现）、应用内切换语言（本版本跟随系统语言）、同步频率设置（固定 15 分钟）、服务器文件夹浏览、POP3、Exchange/EWS、IMAP IDLE。
6. **转发不自动附带原附件**：转发会保留引用正文、主题和线程关系，但原附件需要在新邮件中重新选择。
7. **只支持单一邮箱账号且只同步 INBOX 与 Sent**；会话按联系人聚合而不是按邮件 References 严格分线程；群发邮件的归属规则见架构文档。
8. **网络/服务器是测试用的明文 None**：模拟器连接本地 GreenMail 使用 `None`，不代表生产推荐配置。
9. **Release APK 未签名**，不能直接安装/发布；未运行 R8/ProGuard（release 默认 minify 关闭）。
10. **AccountStore 的 Keystore 行为**在模拟器 API 27 上验证；Robolectric 无法运行 AndroidKeyStore，因此其加密逻辑没有 JVM 单测，只有 DAO/Repository 使用注入的测试 AccountStore。

## 5. 测试数据与清理

所有测试邮箱均为 `@example.com` 本地 GreenMail 用户；测试密码为 `secret`；没有复制、打印或使用任何历史真实凭据。模拟器验证后可以卸载 app 或清除数据；测试用模拟器与 GreenMail 进程在收尾时停止。本地 `local.properties` 按 `.gitignore` 不提交。
