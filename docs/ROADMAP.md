# Roadmap 与已知限制

这里列出 2.0.0 有意留下的边界以及后续建议优先级，便于新维护者判断“哪些不是 bug”。

## 已交付（2.0.0）

- Gradle/AndroidX 现代构建（JDK 17、compileSdk 36、minSdk 23、targetSdk 35）
- 直连 IMAP/SMTP：登录校验、INBOX + Sent 同步（各 50/30 封）、已读标志、删除、按需下载附件
- Sent 保存：发送后按 Message-ID 去重并 IMAP APPEND；无 Sent/失败时明确标记本地已发送；tombstone 防止删除后复活
- UIDVALIDITY 记录与校验：标已读/删除/下载附件前验证 UID epoch；变更后重新绑定
- 聊天式会话/线程 UI；聊天输入即 SMTP 回复；本地已发送缓存
- 新邮件/回复/全部回复/转发（引用、线程头 `In-Reply-To`/`References`、Reply-To 支持）；转发不预填原发件人
- SAF 多附件发送（15 MB 上限）；FileProvider 打开收到的附件
- 联系人（拼音分组、过滤、手动添加）、全局本地搜索、设置、Keystore 凭据、退出清理
- 通知：Android 8+ 渠道、Android 13+ 权限拒绝处理、点击通知直达最新新邮件
- 简体中文 + 英文资源；WorkManager 周期后台同步
- 32 个测试：JVM 单元 + GreenMail 真实 IMAP/SMTP 集成 + Robolectric SQLite/Repository，覆盖 de-dup、UIDVALIDITY、Bcc、附件、tombstone、Reply-To 等
- 历史分析、架构、安全、验证、路线图文档

## 已知限制与后续优先级

### P1：真实世界可用性

1. **OAuth 2.0（Gmail / Microsoft 365 / 学校邮箱）**
   - 现状：只支持密码/应用专用密码。Microsoft 365 与部分学校 Exchange Online 已禁用基本认证；新 Bham 学生邮箱通常是 Microsoft 365。旧 `mail.bham.ac.uk` 预设可能已退役。
   - 建议：为 Gmail/Outlook 增加 OAuth 授权（Custom Tabs + PKCE + 本地回调/loopback）、refresh token 用 Keystore 加密、XOAUTH2 接入 IMAP/SMTP。需要用户自带 OAuth client ID（或在构建配置中注入），不能在仓库里硬编码。
2. **多账号**
   - 现状：单账号；`mails.account` 列已存在，但 `AccountStore`/`MailRepository` 假定唯一当前账号。切换/添加账号需先退出。
   - 建议：账号列表 UI、每账号独立缓存/profile、活跃账号切换、统一或按账号同步与通知。
3. **真正的 Android 15 边到边**
   - 现状：`values-v35` 通过 `windowOptOutEdgeToEdgeEnforcement` 退出强制边到边；这是临时措施。
   - 建议：根布局采用 `ViewCompat.setOnApplyWindowInsetsListener` / `fitsSystemWindows`，为 ActionBar、输入栏、底部按钮处理系统栏 insets，然后删除 opt-out。
4. **API 33+ / 35 实机或模拟器验证**
   - 现状：端到端仅在 API 27 模拟器验证；通知权限弹窗、拒绝后的开关回退、Android 12+ PendingIntent、Android 14/15 行为靠代码路径和编译期检查。通知拒绝处理代码已加入 MainActivity/SettingsActivity（回调 + 关闭开关 + 引导系统设置），但未在 API 33+ 运行验证。
   - 建议：CI 或本地增加 API 33/35 模拟器任务；验证 POST_NOTIFICATIONS 拒绝/允许/撤销、通知渠道静音、切后台/Doze 下 WorkManager。

### P2：邮件体验

5. **草稿与发送失败重试**
   - 现状：离开撰写页即丢失未发送内容；发送失败只报错不保存草稿。
   - 建议：本地 drafts 表、自动保存/恢复、草稿箱；SMTP 失败重试与 Outbox 队列。
