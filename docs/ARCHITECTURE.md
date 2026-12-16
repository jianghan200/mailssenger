# 架构说明

本文描述 2.0.0 的实现。旧版分析见 [LEGACY_ANALYSIS.md](LEGACY_ANALYSIS.md)，验证记录见 [VERIFICATION.md](VERIFICATION.md)。

## 1. 目标与约束

Mailssenger 2.0 是一个**单账号、直连 IMAP/SMTP、以聊天为界面隐喻的邮箱客户端**：

- 邮件是唯一的事实数据源：会话列表、聊天线程、联系人和搜索都从 `mails` 派生。
- 没有 Mailssenger 后端：聊天式短消息通过 SMTP 以真实邮件回复发出，由发件箱/已发送逻辑和本地缓存呈现。
- 不引入 OAuth、云同步、推送服务或新的账号体系。
- 保留原项目的 Java + XML 视觉语言和应用身份，不做与目标无关的大规模 UI 重写。
- 所有敏感凭据通过 Android Keystore 加密保存；缓存和附件位于应用私有目录。

## 2. 模块与包

```text
app/src/main/java/com/mailssenger/
├── CommonApplication.java      进程入口：构造 repository、创建通知渠道、调度 WorkManager
├── activity/
│   ├── BaseActivity            仓库/偏好引用、离线横幅、返回键基础行为
│   ├── WelcomeActivity         启动页 → Main 或 Login
│   ├── LoginActivity           账号配置、预设识别、手动 IMAP/SMTP、登录校验
│   ├── MainActivity            会话列表、菜单（搜索/撰写/检查/联系人/设置）、自动同步
│   ├── ChatActivity            与一个联系人的邮件线程；发送短消息=发回复邮件
│   ├── MailContentActivity     邮件详情、正文、附件、回复/全部回复/转发/已读/删除
│   ├── SendMailActivity        新邮件/回复/全部回复/转发、引用、SAF 附件、发送
│   ├── ContactsActivity        拼音分组联系人列表、过滤、手动添加
│   ├── UserInfoActivity        联系人资料（头像、名称、邮箱、发消息）
│   └── SettingsActivity        账号摘要、开关、立即同步、退出、关于
├── adapter/
│   ├── RecentAdapter           Conversation → 会话行
│   └── MessageAdapter          MailModel → 左右聊天气泡
├── core/
│   ├── AccountStore            Keystore AES-GCM 加密凭据；账号配置读写
│   ├── Prefs                   通知/声音/后台同步/头像/上次同步时间等设置
│   ├── NotificationHelper      通知渠道、发送/取消新邮件通知
│   ├── SyncScheduler           WorkManager 周期任务（唯一任务名、KEEP 策略）
│   └── SyncWorker              后台同步 Worker（Result.retry/failure/success）
├── data/
│   ├── DbHelper                SQLiteOpenHelper（mailssenger-v2.db）
│   ├── MailDao                 邮件表 CRUD / 会话候选 / 搜索
│   ├── ContactDao              联系人表 CRUD / 自动 upsert / 搜索
│   └── MailRepository          单线程执行器 + 唯一写入协调者
├── mail/
│   ├── AccountConfig           邮箱地址、密码、IMAP/SMTP 主机/端口/安全方式
│   ├── ProviderPresets         Gmail/163/126/Yeah/QQ/Outlook/iCloud/Yahoo/Bham 预设
│   ├── MailClient              纯 Java：verify、fetchFolder、setSeen、delete、
│   │                           fetchAttachment、send；错误分类
│   ├── MailParser              纯 Java：MIME 正文/附件/地址/Message-ID/References
│   └── OutgoingMail            待发送邮件与附件数据
├── model/                      MailModel, ContactModel, Conversation, AttachmentInfo, ComposeMode
├── contacts/                   原版拼音工具与 SideBar/SortAdapter（本地化标题/副标题）
├── search/MySearchableActivity 本地邮件+联系人搜索
├── util/                       TimeUtil, AvatarUtil, ErrorUtil, ContactDialog, Async,
│                               DialogUtil, NetUtil, TextUtil, T
└── xlistview/                  原版 XListView/MsgListView（保留，标题已本地化）
```

