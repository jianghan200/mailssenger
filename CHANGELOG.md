# Changelog

## 2.0.0 — 2026-12-16

现代化重构与功能补全；对应 git 提交从 Gradle 迁移到当前 master。

### 构建 / 工程

- 从 Eclipse ADT 迁移到 Gradle 8.13 + AGP 8.13；`compileSdk 36`、`minSdk 23`、`targetSdk 35`，JDK 17。
- 标准 `app/` 模块布局；删除 `bin/`、`gen/`、Eclipse 元数据、`library-*`、`android-support-v7-appcompat` 源码模块与旧 jar。
- AndroidX AppCompat 替代手写 support-v7 源码；JavaMail 改用 `com.sun.mail:android-mail/android-activation`；Gson 走 Maven；WorkManager 2.10。
- 删除 175 个未引用资源文件和旧 Umeng 资源；新增简体中文资源 `values-zh-rCN`；修复损坏的 9-patch/大写扩展名资源。
- 新增 `docs/` 文档、截图与 32 个绿色测试（JVM 单元/GreenMail 集成 + Robolectric SQLite/Repository）；Gradle wrapper 随仓库提供。

### 功能

- 服务器 Sent：SMTP 发送成功后按 Message-ID 去重并通过 IMAP APPEND 写入 Sent；没有 Sent/APPEND 失败时本地标记“仅保存在本机”；删除本地未同步已发送时尽力按 Message-ID 清理服务器副本，并用 tombstone 防止同步复活。
- IMAP UIDVALIDITY：记录每文件夹 epoch，标已读/删除/下载附件前校验；变更后下次同步按 Message-ID 重新绑定 UID。
- 回复遵守 `Reply-To`；回复全部排除自己并包含原参与者；转发不预填原发件人；HTML 链接点击前确认；日期格式使用系统 locale 骨架。
- 仅保留一个账号的直连 IMAP/SMTP：登录时校验 IMAP 与 SMTP；预设覆盖 Gmail、163、126、Yeah、QQ/Foxmail、Outlook/Microsoft 365、iCloud、Yahoo、伯明翰旧服务器；支持手动主机/端口/安全方式与本地部分用户名。
- 会话列表按联系人聚合；聊天线程中每封邮件是真实 MIME 邮件；聊天输入直接发送 SMTP 回复并保存本地已发送。
- 邮件详情：安全 HTML/纯文本渲染、收件人/抄送/密送、附件列表与按需 IMAP 下载、系统 chooser 打开。
- 撰写/回复/全部回复/转发：引用原文、`In-Reply-To`/`References` 线程头、SAF 多附件（15 MB 限制）、Bcc 不进入邮件头。
- 已读/未读、删除（同步服务器）、单封/整线程已读；未读徽标与会话排序。
- 联系人：从邮件自动创建、拼音分组、过滤、手动添加；全局本地搜索邮件与联系人。
- 设置：账号/服务器摘要、立即同步、通知/声音/后台同步/头像开关、移除账号并退出（清空凭据、缓存、联系人、附件、folder_states、tombstones）。
- WorkManager 约 15 分钟后台同步（KEEP 调度、网络约束、重试策略、账号 generation 防止退出后写入）；Android 8+ 通知渠道、静音/有声渠道、Android 13+ 权限请求与拒绝回退；点击通知直达最新新邮件。
- 测试：32 个，覆盖 Sent APPEND/去重、UIDVALIDITY、Bcc、附件、tombstone、Reply-To 与仓库/DB 行为；本地 GreenMail + API 27 模拟器端到端记录见 docs/VERIFICATION.md。
- 密码用 Android Keystore AES-256-GCM 加密；关闭备份；清除硬编码凭据/调试菜单/详细密码日志。
- 保留欢迎页、登录页、气泡/联系人/字体与头像等原视觉资产；修复返回箭头、右气泡对齐、短邮箱头像越界等问题。

### 同步与安全修复

- 修复：同步读取正文意外把服务器未读标为已读（IMAP `peek=true`）。
- 修复：只有自身地址时回退选错回复对象；未读/已读状态在同步与用户操作并发时被覆盖（`seenVersion` + 数据锁）。
- 修复：退出/切换账号期间在途同步写回旧数据或发旧通知（generation 校验 + 锁内清理）。
- 修复：本地已发送被 INBOX 同 Message-ID 收养/覆盖（仅 Sent 同步可收养）；发送后 Sent 同步重复插入；删除后 Sent 同步复活（tombstone）。
- 修复：带文件名但没有 `Content-Disposition: attachment` 的文本附件被当正文；附带 `.eml` (`message/rfc822`) 附件消失。
- 修复：通知权限被拒绝后设置仍显示开启且永不提醒；点击通知只回主界面不定位新邮件。
- 修复：AccountStore 忽略 `commit()` 结果；数据库 UI 线程读取的问题仍在路线图中。

### 修复（旧版确定性缺陷）

- 登录不再只识别四个域名并写死 QQ 账号；校验端口/邮箱格式并验证 SMTP，不再静默忽略登录失败。
- IMAP 同步使用 `peek=true`，下载正文不会误标已读；未读标志、UID 和文件夹在检索/同步间正确对应；处理 0 封/少于 limit 封邮件。
- SMTP 发送使用真实认证、UTF-8 编码、MIME 附件与 Bcc 头剥离；发送异常返回失败。
- 邮件组同步不再依赖已停服的百度推送/自建服务器；聊天不再依赖双方安装 App 的后端。
- 删除旧的 WebView 任意 HTML 加载，改用无脚本的 TextView 渲染；修复旧 `MsgHeader` 硬编码中文标题。
- 退出登录会真正清除凭据和本地缓存，不会让下一个账号看到上一个账号的邮件。

## 1.0 / 0.31 — 2013–2014 旧版（仅历史）

- 原 README 与第一性原理分析见 [docs/LEGACY_ANALYSIS.md](docs/LEGACY_ANALYSIS.md)。
- 最后历史提交：`ca61736`（2018 年移除部分个人信息），其父提交 `9dc29ab`（0.31 milestone）。