6. **附件体验**
   - 现状：发送前只能追加不能移除单文件；转发不自动附带原邮件附件；邮件详情不支持保存到 Downloads/分享菜单（只走打开 chooser）；下载后缓存无清理策略/容量上限；HTML 内嵌图片不显示。
   - 建议：附件列表可删除、转发时自动复制/重新获取原附件、保存/分享、LRU 清理；可选在用户确认后加载远程图片。
7. **同步范围与线程**
   - 现状：只同步 INBOX 最近 50 封 + Sent 最近 30 封；不浏览文件夹，无服务器端搜索、IMAP IDLE、POP3；会话按联系人聚合而不是按 References/主题；群发邮件只归一个会话。
   - 已做：同步/退出使用账号 generation + 数据锁，账号切换时丢弃过期同步结果；`seenVersion` 防止同步把用户刚标记的已读覆盖回未读；UIDVALIDITY 记录并校验。仍存在：UI 线程上的 SQLite 读取（会话扫描、搜索、markThreadSeen）和旧邮件清理策略。
   - 建议：
     - 支持标准 `\Sent` 之外的 All Mail / 自定义文件夹浏览；
     - 用 `Message-ID`/`References` 或 `THREAD-REFERENCES` 做主题线程作为可选视图，同时保留“按联系人聚合”；
     - 增量同步（保存 last UID/UIDNEXT）与更早历史分页，减少每次 50/30 封重扫；
     - 把会话列表/搜索/线程查询移到仓库执行器并用生命周期感知回调；
     - 增加服务器搜索与可选 IMAP IDLE（前台/长连接限制）。
8. **群发与联系人边界**
   - 现状：联系人不支持编辑/删除（只能添加）；一个会话的 `peer_email` 只取主收件人。
   - 建议：联系人长按编辑/删除、收藏/分组；多收件人邮件在多个联系人会话中以“抄送”显示或引入按线程视图。

### P3：工程与质量

9. **单元/UI 测试覆盖扩展**
   - 现状：纯 Java 邮件层 + GreenMail 集成测试完整；Repository/SQLite、Activity/ViewModel 行为主要靠模拟器手工验证；WorkManager 真机执行路径没有自动化测试。
   - 建议：Robolectric 覆盖 DAO/Repository；WorkManager `TestDriver`；Espresso/UIAutomator 冒烟测试登录/同步/发送；截图回归。
10. **CI**
    - 增加 GitHub Actions：JDK 17 + Android SDK 36，运行 `assembleDebug`、`lintDebug`、`testDebugUnitTest`；缓存 Gradle。仓库没有 `local.properties` 也应能跑。
11. **构建与发布**
    - 当前 release 未签名/未开启混淆；补充签名配置说明、R8 keep 规则（JavaMail/activation/Gson）与 ProGuard 验证；添加 `LICENSE`（原仓库无许可证文件，需项目所有者决定）。
    - 清理 `Task`/`MainService` 时代留下的未使用旧资源/颜色令牌（已在 2.0.0 删除 175 个未引用资源文件，剩余主题资产仍可进一步精简）。
12. **范围延后项：草稿、应用内语言、同步频率**
    - 这些在 2.0.0 的范围决定中被延后；DoD 计划中的这一部分没有随本版本交付（见 [VERIFICATION.md](VERIFICATION.md)）。建议下一版补齐本地草稿自动保存/恢复、应用内语言设置、可配置同步周期（15/30/60 分钟或仅手动）并做 API 33/35 实测。
13. **依赖升级策略**
    - `com.sun.mail:android-mail` 1.6.7 是较旧但稳定的 JavaMail 移植；关注 Jakarta Mail Android 生态或替代实现。`compileSdk 36`/`targetSdk 35` 升级时同步更新 AndroidX 与 WorkManager 并重跑 API 35 验证。
14. **国际化**
    - 当前简体中文只在 `values-zh-rCN`；zh-Hans/zh-TW/zh-HK 回退到英文。可增加到 `values-zh` 或繁体 `values-zh-rTW`；补充更多语言。
15. **界面可访问性**
    - 保留的旧控件（自定义 SideBar、XListView）和部分小字号/低对比度文字需要无障碍审查（contentDescription、touch target、TalkBack、字体缩放）；新布局已加主要 contentDescription，但还有改进空间。