`mail/` 下的 `MailClient`、`MailParser`、`ProviderPresets`、`AccountConfig`、`OutgoingMail` 不引用任何 Android 类，因此可以直接在 JVM 单测和 GreenMail 上运行。

## 3. 数据模型

SQLite 文件：`mailssenger-v2.db`（schema version 2；v1→v2 通过 `ALTER TABLE` 增量迁移并保留缓存）。**不迁移旧版 xUtils 数据库**，因为旧 schema 缺字段、旧缓存也不完整；登录后从服务器重建。v2 迁移会删除旧的无 Message-ID 合成 id 行（它们会在下一次同步重新抓取）、把旧的本地 Sent 占位标为 `server_saved=0`，并创建辅助表。

### 3.1 `mails`

| 列 | 说明 |
| --- | --- |
| `id` | 本地主键。通常等于 RFC `Message-ID`；没有 Message-ID 的服务器邮件使用 `noid:<folder>:<uid>@mailssenger.local` |
| `account` | 所属账号邮箱（小写） |
| `folder` | 服务器文件夹名（`INBOX` 或实际 Sent 文件夹名）；本地已发送但尚未同步时为 `SENT` |
| `uid` | IMAP UID；本地已发送未确认服务器副本时为 `-1` |
| `uid_validity` | 写入该 UID 时文件夹的 UIDVALIDITY epoch；未知为 0 |
| `server_saved` | 收到的邮件为 1；发出的邮件只有确认在服务器 Sent 中（APPEND 或同步匹配）后才为 1 |
| `message_id` | 原始 RFC Message-ID；合成 id 的邮件可能为空 |
| `from_who`, `reply_to`, `to_who`, `cc_who`, `bcc_who` | 已解码的显示地址串（`Name <addr>`） |
| `subject`, `content`, `html` | 主题、纯文本正文、HTML 正文（可能为空） |
| `time` | 发送时间（毫秒） |
| `seen` | 是否已读 |
| `outgoing` | 是否为本账号发出（决定左右气泡与未读统计） |
| `peer_email`, `peer_name` | 会话聚合的对方联系人 |
| `attachments` | `AttachmentInfo` 列表的 JSON（name / mimeType / size / index / localPath） |
| `in_reply_to`, `refs` | 回复邮件头 `In-Reply-To` / `References` |

`contacts` 表：`email`（主键，小写）、`name`、`manual`（手动添加/重命名后不再被邮件头覆盖）。联系人自动从每封新同步邮件的 `peer_email`/`peer_name` 创建。

辅助表：

- `folder_states(account, folder, uid_validity, updated_at)`：记录每个 IMAP 文件夹最近一次见到的 UIDVALIDITY，用于检测服务器重建邮箱。
- `deleted_mail_ids(id, deleted_at)`：tombstone。删除没有可靠服务器 UID 的本地邮件（尤其本地 Sent 占位）时写入，之后同一 Message-ID 的同步结果会被跳过，避免“删除后自发送文件夹复活”。退出登录时清空。

### 3.2 会话是派生视图

没有 `conversations` 表。`MailRepository.getConversations()` 取最近 1000 封邮件（按时间倒序），按 `peer_email` 聚合：

- 每组的 `lastSubject` / `snippet` / `lastTime` 来自最新一封；
- `unreadCount` = 组内 `outgoing=false && seen=false` 的邮件数；
- 名称优先使用联系人表，其次邮件头里的对方姓名，最后是邮箱地址。

这满足“一个事实只有一个权威来源”：不存在需要跟 `mails` 同步更新的 `conversations/messages` 表。代价是每次进入主界面需要扫描最多 1000 行；对手机邮件缓存而言可以接受。

### 3.3 `peer_email` 的确定规则

- **收到的邮件（INBOX）**：对方是发件人；如果发件人就是自己（自己给自己发），则取 To/Cc 中第一个非自己的地址。
- **发出的邮件（已发送或本地已发送）**：对方是 To 中第一个非自己的地址，其次 Cc，再其次自己的地址。
- 找不到任何地址时 `peer_email` 为空，该邮件不出现在会话列表（仍可被搜索/数据库保留）。

