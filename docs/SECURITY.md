# 安全与隐私说明

本文说明 Mailssenger 2.0 的威胁模型、保护措施、已知边界，以及旧版遗留凭据的处理方式。

## 1. 威胁模型

假设：

- 设备是用户自己的 Android 手机，系统未 root、锁屏安全设置正常，依赖 Android 的沙箱、SELinux 和系统 Keystore。
- 应用只与用户配置的 IMAP/SMTP 服务器通信，不经过任何 Mailssenger 或第三方服务器。
- 攻击者可能：读取应用私有目录以外的东西、诱导用户访问恶意 HTML 邮件、通过其他应用请求共享附件、在设备丢失后离线分析备份或存储、观察网络流量。

不在防护范围内：

- 已 root/调试版本被接管、恶意输入法/无障碍服务、系统级键盘记录。
- 邮件服务商自身被攻破或账号密码在别处泄露。
- 设备解锁后的物理访问（本地缓存不加密，见 §4）。
- 阻止流量分析（SSL/TLS 保护内容，但连接元数据仍可见）。

## 2. 凭据保护

- 账号密码**只**以密文形式保存在应用私有 `SharedPreferences("mailssenger_account")` 的 `password_enc` 字段。
- 加密：Android Keystore 中别名为 `mailssenger_account_key` 的 AES-256-GCM 密钥；每次加密使用 Cipher 生成的随机 IV；保存格式为 `Base64(IV):Base64(ciphertext)`。Keystore 密钥不可导出。
- 账号文件中的邮箱地址、IMAP/SMTP 主机/端口、安全方式为明文元数据（便于登录前显示/重建连接）；它们不算秘密，但仍受应用沙箱保护。
- 解密失败（密钥丢失、数据损坏）返回空密码，`isLoggedIn()` 为 false，要求重新输入；不会把损坏数据当密码发送。
- **不记录密码**：新代码不打印密码、令牌或完整凭据。旧的 `LoginActivity`/`MailAccount` 曾通过 `System.out`/`Log` 打印密码和账号，已随重写删除。
- **清除**：退出登录会清空账号 SharedPreferences、邮件/联系人表、folder_states/deleted_mail_ids 辅助表、附件缓存目录，并取消 WorkManager 与通知；同步写库用账号 generation 做失效检查，避免退出后旧同步再把上一个账号的邮件写回来。Keystore 中的密钥别名保留（不含明文）；下一个账号加密时复用/使用新的随机 IV。
- 密码在内存中以 `String` 存在（Java 的固有限制），进程被调试时可被读取；未做内存清零。
- 不在应用内提供“记住密码”开关：只要账号存在就保存加密密码以支持后台同步。

## 3. 网络通信

- 默认预设使用 `SSL/TLS`（IMAP 993 / SMTP 465）；部分预设（Outlook/Office 365、iCloud）SMTP 用 `STARTTLS` 587。
- `MailClient` 为每次操作创建独立会话，设置 20 秒连接超时/30 秒读写超时，使用系统默认 TrustStore，并设置 `ssl.checkserveridentity=true`（校验服务器证书主机名）。没有自定义“信任所有证书”的 TrustManager。
- IMAP 启用 `peek=true`：同步读取正文/附件不会改变服务器上的 `\Seen` 标志，避免后台同步悄悄把未读邮件变成已读。
- **`None` 安全模式**：手动配置允许选择 `None`（明文 IMAP/SMTP）。它只应用于本地测试（如 GreenMail）或用户明确信任的内网服务器；界面明确显示 `None`，但不强制拦截。生产邮箱应选择 SSL/TLS 或 STARTTLS。
- **不包含 OAuth 2.0**：凭据是邮箱密码或应用专用密码/授权码。对强制 OAuth 的服务（Microsoft 365/Exchange Online、部分学校邮箱）不提供令牌存储、刷新或撤销管理；这类服务可能直接认证失败。
- **Bcc 隐私**：`MailClient.send` 在 `saveChanges()` 后从消息头中移除 `Bcc`，但保留 Bcc 收件人作为 SMTP envelope 收件人；集成测试验证 Bcc 抄送者能收到邮件且所有副本的头部都不含 Bcc 信息。
- 不支持证书固定（certificate pinning）；依赖系统 CA 与主机名校验。

## 4. 本地数据

- SQLite 缓存 `mailssenger-v2.db` 保存最近同步的邮件头/正文、联系人、附件元数据；附件字节存于 `files/attachments/`。这些**不加密**，位于应用私有目录，受 Android 沙箱和设备全盘加密保护。
- `allowBackup="false"` 与 `dataExtractionRules` 排除规则：不参与系统云备份/设备迁移，避免邮件缓存、附件和加密后的密码被云端备份导出。
- 退出登录清理账号文件、数据库和附件目录；未登录时不会自动同步。
- 旧版 `mailssenger_db` 文件不迁移也不读取；如果设备上残留旧应用数据，它仍留在旧文件里，升级/清理应用数据时应一并删除（Android 卸载/清除数据会处理）。
- 数据库访问使用参数化查询/`instr(lower(...), ?)`；未发现字符串拼接用户输入到 SQL。