因此，与某联系人的**所有**邮件都在同一个聊天里，不按主题分线程。群发邮件只归入主收件人（发出）或发件人（收到）的会话；这是“聊天式邮箱”的有意取舍，详见 ROADMAP。

## 4. 账号与登录

`AccountStore` 把账号写入应用私有 `SharedPreferences("mailssenger_account")`。密码不以明文保存：

1. 首次使用时在 `AndroidKeyStore` 生成别名 `mailssenger_account_key` 的 AES-256 密钥（GCM、无填充、随机 IV）。
2. 加密后保存 `Base64(IV):Base64(ciphertext)` 到 `password_enc`。
3. 读取时解密；索引损坏或密钥不可用则密码为空，`isLoggedIn()` 为 false，界面回到登录页要求重新输入。

`LoginActivity` 的流程：

- 根据邮箱域名查 `ProviderPresets`，自动填入服务器/端口/安全方式；未知域名自动展开高级设置。
- 校验邮箱/密码非空、邮箱格式、端口范围、服务器非空，并检查当前网络。
- `MailRepository.loginAsync` 在后台先 `MailClient.verify()`：用 IMAP 连接并打开 INBOX，再用 SMTP 连接认证；两者都成功才算登录成功。
- 验证成功后才清理旧本地数据并保存新账号，然后调度后台同步；失败时不破坏已有数据。
- 登录错误按 `auth` / `network` / `config` 分类展示本地化提示（不泄露密码）。

`SettingsActivity` 的“移除账户并退出登录”调用 `MailRepository.logoutAsync`：取消 WorkManager、取消通知、清空 `AccountStore`、清空邮件/联系人表、删除附件目录。账号密码、缓存和附件都不会留在设备上。

## 5. 邮件引擎（`MailClient`）

### 5.1 连接与安全方式

`AccountConfig.Security`：

- `SSL`：IMAP 用 `imaps`（默认 993），SMTP 用 `smtps`（默认 465）；
- `STARTTLS`：IMAP/SMTP 显式升级（143/587）；
- `NONE`：明文，仅用于本地/可信测试服务器或用户明确选择的特殊服务器。

`MailClient` 每次操作创建独立 `Session`/`Store`，不使用共享可变连接。超时 20 秒连接 / 30 秒读写，启用 `ssl.checkserveridentity=true`（使用系统默认信任库与主机名校验），**不**安装信任所有证书的自定义 TrustManager。IMAP 设置 `peek=true`，这样同步下载正文/附件时不会把服务器上的 `\Seen` 标志置位；只有 `setSeen()` 显式修改已读状态。

登录用户名默认是完整邮箱；`AccountConfig.localPartUsernames` 为 true 时用 `@` 前部分作为认证用户名（兼容旧学校系统）。

### 5.2 同步（`fetchFolder`）

`MailClient.fetchFolder(config, type, limit, knownIds)`：

1. 连接 IMAP，打开 `INBOX` 或查找 Sent 文件夹。
2. Sent 文件夹发现顺序：常见候选名（`[Gmail]/Sent Mail`、`Sent`、`Sent Messages`、`Sent Items`、`Sent Mail`、`INBOX.Sent`、`已发送`），再扫描服务器文件夹属性 `\Sent`。找不到时返回 `found=false`（不是错误）。
3. 只取最新 `limit` 封（INBOX 默认 50，Sent 默认 30），并读取当前文件夹的 `UIDVALIDITY`。
4. 先只抓信封和 flags（`FetchProfile`），对每封计算稳定 id：
   - `Message-ID` 存在 → 规范化后作为 id；
   - 否则用稳定的合成 id `noid:<folder>:<sha256(From/To/Cc/Subject/Date/In-Reply-To/References/Size)[:32]>@mailssenger.local`。它刻意不依赖 UID，这样邮箱重建/UIDVALIDITY 变化不会让同一封无 Message-ID 的邮件变成新邮件。
5. 对 `knownIds` 中已存在的邮件只返回 `MailState{id, uid, seen}`；只有本地没有的邮件才下载正文/结构并解析为 `MailModel`。

`MailParser.parseContent` 递归遍历 MIME：

- `text/plain`、`text/html` 且不是 `Content-Disposition: attachment` 的部分分别拼入正文；
- 其他叶子部分记为附件（记录名字、MIME、大小、遍历序号 `index`）；
- 支持按 `index` 按需下载附件字节（`extractAttachment`），下载与解析使用同一遍历顺序；
- 字符集按 `Content-Type` 的 `charset` 参数解码，未知/缺失时回退 UTF-8；文件名做 RFC 2047 解码与路径剥离。

`MailRepository.processFetch`（在 `dataLock` 内）将结果落库：

- 若 `folder_states` 中已有该文件夹的 UIDVALIDITY 且与本次不同：把该文件夹所有缓存行的 `uid` 置为 `-1`、`uid_validity` 置 0（内容保留），保存新 epoch；随后 `states` 会按相同 Message-ID 重新绑定 UID。不在本次窗口里的旧邮件保持 `uid=-1`，不会被错误操作。
- 对已存在的邮件（同文件夹，或来自 Sent 且是本地 Sent 占位）更新 `uid`、`uid_validity`、实际文件夹、`server_saved` 和（未发出、且本次同步期间用户未改过已读状态时的）`seen`；
- 对全新邮件写入 `mails`，自动 upsert 联系人，并统计新增收件箱数量/新未读数与“最新未读新邮件 id”；
- 已发送文件夹的邮件 `outgoing=true`，不参与未读统计；
- 本地发送邮件使用客户端生成的 `Message-ID`（`<uuid@mailssenger.local>`），后续同步 Sent 时与服务器副本按 id 匹配，不会重复；
- 墓碑中的 id 在 states/fresh 中都跳过；本次同步会把它加入 knownIds，避免反复抓取同一封已删除邮件；
- 已有本地 Sent 占位被 Sent 同步匹配时，只更新服务器相关字段（uid/folder/uid_validity/server_saved），保留本地正文、Bcc 和附件缓存。

> 已知同步边界：同一 Message-ID 同时出现在 INBOX 和 Sent（如自己给自己发邮件）时，两份不会互相覆盖：INBOX 不会收养本地 Sent 占位，Sent 同步也不会覆盖 INBOX 副本（它们共用主键，但只有 Sent 同步可以收养本地 Sent 占位）。本地发出但服务器不提供 Sent 文件夹时，邮件仅保存在本机并标记 `server_saved=0`。

### 5.3 状态操作与 UIDVALIDITY

- `setSeen(config, folder, uid, seen, expectedUidValidity)`：打开文件夹 `READ_WRITE`，先校验当前 `UIDVALIDITY` 是否等于 `expectedUidValidity`（≤0 表示旧数据未知、跳过校验），再按 UID 取消息并 `setFlag(SEEN, seen)`；不匹配抛 `StaleFolderException`，不修改任何 flag。
- `deleteMessage(config, folder, uid, expectedUidValidity)`：同上校验后 `DELETED` + expunge。
- `fetchAttachment(config, folder, uid, index, expectedUidValidity)`：`READ_ONLY` 打开、校验 epoch、按 UID 取消息并 `MailParser.extractAttachment`。
- `deleteFromSentByMessageId(config, messageId)`：对本地无 UID 的已发送邮件，尽力在 Sent 中按 Message-ID 找到并 expunge 服务器副本。

仓库在所有调用点传入行内的 `uid_validity`；不匹配时：删除返回 `stale` 错误并保留本地邮件，附件下载返回 `stale`，后台已读同步静默放弃并由下次同步校准。

### 5.4 发送（`send`）