## 5. 组件与权限

应用源码 manifest 只声明：

| 权限 | 用途 |
| --- | --- |
| `INTERNET` | IMAP/SMTP 连接 |
| `ACCESS_NETWORK_STATE` | 离线横幅与 WorkManager 网络约束 |
| `POST_NOTIFICATIONS` | Android 13+ 新邮件通知（运行时请求） |
| `VIBRATE` | 新邮件通知声音/振动渠道 |

合并后的 APK manifest 还包含 WorkManager/AndroidX 库自动合入的权限：`WAKE_LOCK`、`RECEIVE_BOOT_COMPLETED`、`FOREGROUND_SERVICE`（WorkManager 内部后台任务所需）以及库私有的 `com.mailssenger.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（保护 AndroidX 动态注册的广播接收器）。它们不用于推送、定位或读取用户数据。旧版的百度推送 SDK 权限与 Umeng 权限已全部移除；没有申请存储、联系人、电话状态、位置等权限。

- 导出的组件：应用自身的 `WelcomeActivity`（LAUNCHER）和 `MySearchableActivity`（`ACTION_SEARCH`，供系统搜索入口使用）。`FileProvider`（`exported=false`）与其他 Activity 不导出。
- 应用源码不再声明 Service/BroadcastReceiver/ContentProvider。合并后的 manifest 包含 WorkManager 的内部组件（`SystemJobService`、`SystemAlarmService`、约束代理广播接收器等）和 AndroidX 启动/Profile 组件：其中 `SystemJobService` 受系统签名权限 `BIND_JOB_SERVICE` 保护，`DiagnosticsReceiver` 与 `ProfileInstallReceiver` 受 `DUMP` 权限保护，其余接收器 `exported=false`。这些是库为后台同步/性能分析提供的标准组件，不暴露业务数据。
- `FileProvider` authority 为 `${applicationId}.fileprovider`，只映射 `files/attachments/`，通过 URI 临时读权限授给用户选择的外部应用。附件文件名在做路径分隔符剥离/字符替换后才落盘，`fetchAttachment` 不接受任意路径。
- 旧版 `android.support.v7`/`android.support.v4`/Umeng/Baidu 组件全部移除，不存在旧的导出组件或 `android:exported` 遗漏。
- `POST_NOTIFICATIONS` 被拒绝时不会保持“通知开启”的假状态：MainActivity/SettingsActivity 回调会把开关和偏好设为关闭，并提供跳转到系统应用通知设置的入口。
- 除 `allowBackup="false"` 外，还提供 `res/xml/data_extraction_rules.xml`，在 Android 12+ 同时排除 cloud-backup 与 device-transfer。

## 6. 邮件内容渲染

- 不再使用 WebView。邮件详情用 `TextView` + `HtmlCompat.fromHtml` 渲染 HTML 回退正文：
  - 不执行 JavaScript；
  - 不自动加载远程图片/样式/字体（不会向发件人泄露“已打开”回调或 IP）；
  - 链接由 `LinkMovementMethod` 打开外部浏览器；没有可处理的应用时 Android 会提示。
- 纯文本正文优先展示；只有正文为空时才用 HTML 回退。
- 邮件头、主题和附件名按 RFC 2047/客户端字符集解码；不把未解码的服务器字符串直接拼接到 UI 外路径。
- 恶意超长/畸形 MIME：`MailParser` 对每个 multipart 子部分分别 catch 异常，跳过坏部分而不崩溃整个同步；正文大小没有硬截断（下一页 ROADMAP 提到未来可加限制）。

## 7. 旧版遗留凭据（重要）

旧版仓库与 git 历史中存在**真实**的敏感信息：

- `A.UniBirham/src/com/mailssenger/CommonApplication.java` 的百度推送 `API_KEY`/`SECRIT_KEY`；
- 旧 `LoginActivity` 中硬编码的测试邮箱/密码、以及预填在布局和调试菜单里的账号；
- `A.UniBirham/res/layout/log_in.xml`、`main_listview_item.xml` 等处的示例邮箱/账号；
- 旧 git 历史（`ca61736` 及更早）仍保留这些内容；2.0 的工作树、文档和测试中已经不再包含它们（已做敏感串扫描）。

处理要求：

1. **轮换/吊销**旧账号密码、应用专用密码/授权码、百度推送 API Key/Secret，并把相关账号视为已泄露。
2. 如果要公开新仓库或把它推送到公共远端，先清理历史（例如 `git filter-repo`）或创建干净的 orphan 历史；仅仅在最新 commit 删除文件并不会从 git 历史中移除敏感值。
3. 旧版未提交的本地调试改动（含硬编码账号）没有被合并或提交；本次现代化过程中也未把它们带入新代码。
4. 旧版 README/文档中的个人邮箱地址同样属于个人信息，公开前请评估是否需要清理。

## 8. 报告问题

如果发现安全问题，请通过仓库维护者私下联系，不要在公开 issue 中粘贴凭据、邮箱或可利用细节。修复前建议用户先在“设置 → 移除账户并退出登录”并轮换邮箱密码/应用专用密码。