- 用 `Session.getInstance(props)` 构建独立发送会话，协议 `smtp` 或 `smtps`；按配置决定 SSL/STARTTLS。
- 收件人按 To / Cc / Bcc 分别 `setRecipients`；Bcc 参与 SMTP envelope，在 `saveChanges()` 后从消息头中移除 `Bcc`，避免向其他收件人泄露密送地址。
- 支持调用方提供 `OutgoingMail.messageId`（否则生成 UUID 形式）；这对测试去重和未来“重试保存 Sent”有用。
- 主题/正文使用 UTF-8；有附件时用 `multipart/mixed`（正文 + 各附件 `MimeBodyPart`）；无附件时 `setText(body, "UTF-8")`。
- 回复/全部回复携带 `In-Reply-To` 与 `References`；转发不带线程头。
- SMTP 成功后调用 `saveSentCopy`：连接 IMAP、找 Sent 文件夹；若存在，先按 `Message-ID` 搜索（`HEADER` 搜索失败时回退扫描最新 100 封头部），找到则复用该副本并设置 `\Seen`；否则把同一封已移除 Bcc 的 `MimeMessage` APPEND 到 Sent（尽力带 `\Seen`），优先用 `AppendUID` 取 UID，取不到再用 Message-ID 搜索定位。服务器没有 Sent 文件夹、APPEND 失败等只作为**非致命**结果返回 `serverSaved=false/saveError`；SMTP 发送成功仍算成功。
- 返回 `SentMessage{messageId, time, serverSaved, folderName, uid, uidValidity, saveError}`。
- 任何 SMTP 异常向上抛出，由 `MailRepository` 转为错误码；不会把发送失败静默当成功。

> 已知边界：部分服务商（Gmail 等）在 SMTP 返回后才异步写 Sent，先搜索再 APPEND 可能仍产生重复；极端时序未在真实服务商验证。重复副本不影响收件人，只会让服务器 Sent 多一封。

## 6. 仓库并发模型（`MailRepository`）

- `MailRepository` 是 UI 访问数据和网络的唯一入口。
- 所有由 Activity 触发的后台操作（登录、发送、删除、附件下载、同步、退出）提交到**单个** `Executors.newSingleThreadExecutor()`，保证来自 UI 的写操作与网络操作按提交顺序执行。
- 结果通过 `Handler(Looper.getMainLooper())` 回到主线程回调（若已在主线程则直接回调）。
- 只读查询（`getConversations`、`getThread`、`getContacts`、`searchMails` 等）在调用线程同步执行 SQLite 查询，返回纯 Java 对象；它们不做网络。**它们没有拿 `dataLock`**，因此可能在同步写事务之间看到短暂部分状态（SQLite 单条语句原子；下次刷新恢复）；这是后续要移到仓库执行器/ViewModel 的部分。
- 并发安全：
  - `dataLock` 保护短 SQLite 事务、`accountGeneration` 和 `seenVersion`，**不在持锁期间做网络**。
  - `accountGeneration` 在登录/退出时递增。同步开始时捕获 generation，每次网络返回后持锁检查；若已变化则丢弃结果（`ERR_SESSION`），不写库、不发通知。退出/登录清理也在锁内进行，避免“退出后同步又把旧账号邮件写回来”。
  - `seenVersion` 在 `markSeen`/`markThreadSeen` 本地改变已读状态时递增；同步捕获开始值，提交 inbox 时若发现用户期间改过已读状态，则不覆盖现有邮件的 `seen`（新邮件仍按服务器状态入库），下一轮再校准。
  - `syncNow` 仍 `synchronized` 且与本地短事务无关；`WorkManager` 的 worker 与 UI 的手动同步不会并行解析/写同一批结果。
- `markSeen` 与 `markThreadSeen` 在 `dataLock` 内同步更新本地 SQLite（主线程立即可见），再把服务器 flag 更新排到同一执行器（传入行内的 UIDVALIDITY）。若服务器更新失败或过期，下一次同步会校准。
- 发送成功/删除/附件下载等路径在写库时也使用 `dataLock`；退出登录排在同一执行器末尾，因此先前已排队的工作先完成、随后清理，后台 worker 的结果通过 generation 丢弃。
- 附件缓存：`files/attachments/<sha256(mailId)>/<index>_<safeName>`。`fetchAttachment` 命中缓存直接返回文件，否则下载后落盘并在 `attachments` JSON 中记录 `localPath`。删除邮件或退出账号时清理对应目录。
- 本地已发送保存时也把发送的附件字节写入同一缓存结构，因此离线也能重新打开自己刚发的附件。

### 已知并发边界

- 只读查询未加锁，可能在写入过程中读到旧/新混合状态（非崩溃）；会话列表/搜索仍在 UI 线程查询，后续应迁到后台执行器。
- 已读状态用 `seenVersion` 做“同步期间不覆盖”的乐观保护，并非完整冲突合并：若用户标记已读后服务器同步失败，本地暂时领先，下一次同步会以服务器为准。
- 多进程场景不存在：应用没有其他进程（旧版百度推送进程已移除）。

## 7. 后台同步与通知

- `CommonApplication.onCreate()` 创建 `MailRepository`、通知渠道，并调用 `SyncScheduler.scheduleIfEnabled()`。
- `SyncScheduler` 用 `WorkManager.enqueueUniquePeriodicWork("mailssenger-mail-sync", ExistingPeriodicWorkPolicy.KEEP, request)`：
  - 周期 15 分钟（WorkManager 的最小周期），`NetworkType.CONNECTED` 约束；
  - 初始延迟 15 分钟；
  - **KEEP** 而不是 UPDATE：每次进程启动都 UPDATE 会重置延迟，可能让周期任务永远跑不到；KEEP 保证已有任务的时间表不被重置。
  - 关闭“后台同步”设置时 `cancelUniqueWork`；重新打开时重新入队；退出登录时取消。
- `SyncWorker.doWork()`：未登录或关闭后台同步 → success；调用 `repository.syncNow(true)`；成功 → success；网络类错误 → `Result.retry()`；认证错误 → `Result.failure()`；其他 → success。
- 新未读邮件且通知开启时，`NotificationHelper.notifyNewMail` 发一条汇总通知，Intent 额外携带本次同步最新的未读新邮件 id（`open_mail_id`）：
  - Android 8+ 使用两个通知渠道：`new_mail_sound`（默认重要性、声音/振动）和 `new_mail_silent`（LOW、无声音/无振动），按设置选择；
  - Android 13+ 检查 `POST_NOTIFICATIONS` 运行时权限；MainActivity 首次启动时请求一次，Settings 里重新打开通知开关时也会请求；
  - 点击通知打开 `MainActivity`（`CLEAR_TOP|SINGLE_TOP`）；MainActivity 在 `onCreate/onResume/onNewIntent` 检查 `open_mail_id`，若该邮件仍存在则直接打开 `MailContentActivity`，随后清除 extra；`MainActivity.onResume` 会取消汇总通知。
  - `POST_NOTIFICATIONS` 被拒绝时：MainActivity/SettingsActivity 的 `onRequestPermissionsResult` 把“新邮件通知”设置为关闭，并弹出说明对话框，可跳到系统应用通知设置；Settings 的开关同步回 unchecked。
- `PendingIntent` 使用 `FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE`（Android 12+ 要求显式可变性）。

## 8. 附件与文件共享

- 选择：`ActivityResultContracts.OpenMultipleDocuments`（SAF `ACTION_OPEN_DOCUMENT` + `EXTRA_ALLOW_MULTIPLE`），不申请外部存储权限。
- `SendMailActivity` 读取 URI 元数据（`OpenableColumns.DISPLAY_NAME/SIZE`）并尝试 `takePersistableUriPermission`；发送前在 `Async` 线程池读取字节（总量上限 15 MB），然后交给 `MailRepository.sendAsync`。
- 分享：`androidx.core.content.FileProvider`，authority `${applicationId}.fileprovider`，只暴露 `files/attachments/`；`MailContentActivity` 用 `ACTION_VIEW` + `FLAG_GRANT_READ_URI_PERMISSION` 的 chooser 打开，无应用可处理时提示。

## 9. 界面流程

```text
Welcome ──(已登录)──> Main
   │
   └──(未登录)──> Login ──(验证成功)──> Main

Main（会话列表）
 ├─ 搜索 → MySearchableActivity → 联系人 → Chat / 邮件 → MailContent
 ├─ 撰写 → SendMailActivity(New)
 ├─ 检查邮件 → 手动同步（Toast 结果）
 ├─ 联系人 → ContactsActivity → Chat / 添加联系人
 └─ 设置 → SettingsActivity → 立即同步 / 退出 → Login

Main → 点击会话 → ChatActivity（线程气泡）
           ├─ 点击气泡 → MailContentActivity（菜单：回复/全部回复/转发/已读/删除）
           ├─ 输入并发送 → SMTP 发送 → 保存本地已发送 → 刷新线程
           └─ 信封按钮 → SendMailActivity(New, 预填收件人)
```

`MailContentActivity` 打开未读的收到邮件时调用 `markSeen(id, true)`；`ChatActivity.onResume` 调用 `markThreadSeen(peerEmail)` 把该联系人所有未读收到邮件标为已读（这是聊天隐喻的一部分）。

## 10. 关键设计取舍

| 决策 | 原因 | 代价 |
| --- | --- | --- |
| 邮件是唯一数据源，不建 conversations/messages 表 | 消除旧版三张表同步 bug 的根源；未读数/最近消息可推导 | 每次会话列表扫描最近 1000 行；复杂查询后续可能需要派生表 |
| 发送后尝试 APPEND Sent + Message-ID 去重 | 没有 Sent 文件夹的服务商也能在其他客户端看到已发送；自动保存的服务商避免重复 | APPEND 可能增加一次 IMAP 连接；异步自动保存仍可能产生重复（见风险） |
| 记录 UIDVALIDITY 并在操作前校验 | 邮箱重建后不会拿旧 UID 标已读/删除/下载附件 | 达到窗口外或校验失败的旧缓存行保持 `uid=-1`，这些邮件的服务器操作只能等下一次同步重新绑定 |
| 本地删除写 tombstone | 防止 Sent/INBOX 同步把已删除邮件拉回 | tombstone 不删除服务器上后来才出现的副本（重建/换设备后可能重现）；退出登录会清空 |
| 聊天消息=真实邮件 | 保留“社交+邮件”的初心但去掉死亡的后端依赖；对方可在任何邮箱客户端收到并回复 | 聊天体验受邮件延迟和主题影响；发送短消息会占用邮件配额 |
| 按联系人聚合线程 | 符合“和某个人聊天”的心智模型；实现简单可靠 | 同一联系人的不同主题混在一个会话；群发归属单联系人 |
| 单账号 | 与原版一致，界面/数据范围可控 | 切换账号需退出并重新同步 |
| 密码认证、不做 OAuth | 不引入外部客户端注册/回调/浏览器依赖；本地 GreenMail 可完整验证 | Gmail/Outlook/M365 等逐步强制 OAuth 的服务可能无法直接登录（需应用专用密码或手动配置） |
| SQLite 缓存明文、凭据 Keystore 加密、`allowBackup=false` | 缓存需要离线可读和可搜索；凭据是最高风险项；避免备份把邮件/凭据带出设备 | 设备已解锁/root 场景下缓存可被读取；依赖设备加密 |
| 保留 XML 自定义视图与旧视觉元素 | 尊重原产品身份，避免“为了新而新”的重写 | Material/无障碍/动态尺寸能力有限；Android 15 需临时 opt-out 边到边 |

## 11. 扩展点

- 新邮件服务商：在 `ProviderPresets.BY_DOMAIN` 加一条预设即可；不需要改 UI。
- 多账号：`mails.account` 列已预留，但 `AccountStore`/`MailRepository` 仍是单账号单仓库；需要账号列表、活跃账号切换和按账号同步策略。
- 草稿/文件夹/服务器搜索：`MailClient` 可增加 Folder 列举/搜索方法，`mails.folder` 已保存实际文件夹名。
- OAuth2：需要新增 OAuth 账号存储、浏览器授权回调和 XOAUTH2 传输认证；`MailClient` 的 IMAP/SMTP 属性构造是主要接入点。
- 真正的边到边：在根布局消费 `WindowInsetsCompat` 并去掉 `values-v35` 的 opt-out。
