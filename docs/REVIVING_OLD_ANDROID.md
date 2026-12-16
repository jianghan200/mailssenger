# 老 Android 项目复活手册（本机实战版）

> 以 Mailssenger（2013 年 Eclipse/ADT 学生项目 → 2026 年 Gradle/AndroidX）为例，记录在这台 Mac 上让老 Android 项目重新可构建、可运行、可验证的注意点。目标是**可复用的操作顺序和踩坑清单**，不是 Mailssenger 使用说明。

适用：

- Eclipse/ADT 或早期 Android Studio 的旧工程，源码还在，但依赖的 SDK/服务已停服、无法直接构建。
- 需要保留原包名、图标、界面语言、产品定位，同时把它带回现代 Android 工具链。
- 你愿意先做构建和验证，再决定哪些功能重建、哪些功能明确砍掉。

不适用：

- 想换技术栈“顺便现代化”（例如 Java/XML 改 Compose、换语言）；本手册不把换栈当作复活的前提。
- 想完整复刻已停服的自建后端、IM 服务或推送服务（通常应换成公开协议/系统能力，或明确砍掉）。

相关实现证据：[README.md](../README.md)、[docs/LEGACY_ANALYSIS.md](LEGACY_ANALYSIS.md)、[docs/VERIFICATION.md](VERIFICATION.md)、[docs/SECURITY.md](SECURITY.md)。

---

## 0. 先记住十条原则

1. **先能构建，再谈功能。** 构建迁移（Eclipse → Gradle/AndroidX）单独做、单独提交；不要和业务重写混在一个提交里。
2. **先读旧 README 和 git 历史。** 分清“旧产品的目标”和“2013 年实现目标的手段”。停服的推送/自建服务器通常应该砍掉，而不是复刻。
3. **不主动换语言、框架、视觉风格。** 原项目是 Java + XML，就先用 Java + XML；保留包名、图标、头像和主题色。环境配置参考旁边的现代项目，不等于要把对方的架构搬过来。
4. **旧依赖先 `grep` 再删。** 旧 `.jar`、`.so`、vendored support library、Eclipse `bin/`/`gen/` 只有在确认无引用、并且每次删除后都重新构建时才安全。
5. **把旧凭据当作已泄露。** 旧账号、密码、API key、token 可能在工作树、资源、注释和 git 历史里。不要复制到新代码/新文档；轮换、吊销，公开前再处理 git 历史。
6. **验证写事实，不写愿望。** 每次“已验证”都对应实际运行过的命令、日志或截图；没跑过的设备/服务商/接口明确列成未验证。
7. **小步提交。** 迁移、功能、修复、测试、文档分开提交；提交信息用“做了什么/为什么”，不要一个 “update” 包办全部。
8. **不破坏现场。** 有未提交的旧版 WIP 时先明确 stash 并标注；不要随手 `reset --hard`/`clean -fd`。当前分支如果停在旧 commit 且有本地改动，可以用临时 `git worktree` 在另一目录完成新工作，再提交回目标分支。
9. **用真实运行验证 UI。** 代码能编译不代表界面正常；要安装到模拟器/真机、截图检查、读 logcat。旧布局在 AndroidX 下经常出现返回箭头、主题覆盖、对齐等“看起来坏掉”的问题。
10. **最终产物要能离开你。** 构建命令、环境路径、测试命令、截图、限制说明都写进 README/VERIFICATION；不要只留在终端里。

---

## 1. 这台机器的环境（先抄下来）

本次验证的实际环境（macOS x86_64）：

| 项 | 值 |
| --- | --- |
| 默认 `java` | Java 1.8.0_11（**不能**直接用于 AGP 8.13） |
| 本项目 JDK 17 | `/Users/Han/Library/Java/JavaVirtualMachines/corretto-17.0.13/Contents/Home` |
| Android SDK | `/Users/Han/Library/Android/sdk` |
| 已安装平台 | `platforms;android-30/32/34/35/36`（本项目用 36） |
| Build Tools | `36.0.0`（另有 32.0.0 ~ 35.0.0） |
| 参考项目 | `/Users/Han/Hanx/Code/AIResearch/MusicPlayer-master`（同为 minSdk 23 / targetSdk 35 / compileSdk 36 / Gradle 8.13） |
| 模拟器 AVD | `Nexus_5X_API_27`（Android 8.1，API 27，x86） |
| 模拟器镜像 | `system-images;android-27;google_apis_playstore;x86`（Play Store，**user build**） |
| 本机 GreenMail 测试端口 | SMTP 3025 / IMAP 3143（仅测试，明文） |

每次打开新终端，先执行：

```bash
export JAVA_HOME=/Users/Han/Library/Java/JavaVirtualMachines/corretto-17.0.13/Contents/Home
export ANDROID_HOME=/Users/Han/Library/Android/sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
java -version   # 必须看到 17.x
```

`local.properties` 在每个 Gradle 项目里写一次，并且**不要提交**：

```properties
sdk.dir=/Users/Han/Library/Android/sdk
```

参考项目 [MusicPlayer-master 的 agent.md](/Users/Han/Hanx/Code/AIResearch/MusicPlayer-master/agent.md) 里还有两条本机经验，换项目仍然适用：

- 默认 shell Java 是 8，AGP 必须显式用 JDK 17。
- `~/.gradle/gradle.properties` 曾配置过 `127.0.0.1:1087` 的本机代理；备份是 `~/.gradle/gradle.properties.bak-dsh`。如果 Gradle 卡在下载依赖，先检查这个文件和本机代理是否开启，不要先怀疑依赖仓库。本次 Mailssenger 依赖下载正常；Robolectric 首次拉取 Android SDK jar 大约用了 **4 分 48 秒**，不是卡死。

### 1.1 AVD 现状与启动命令

`Nexus_5X_API_27` 的 AVD 配置做过修复：原先 `skin.path` 指向不存在的 `/Users/Han/AndroidSDK/skins/nexus_5x`，启动时报 `unknown skin name nexus_5x`；已移除该行、设置 `skin.name=1080x1920`，并保留了备份（AVD 目录下 `config.ini.bak-1797422443`）。

```bash
# 无窗口、无音频、冷启动；日常自动化足够
$ANDROID_HOME/emulator/emulator -avd Nexus_5X_API_27 \
  -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -netdelay none -netspeed full &

adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
```

注意：

- 该 AVD 使用 `google_apis_playstore` **user build**，不要假设可以 `adb root` 或随便改系统属性。
- 为做中文截图验证，上次结束时这台 AVD 的系统首选语言被改成了**简体中文（中国）**；下次启动如果系统界面是中文，这是预期行为，不是应用故障。改回英文：`Settings → System → Languages & input → Languages`，把 English 拖到第一位。
- 本机实测：只执行 `adb shell settings put system system_locales zh-CN`（未重启框架）后，`am get-config` 仍是 `en-rUS`；最终通过系统 Settings UI 切换成功。没有 root 时，不要指望改完设置立刻生效。中文界面的完整切换步骤见 §2.6。
- 真机经验（来自 MusicPlayer 的 agent.md）：本机曾连接的 Redmi K20 Pro（Android 10 / MIUI）拦截 `adb shell input`、`sendevent`、`uiautomator runtest`。如果其他项目要在那台真机上自动点击，需要 debug-only 的控制接收器（如广播驱动）或手工验证；不要假设 `adb input` 在真机上一定可用。

---

## 2. 推荐路线（按顺序做）

Mailssenger 的实际时间线大致是：

1. 基线盘点 + 编写第一性原理分析（提交 `4656e1f`）
2. Eclipse/ADT → Gradle/AndroidX 构建迁移（`235a0ee`）
3. 重写邮件引擎/数据层/主流程（`74c7466`）
4. 修复同步正确性、补 Sent APPEND/UIDVALIDITY、补测试和本地化（`99bb47e`、`1bb9d86`）
5. 补 README、架构/安全/验证/路线图和截图（`7637e83`）

### 2.1 先冻结基线、做盘点

- 立即记录当前 git 状态：`git status`、`git log --oneline -10`、`git branch -vv`。如果有未提交的本地改动，先确认是不是用户 WIP；不要直接丢弃。当前工作区如果停在旧 commit、又需在目标分支（如 master）继续写文档/代码，可以用 `git worktree add --detach /tmp/<name>-wt <branch>` 在独立目录操作，完成后把分支前移并移除 worktree，避免强行切换当前目录或破坏现场。
- 旧项目可能已经有人做过半截迁移（未提交的换包、调试代码、硬编码账号）。可以临时 stash，但要写清楚说明，例如：
  `git stash push -u -m "legacy WIP before modernization (contains credentials - do not apply)"`。**这种 stash 不要在新代码里 apply**，只作为以防万一的备份。
- 读旧 README、旧 `AndroidManifest.xml`、`.project/.classpath`、`project.properties`、`libs/`，列出：
  - 旧工程结构：`A.UniBirham/`、`library-*`、`android-support-v7-appcompat` 等；
  - 实际调用到的库和根本没有使用的库（Mailssenger 的 README 写了 AFinal/AFileChooser/SlidingMenu，实际代码零调用；真实 ORM 是 xUtils，推送是百度）；
  - 哪些功能依赖已经不可用的东西：Umeng 统计、百度云推送 + `.so`、自建 `/api` 服务器、硬编码测试账号；
  - 哪些是产品目标（邮件/聊天/联系人/中英双语/学校定位），哪些只是当年实现手段。
- 把“旧版想做什么、实际做到了什么、为什么”写成 [LEGACY_ANALYSIS.md](LEGACY_ANALYSIS.md)。这份文档比后来的代码更能防止走偏。
- 看许可证和署名。旧仓库往往没有 `LICENSE`；不要擅自假定开源许可，保留原 README/作者信息，发布前补齐许可证。
- 记录设备/服务商范围。Mailssenger 只有本地模拟器 + GreenMail 验证，README 就把真实 Gmail/QQ/163/Outlook/Bham 和 OAuth 标成未验证/不在范围。

### 2.2 构建迁移：只做迁移，不改业务

**目标**：`./gradlew :app:assembleDebug` 成功产出 APK，代码行为暂时不变。成功后立即提交；不要一边迁移一边重写业务。

操作要点：

1. 把旧的 `src/`、`res/`、`AndroidManifest.xml` 移到标准 `app/src/main/`；用 `git mv`，移动完立刻确认没有出现 `res/res` 这种嵌套。
2. Gradle Wrapper 可直接用参考项目的同版本文件（`gradlew`、`gradlew.bat`、`gradle/wrapper/*`，Gradle 8.13）；AGP 8.13.0。在 `gradle.properties` 里启用 AndroidX：
   `android.useAndroidX=true`、`android.enableJetifier=true`（如果依赖里还有老 support 包）。
3. `app/build.gradle` 设置 `namespace`（AGP 8 必需）、`applicationId`、`compileSdk 36`、`minSdk 23`、`targetSdk 35`，`compileOptions.sourceCompatibility/targetCompatibility = JavaVersion.VERSION_17`。多模块或库项目先只迁一个可运行 app。
4. 去掉 Eclipse 生成物（`bin/`、`gen/`、`.classpath`、`.project`）和旧 support 库源码模块；把 jar 依赖换 Maven 坐标或只保留真正需要的本地 jar。Mailssenger 删掉了 Umeng、百度推送、xUtils、vendored support 模块和预编译 `.class`。
5. 预期会遇到的错误（不要逐个“修”业务，先让编译过）：
   - 旧类继承 `ActionBarActivity`/自定义 `ActionBarDrawerToggle` 构造器 → 换 AppCompat 或先删未用代码；
   - `Notification.setLatestEventInfo` 等已删除 API；
   - JavaMail for Android 没有 `javax.mail.LoginFailedException`、`Message.getMessageID()` 等桌面 JavaMail 方法，要用可用 API 或 `getHeader("Message-ID")`；
   - 资源里的旧 Style/Attr 引用了已删的 support 库属性；先处理由迁移引入的编译错误；
   - `META-INF/NOTICE.md`/`LICENSE.md` 重复：在 `packagingOptions` 排除；
   - 如果同时引入 Kotlin 库，可能出现 `kotlin-stdlib-jdk7`/`jdk8` 版本冲突，Mailssenger 用 Kotlin BOM 1.8.22 解决。Java 项目也常因为 AndroidX 回调而引入 Kotlin stdlib，不要忽略这类冲突。
6. **targetSdk 35 与 Android 15 边到边**：Android 15 对 target 35 强制 edge-to-edge；旧布局如果在 ActionBar/状态栏下固定定位，可能重叠。Mailssenger 的临时做法是在 `res/values-v35/styles_mailssenger.xml` 中定义 `Theme.Mailssenger` 继承 `Base.Theme.Mailssenger`，并加 `windowOptOutEdgeToEdgeEnforcement=true` 保留旧布局（该 opt-out 只面向 target 35，后续版本可能移除）。注意 qualified 目录中的同名 style 是**整体替换**：要显式继承 base，否则会丢失全部主题属性。长期方案是根布局消费 WindowInsets；我们没有 API 35 设备实测这个 opt-out，只做了构建/代码验证，升级 target 前请先真机验证。
7. 资源是旧项目的第一大坑，见 §3 速查表。几个 Mailssenger 实例：
   - AAPT2 无法解析格式损坏的 `search_bar_edit_normal.9.png`/`search_bar_edit_pressed.9.png`：它们虽然叫 9-patch，但不是合法 9-patch，改成普通 `.png` 才通过；
   - 文件名大小写：`show_head_toast_bg.9.PNG` 改成小写；
   - 合并 `strings.xml` 时出现两个 `<resources>` 根，AAPT 报错；合并后用 Python `ElementTree` 或 `xmllint` 检查 XML；
   - 旧 `values-v11`/`values-v14` 里的同名主题会**整体替换**基础目录里的主题，而不是合并。Mailssenger 的 v14 主题只设置了 `android:actionBarStyle` 等平台属性，导致 AndroidX 不使用 AppCompat 的 `actionBarStyle`，界面变成了默认深色 ActionBar；清理重复主题后，ActionBar 回到旧生成器留下的珊瑚色素材。**这是视觉判断问题，不只是编译问题**：清理前后都要截图对比，确认保留的是旧产品身份，而不是默认主题。
8. 构建通过后立即提交，例如 `build: migrate <project> from Eclipse ADT to Gradle + AndroidX`。这是后面所有改动的可回退基线。

> 本机环境要固定：不要通过全局改 `java` 链接来“修” JDK；每个终端/命令显式设置 `JAVA_HOME`，这样别的旧项目不会互相影响。

### 2.3 清理与安全基线

- 用 `grep -R` 搜索旧 SDK 包名并确认无引用后再删：`com.umeng`、`com.baidu`、`com.lidroid.xutils`、`org.apache.http`、`android.support` 等。确认 `app/libs/`、`.so`、Manifest 和构建脚本都清干净。APK 可用 `unzip -l` 检查是否还带旧 jar/so。
- 看**合并后的 manifest**，不是只看源码 manifest：
  `app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml`。
  WorkManager/AndroidX 会合入一些你看不到的权限和组件——Mailssenger 合并后多了 `WAKE_LOCK`、`RECEIVE_BOOT_COMPLETED`、`FOREGROUND_SERVICE`、库私有权限，以及 `SystemJobService` 等组件；Security 文档必须写真实合并结果，不能只写“我们只申请了 4 个权限”。
  - 每个 `activity`/`service`/`receiver`/`provider` 显式 `android:exported`；
  - 只有真的需要外部调用的组件才导出；导出组件检查 permission；
  - 配置 `FileProvider`（`exported=false`，映射最小目录）；不要让旧版 `WebView`、明文存储、动态广播接收器留到新包。
- 检查凭据：
  - 不要打开旧 stash 后把硬编码账号/密码复制到新代码；
  - 用 grep 扫源文件、布局、资源、manifest、文档里的 `password`、`api_key`、`secret`、`token`、`@` 邮箱；
  - 删除当前工作树里的真实凭据只是第一步，git 历史仍保留；公开/共享前要 `git filter-repo` 或重建干净历史，并轮换/吊销旧账号、应用专用密码、API key。旧 README/门户上的个人邮箱也要考虑。
  - 示例：Mailssenger 旧体系里的百度推送 key/secret、硬编码邮箱账号在旧提交深处；新代码、docs 和测试只使用 `@example.com`/本地 GreenMail。
- 移除旧演示数据和调试入口：登录页预填账号、MainActivity 调试菜单、demo 用户、写死的头像/个人信息。旧 `send_mail.xml`/`log_in.xml` 里的占位地址也要清。
- 资源裁剪要“从根追踪”，不要凭文件名删：
  - 根 = Manifest 引用、Java 的 `R.layout/R.drawable/...`、保留的 layout/menu/style/theme 引用；递归追踪 `@drawable/@color/@anim/@xml`。
  - Mailssenger 用脚本从 392 个文件资源里删掉 175 个不可达文件，`res` 最终约 1.1 MB；但 ActionBar、头像 `h0..h18`、9-patch 等主题资产仍必须保留。
  - 删除后必须完整 `assembleDebug`；旧 `values-vXX`、未用的 attr/dimen/drawable 是主要候选，不要删运行时动态查名字的资源（例如 `getIdentifier`）。
- 安全基线（任何邮箱/隐私类 app 都适用）：
  - 凭据只保存密文（Keystore AES-GCM），`allowBackup=false`，并加 `dataExtractionRules` 排除 Android 12+ 的 cloud-backup/device-transfer；
  - 退出登录真正清除凭据、缓存、联系人和附件；账号切换要防止后台同步把旧账号数据写回来；
  - 不再让 WebView 加载不可信 HTML；用安全文本渲染，链接点击前确认；
  - 不打印密码/token，不把邮件正文/附件路径写日志；保留最小权限。
- **现代 Android 运行时逐项检查**（旧代码通常全部缺失）：
  - Android 8+：通知渠道；`NotificationCompat.Builder(context, channelId)`；静音/有声渠道按设置选择。
  - Android 11+：scoped storage——不要再申请 `WRITE_EXTERNAL_STORAGE`；收/发附件用 SAF（`ACTION_OPEN_DOCUMENT`）和 `FileProvider`，并授予/回收临时 URI 权限。
  - Android 12+：每个含 intent-filter 的组件显式 `android:exported`；`PendingIntent` 显式 `FLAG_IMMUTABLE` 或 `FLAG_MUTABLE`。
  - Android 12+：`allowBackup=false` 之外补 `dataExtractionRules`，避免系统迁移/云备份带走凭据或邮件缓存。
  - Android 13+：`POST_NOTIFICATIONS` 运行时权限；首次启动请求、拒绝后把开关回退、引导系统设置；如果只测 API 27，必须把这条标成未验证。
  - Android 14+：前台服务类型、精确闹钟等要按实际使用声明；本项目不使用这些能力，不要照搬旧 manifest。
  - Android 15：target 35 的 edge-to-edge（见 §2.2 第 6 条）。
  - 文件共享：Android 7+ 不允许 `file://` URI 跨应用；统一 `FileProvider`，检查 authority 与映射目录；AndroidX 下 FileProvider 的 meta-data 名称仍然是 `android.support.FILE_PROVIDER_PATHS`，不要误以为是遗漏的 support 引用。

### 2.4 重写业务：以“产品的第一性原理”为准

先写清最终最小可用范围，再改代码：

- **保留身份**：包名、应用名、图标、主要配色、头像/欢迎页/图标资源、原语言选择逻辑。Mailssenger 没有改成 Kotlin/Compose，也没有换掉旧头像和欢迎页。
- **砍掉死后端**：Mailssenger 的“社交”依赖自建 `/api` + 百度推送，已经无法运行；最终把“聊天”定义为真实邮件对话：短消息通过 SMTP 回复发出，按联系人聚合本地邮件。旧 `Task`/`MainService` 轮询队列、Umeng、百度推送全部删除，改用 WorkManager + 系统通知。
- **唯一数据源**：不要让 `conversations`、`messages`、`contacts` 多张表互相“同步未读数”。Mailssenger 用一张 `mails` 表派生会话、未读数、联系人和搜索；数据层只在一个仓库里合并网络和 SQLite 结果。
- **只做必要迁移**：旧缓存 schema 缺字段时，最省事且正确的方式往往是换新 DB 文件名（`mailssenger-v2.db`）后从服务器重建，而不是写复杂的旧 ORM 迁移；发布后的升级再认真写 `ALTER TABLE`。
- **领域正确性优先于 UI 美观**。邮件项目里真正贵的 bug 包括：
  - IMAP 读取正文默认可能置 `\Seen`，必须用 `peek`；否则同步后未读全变已读；
  - 只存 UID 不存 UIDVALIDITY，邮箱重建后会标错/删错/下载错；记录 epoch，操作前校验；
  - 发 SMTP 后本地存“已发送”，但服务器 Sent 没保存：其他客户端看不到；需要 IMAP APPEND，并在服务商自动保存时按 `Message-ID` 去重；
  - 本地已发送删除后，下一次 Sent 同步又把它拉回来；要给无 UID 的删除写 tombstone，并尽量按 Message-ID 清服务器副本；
  - Bcc 必须在 SMTP envelope 里保留、从发出去的头部里剥离；
  - JavaMail `saveChanges()` 可能覆盖预先设置的 `Message-ID`，要在它之后设置；本地 `Message-ID` 要能让 Sent 同步认回同一封邮件；
  - 回复要遵守 `Reply-To`；转发不能预填原发件人；`References`/`In-Reply-To` 要正确构造；`message/rfc822`、带文件名但无 `Content-Disposition` 的文本附件不能丢；
  - 签名/加密、OAuth 等都应有明确范围：Mailssenger 明确不做 OAuth，并提醒 Gmail/QQ/163/iCloud 用应用专用密码，Microsoft 365 可能拒绝密码登录。
- **别让异步任务破坏状态**：
  - AndroidX WorkManager 的周期任务用 `ExistingPeriodicWorkPolicy.KEEP`，不要每次进程启动都 `UPDATE`（会把初始延迟重置，导致周期任务永远“快到点但不到点”）；
  - 每次网络请求回来，检查账号 generation 是否变化；退出/登录时递增并在锁内清理，否则在途同步会把旧账号邮件写回来或发旧账号通知；
  - 用户刚标记已读时，后台同步不能拿旧服务器状态覆盖；记录 seen 版本，在同步提交时保护；
  - 只给 UI 线程留立刻的本地 DB 小更新；网络绝不持 DB 锁，详见 [ARCHITECTURE.md](ARCHITECTURE.md) 的并发模型。
- **范围要诚实**：[ROADMAP.md](ROADMAP.md) 和 [LEGACY_ANALYSIS.md](LEGACY_ANALYSIS.md) 第 7 节列了明确未做的草稿、应用内语言切换、同步频率、OAuth、文件夹浏览等。不要把旧分析里的“理想 DoD”当成“已交付”；用户会看 README 和验证记录，不会读你的内心计划。

### 2.5 测试：先用本地真协议替身

Mailssenger 最终有 32 个测试（提交 `1bb9d86`）：

- 纯 JVM：预设、配置、地址/MIME/线程头/编码解析；
- GreenMail（JVM 内 IMAP/SMTP）：登录校验、发送 + 收信 + Bcc + 附件 + 已读 + 删除、Sent APPEND、去重、UIDVALIDITY 拒绝；
- Robolectric（SQLite + GreenMail 真实 sockets）：DAO 新列/查询、Repository 同步/未读 markThreadSeen/Reply-To/本地 Sent/tombstone/附件；
- 模拟器：端到端登录、手动配置、附件选择、通知、深链、中文和截图。

可复用的测试经验：

1. **能脱离 Android 的逻辑就保持纯 Java**（地址解析、MIME、协议客户端、配置），这样 JVM 测试和 GreenMail 都能直接跑。
2. **GreenMail 使用动态端口**（`ServerSetup.dynamicPort()`）避免端口冲突；`setUser(email, login, password)`；`waitForIncomingEmail` 后断言；设置 `mail.imap.peek=true` 才能验证未读标志保持。GreenMail 默认**没有 Sent 文件夹**：测试 APPEND/本地 Sent 收养前要先创建 `Sent`（JavaMail `Folder.create(Folder.HOLDS_MESSAGES)`），否则只能验证“服务器无 Sent 时本地已发送”的路径。
3. **Robolectric 测试与自定义 Application 的冲突**：Mailssenger 的 `CommonApplication.onCreate()` 会初始化 WorkManager；Robolectric 不会自动跑 AndroidX Startup 的初始化 Provider，于是 `WorkManager.getInstance()` 抛 `IllegalStateException`。解决：DAO 测试用 `@Config(application = android.app.Application.class)`；Repository 测试用普通 Application + `new MailRepository(context, fakeAccountStore)` 注入。若必须测 WorkManager，用 `androidx.work:work-testing` 初始化后再测，不要在应用代码里静默吞异常。
4. **Robolectric 不支持 AndroidKeyStore**：把 `AccountStore` 的 Keystore 加密测试放进 Robolectric 会保存失败/无法加密；不要硬写。用真实模拟器 + `adb shell run-as` 读取 `shared_prefs` 来验证密文，或用测试注入的 AccountStore 验证业务逻辑，并在文档中说明加密测试的覆盖边界。我们的 Keystore 验证就是模拟器证据，不是 JVM 测试。
5. GreenMail 测试中若自己构造 `MimeMessage` 并设置 `Message-ID`，要在 `saveChanges()` 之后设；否则 JavaMail 会生成自己的 Message-ID（我们实际踩到，测试一开始以为去重逻辑坏了）。
6. 首次跑 Robolectric 会下载 Android SDK 的 instrumented jar，本机约 4m48s；不要中止构建；后续缓存后约 10 秒。给测试/CI 留时间。
7. 测试报告要写“32 个测试 0 失败”，同时给出测试命令；`lintDebug` 0 error 但可能有 warning，不要写成“lint 全绿”。
8. 补测试时要问“它多大程度保护真实 bug？”Mailssenger 的 `peek`、Reply-To、tombstone、Sent 去重都是测试逼出来的，不是为覆盖率写的。

### 2.6 模拟器和手动验证

**推荐顺序**：先登录成功 → 同步 → 阅读/附件 → 回复/转发 → 本地已发送 → 服务器 Sent → 删除/已读 → 搜索/联系人 → 退出清理 → 重新登录 → 通知/后台同步 → 中文界面。每一步用 `adb` 查 DB/logcat/服务器，不只看界面。

#### 本地邮件服务器（GreenMail）

```bash
# 宿主机（不是模拟器）启动；必须 bind 0.0.0.0 才能被模拟器 10.0.2.2 访问
java -Dgreenmail.setup.test.smtp -Dgreenmail.setup.test.imap \
  -Dgreenmail.hostname=0.0.0.0 \
  -Dgreenmail.users=alice:secret@example.com \
  -Dgreenmail.users.login=email \
  -jar greenmail-standalone-1.6.15.jar
```

- 账号：`alice@example.com` / `secret`；登录名是完整邮箱需要 `-Dgreenmail.users.login=email`。
- 模拟器 IMAP：`10.0.2.2:3143`、SMTP：`10.0.2.2:3025`、安全方式 `None`；邮箱域名 `example.com` 不在预设里，登录页会自动展开高级设置。
- GreenMail 默认只有 `INBOX`。为了验证 APPEND/服务器 Sent，先创建 Sent：
  ```python
  import imaplib
  m = imaplib.IMAP4('127.0.0.1', 3143)
  m.login('alice@example.com', 'secret')
  m.create('Sent')
  m.logout()
  ```
- 造新邮件用 Python `smtplib` 发到 3025；可以用 `Message-ID` 精确断言。发完等服务端收到或直接刷新。
- `greenmail-standalone-1.6.15.jar` 不在仓库里，可从 Maven Central 获取；自动化测试直接用 `com.icegreen:greenmail:1.6.15` 依赖，不需要这个 jar。

#### 安装、调试和数据检查

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.mailssenger/.activity.WelcomeActivity
adb logcat -d -t 300 | grep -E 'FATAL EXCEPTION|AndroidRuntime'
adb exec-out screencap -p > /tmp/shot.png

# 调试包才能用 run-as（debuggable）
adb shell run-as com.mailssenger cat shared_prefs/mailssenger_settings.xml
adb exec-out run-as com.mailssenger cat databases/mailssenger-v2.db > /tmp/app.sqlite
python3 - <<'PY'
import sqlite3
con = sqlite3.connect('/tmp/app.sqlite')
print(con.execute('select id,folder,uid,server_saved,subject from mails').fetchall())
PY
```

- `adb install -r` 保留数据但会杀掉应用进程；如果正在等后台 Worker 到点，不要在即将触发前安装/启动应用。
- 非导出的 Activity（如 `SettingsActivity`）不能从 shell 用 `am start -n` 直接启动（会 `Permission Denial ... not exported`）；用导出的 WelcomeActivity 进入，或用 UI 导航。通知的 PendingIntent 从应用内部启动是正常的。
- 验证数据库迁移：先在旧版本创建带数据的 app，再 `adb install -r` 新版本启动，确认旧行仍在、新列可读写；本机 v1→v2 模拟器验证过（`uid_validity`/`server_saved`/`reply_to` 和辅助表）。
- 用 DB/SharedPreferences 证据要能对应到业务结论，例如：退出登录后 `mails=0/contacts=0/tombstones=0`，且 `shared_prefs/mailssenger_account.xml` 为空 map；账号 prefs 的 `password_enc` 是 `Base64(IV):Base64(ciphertext)` 而非明文。

#### UI 自动化注意点（本机 uiautomator 模式）

本机验证没有 Espresso/UI Automator 测试依赖，而是在 `/tmp` 写了 Python 小工具反复调用 `uiautomator dump`、解析 `bounds`、按 id/text/content-desc 点击。这个模式在旧项目上最省事，但有几个坑：

- **先确认前台 Activity**：`adb shell dumpsys activity activities | grep -m1 mResumedActivity`。刚点按钮后有时 dump 仍是旧页面；等 1–2 秒或重新 dump。
- **等登录页/字段真正出现再输入**；焦点未稳时 `adb shell input text` 会丢第一个字符。输入后 dump 校验字段文本，必要时用清除按钮重填。
- **空格输入**：`adb shell input text` 要把空格写成 `%s`；输入中文用 input 命令不可靠，最好只能验证英文（本次中文截图是系统语言切换，不是用 adb 输入中文），或改用 ADBKeyboard/剪贴板。
- **`keyevent 4` 一次只隐藏键盘；键盘已隐藏时再按就返回上一页甚至关闭 Activity**。判断方式：
  ```bash
  adb shell dumpsys input_method | grep -m1 mInputShown
  ```
  只有 `mInputShown=true` 时才按 4；否则用界面上的 Up/返回按钮或 `adb shell am start` 切页。我们在配置登录高级选项时多按了一次 4，直接把应用退到桌面，浪费了一轮。
- **弹窗按钮文案会大写**：AppCompat AlertDialog 的 `Delete`/`Save` 在手机屏幕是 `DELETE`/`SAVE`，不要按小写文本找。`uiautomator` 里 image/guarded 节点很多，按 id/text/desc 都比坐标稳；坐标只在弹窗/自绘控件用。
- **IME 自己的权限弹窗会冒出来**：切到中文后，Google 拼音在联系人搜索框第一次输入时弹出了“允许访问通讯录”。它不属于应用，但会抢前台；遇到点击无效先看 `mResumedActivity` 和 dump，把 IME 权限拒绝掉再继续。不要把这个弹窗误判成应用的 bug。
- Spinner/PopupMenu：选择项在 dump 中常是 `CheckedTextView`/`TextView`，文字可能被截断；需要时用 uiautomator dump 看完整节点文本，选完校验 `text1` 是否变为目标值。
- `uiautomator dump` 对 WebView/某些 Surface 不完整；我们的应用是原生 View，所以够用。App 如果含 WebView/地图/视频，需要额外的截图/像素验证。
- 通知 shade：`adb shell cmd statusbar expand-notifications`，dump 出 `You have N new mail` 后按文本点击；验证完 `cmd statusbar collapse`。通知深链验证时要检查目标 Activity 和对应邮件标题/发件人，不是只看“能打开”。

#### 中文界面切换（无 root 的 API 27 user build）

```bash
adb shell am start -a android.settings.LOCALE_SETTINGS
```

然后在 UI 中：`Add a language` → 搜索 `Chinese` → `简体中文` → `中国`，回到 Language preferences 长按/拖拽 `dragHandle` 把简体中文拖到第一位。也可以用我们的截图流程：系统界面变中文后，重新启动应用，分别截主界面、聊天、详情、回复、设置、联系人和搜索结果。验证完建议记住 AVD 语言状态，否则下一次截图/测试会被中文界面吓到。

#### 后台同步、通知和时间测试

- WorkManager 任务：
  ```bash
  adb shell dumpsys jobscheduler | grep -A18 -i 'JOB.*mailssenger'
  ```
  看 `Run time: earliest=...`（不是只看 `Minimum latency`，那个不是“剩余时间”）。任务约束 `TIMING_DELAY CONNECTIVITY`。
- 周期任务首次运行前有 15 分钟延迟（我们设的）；用 `adb shell cmd jobscheduler run -f <pkg> <jobId>` 如果在 earliest 之前会被 WorkManager 拒绝并重新排期（日志会写 “before schedule”），不要以为任务坏了。
- 想验证“后台同步并通知”，把 app 放后台，在计划时间之前发新邮件，等 Worker 到点；不要在这期间打开 MainActivity。Mailssenger 的 MainActivity 有“5 分钟未同步就自动同步”的逻辑，一打开就可能先把新邮件吃掉，导致 Worker 没有可通知的新未读。
- 验证日志：
  ```bash
  adb logcat -d -t 300 | grep -E 'WM-WorkerWrapper|SyncWorker|Starting work'
  adb shell dumpsys notification --noredact | grep -n -A15 'pkg=com.mailssenger.*id=1001'
  ```
- Android 13+ 的通知权限在 API 27 AVD 上不会出现；代码必须有 `POST_NOTIFICATIONS` 请求、拒绝回调、旧偏好开关回退。我们在 2.0.0 只做了代码路径和编译验证，没有 API 33 设备实测；如果你有 API 33/35 模拟器/真机，应先补这一项再宣称完整验证。
- 新邮件通知的 PendingIntent 里带目标邮件 id，点击后先走 Main、再打开 MailContent；验证时用 `dumpsys activity activities` + 详情页标题/发件人双重确认（Mailssenger 的深链测试就是这样确认的）。

### 2.7 文档、提交和收尾

建议的文档集合（Mailssenger 都有）：

- `README.md`：产品是什么、怎么构建、怎么安装、权限/凭据提示、截图、已知限制。
- `docs/LEGACY_ANALYSIS.md`：旧版第一性原理、旧实现证据、死依赖、最终范围差异。
- `docs/ARCHITECTURE.md`：当前分层、数据模型、同步、并发、后台任务、设计取舍。
- `docs/VERIFICATION.md`：构建/测试命令与真实结果、端到端步骤、截图、**未验证清单**。
- `docs/SECURITY.md`：威胁模型、凭据/缓存、权限/组件、旧凭据处置、报告渠道。
- `docs/ROADMAP.md`：有意延后的功能、下一步优先级。
- `CHANGELOG.md`、`docs/screenshots/`、`docs/LEGACY_README.md`（旧 README 原样保留）。

提交习惯：一条提交只做一类事情，提交前跑对应构建/测试；提交说明写清范围和验证。Mailssenger 的提交序列可参考：

- `235a0ee build: migrate ... Gradle + AndroidX`
- `4656e1f docs: add first-principles analysis ...`
- `74c7466 feat: rebuild ... email chat client`
- `99bb47e feat: harden sync, save Sent copies, and localize the UI`
- `1bb9d86 test: cover mail engine, SQLite schema and repository flows`
- `7637e83 docs: add README, architecture, security, verification and screenshots`
- （此后）`docs: add legacy Android revival playbook`

收尾清单：

- `git status` 干净；`.gitignore` 覆盖 `local.properties`、build 产物、keystore、截图临时目录、`.gradle`。
- 不提交 APK/AAB/签名密钥/keystore 密码；文档里不写真实邮箱、密码、API key。测试截图中只出现 `@example.com`。
- 停掉自己启动的模拟器/测试服务器（后台 Job 需要显式结束），避免占用端口和机器。
- 没有用户明确要求时不要 push；本次验证的 6 个提交都在本地 `master`（origin/master 未更新）。如果工作区正在旧 commit/WIP 上，先确认怎么处理再切回 `master` 或把工作放到独立 worktree。
- 旧 chain 上的 stash 若含真实凭据，要告诉用户并建议轮换；不要主动 apply。

---

## 3. 本机踩坑速查表

| 症状 | 根因 | 处理 |
| --- | --- | --- |
| `Unsupported class file major version` / AGP 要求 JDK 17 | 默认 `java` 是 Java 8 | 每次 `export JAVA_HOME=.../corretto-17.0.13/Contents/Home`，验证 `java -version` 是 17 |
| Gradle 找不到 Android SDK | 缺 `local.properties` | 写 `sdk.dir=/Users/Han/Library/Android/sdk`；不要提交它 |
| `res/res/...` 找不到资源 | 整目录 `git mv` 后嵌套 | 移资源后检查路径层级；用 `git mv` 可追溯 |
| AAPT2 报 9-patch / PNG 错误 | 旧 `.9.png` 实际不是合法 9-patch；扩展名大写 | 损坏的 9-patch 改普通 `.png`；大写 `.9.PNG` 改小写；确认 XML 引用的是新名字 |
| `values-v14` 样式覆盖导致主题变了 | 同名 style 在 qualified dir 是**整体替换**，不含 base 中的 AppCompat 属性 | 去重/合并主题，比较截图后决定保留哪套视觉；Mailssenger 最终使用 `ab_solid_mailssenger` 珊瑚色 |
| `META-INF/NOTICE.md`/LICENSE 冲突 | JavaMail/activation 多个 jar 带相同文件 | `packagingOptions { resources.excludes += ... }` |
| `kotlin-stdlib-jdk7` 与 jdk8 重复 | 依赖树版本不一致 | 加 Kotlin BOM 或显式统一版本 |
| `WorkManager is not initialized properly`（Robolectric） | 自定义 Application 在 `onCreate()` 调 `WorkManager.getInstance()`，Robolectric 不运行 Startup Provider | 单测用普通 `Application`；Repository 直接 new + 注入 AccountStore；要测 Worker 用 work-testing 先初始化 |
| Robolectric 测试无法保存加密账号 | Robolectric 环境没有可用 `AndroidKeyStore` | 不在 JVM 测试里测 Keystore；用模拟器 `run-as` 检查 prefs 密文，业务测试注入假 AccountStore |
| Robolectric 首次测试等很久 | 下载 instrumented Android SDK jar | 本机首次约 4m48s；不要误杀构建；后续 ~10s |
| 同步后未读邮件全变已读 | JavaMail IMAP 读取正文会设置 `\Seen` | `mail.imap.peek=true`（及 imaps 对应属性）；用测试断言未读保持 |
| 自定义 Message-ID 丢失 / Sent 去重不工作 | `MimeMessage.saveChanges()` 覆盖了之前设置的 Message-ID | 在 `saveChanges()` 之后设置 Message-ID；Sent 搜索不命中时回退扫描最新头部 |
| GreenMail 没有 Sent，APPEND 总失败 | 测试服务器默认仅 INBOX | 测试/演示前创建 `Sent`；同时保留“无 Sent 时本地标记”的测试路径 |
| 本地删除的邮件又出现在 Sent | 服务器已自动保存同 Message-ID 副本，本地 UID 为 -1 | 删除前尽可能按 Message-ID 清服务器副本；写 tombstone；同步时跳过墓碑 id；退出会清墓碑，这是已知边界 |
| WorkManager 周期任务总是不触发 | 每次进程启动用 `UPDATE` 重设 initial delay | 使用 `ExistingPeriodicWorkPolicy.KEEP`；只在配置变化/重登时替换 |
| `cmd jobscheduler run -f` 没执行 Worker | 还没到 earliest（WorkManager 拒绝提前运行并重排） | 看 `Run time: earliest`，等到点；不要在验证前反复安装/打开 app |
| 通知权限拒绝后开关还是 ON | 没处理 `onRequestPermissionsResult` | 回调里把偏好和开关设回 false，弹说明并可跳系统通知设置 |
| 点通知只回主界面 | PendingIntent 没带邮件/线程目标 | Intent extra 带最新未读邮件 id；MainActivity 在 onCreate/onResume/onNewIntent 消费并打开详情 |
| UI 自动化点不到 / 少第一个字符 | 页面没加载完、焦点没稳住、动画/弹窗抢前台 | 先查 `mResumedActivity`，等字段出现再输入，输入后 dump 校验；截图辅助复核 |
| 输入后意外退出应用 | 键盘已关闭时多按了 BACK（keyevent 4） | 用 `dumpsys input_method` 看 `mInputShown`；或用界面 Up 按钮 |
| 弹窗按钮找不到 | AppCompat AlertDialog 按钮显示大写 | 找 `DELETE`/`SAVE`/`REMOVE` 等大写文本或按按钮 id |
| 从 shell 启动 Settings 报 Permission Denial | Activity 未导出（正确行为） | 从 WelcomeActivity 正常导航；不要为了测试改成导出 |
| grep 到 `android.support.FILE_PROVIDER_PATHS` 以为漏改 AndroidX | AndroidX FileProvider 仍使用这个历史 meta-data 名称 | 保留原字符串；不要机械地把所有 `android.support` 替换成 `androidx` |
| targetSdk 35 在 Android 15 上状态栏/ActionBar 重叠 | 强制 edge-to-edge，旧布局未处理 insets | 临时用 v35 theme opt-out（继承 base theme）；长期改为消费 WindowInsets；在 API 35 验证 |
| 切中文后 adb 输入没生效/命令失败 | user build，无 root；`settings put system_locales` 不立即生效 | 用系统 Settings → Languages UI；不要依赖 setprop 或 adb root |
| 输入中文时弹出输入法权限对话框 | Google 拼音启动引导；不是应用弹窗 | 看前台 Activity，拒绝输入法通讯录权限后继续；不要改应用逻辑 |
| 后台通知测试没通知 | MainActivity 前台自动同步已先取走新邮件 | 先把 app 放后台，计划时间前发邮件，等待 Worker；再看通知记录 |
| 截图里多出别的通知/旧 UI | 没折叠通知栏/没等页面刷新 | 每次 `cmd statusbar collapse`、检查 `mResumedActivity`、重新截图 |
| AVD 报 `unknown skin name nexus_5x` | `skin.path` 指向不存在的旧 SDK 路径 | 备份 `config.ini`，移除 `skin.path`，设 `skin.name=1080x1920` |
| 真机 adb input 被拦截 | MIUI 限制 | 参考 MusicPlayer 的 debug-only 广播驱动；或模拟器/手工验证 |
| 依赖下载卡住 | 全局 Gradle 代理配置（历史问题） | 检查 `~/.gradle/gradle.properties` 的代理行与备份；不要先改项目仓库 |
| 清理资源后运行崩溃/主题变样 | 按名字删掉了被主题/动态引用的资源；主题 qualified dir 覆盖 | 用引用图追踪，只删可达性为零的文件；重新构建 + 截图回归 |
| 旧代码里的密码进入新仓库 | 复制了旧 WIP/README/历史，或删文件但没处理历史 | 轮换/吊销；清理工作树和 git 历史；新测试只用本地测试账号 |

---

## 4. 可直接复制的最小操作清单

### 4.1 环境与构建

```bash
export JAVA_HOME=/Users/Han/Library/Java/JavaVirtualMachines/corretto-17.0.13/Contents/Home
export ANDROID_HOME=/Users/Han/Library/Android/sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"

cd /path/to/project
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties

JAVA_HOME="$JAVA_HOME" ./gradlew :app:assembleDebug --console=plain
JAVA_HOME="$JAVA_HOME" ./gradlew :app:testDebugUnitTest --console=plain
JAVA_HOME="$JAVA_HOME" ./gradlew :app:lintDebug --console=plain
```

### 4.2 模拟器

```bash
$ANDROID_HOME/emulator/emulator -avd Nexus_5X_API_27 \
  -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect &
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.mailssenger/.activity.WelcomeActivity
adb shell svc power stayon true
adb shell settings put system screen_off_timeout 3600000

# 截图/日志/数据
adb exec-out screencap -p > /tmp/shot.png
adb logcat -d -t 300 | grep -E 'FATAL EXCEPTION|AndroidRuntime|WM-WorkerWrapper|SyncWorker'
adb shell dumpsys activity activities | grep -m1 mResumedActivity
adb shell dumpsys notification --noredact | grep -A15 'pkg=com.mailssenger'
```

### 4.3 本地 GreenMail（邮件类项目）

```bash
cd /tmp
java -Dgreenmail.setup.test.smtp -Dgreenmail.setup.test.imap \
  -Dgreenmail.hostname=0.0.0.0 \
  -Dgreenmail.users=alice:secret@example.com \
  -Dgreenmail.users.login=email \
  -jar greenmail-standalone-1.6.15.jar
```

模拟器登录：`alice@example.com` / `secret`，IMAP `10.0.2.2:3143` None，SMTP `10.0.2.2:3025` None。测试 Sent 前先 `m.create('Sent')`。

### 4.4 提交前检查

```bash
git status --short
git diff --check
grep -RInE 'com\.umeng|com\.baidu|com\.lidroid\.xutils|android\.support\.v[47]' app/src app/build.gradle || true
# 注意：AndroidX FileProvider 的 meta-data 名称仍是 android.support.FILE_PROVIDER_PATHS，不是漏改
grep -RInE 'password|secret|api[_-]?key|token' app/src docs README.md | head -50
# 人工确认没有真实凭据；凭据旧值只能出现在“安全说明”里且不能复制值
```

---

## 5. 以 Mailssenger 为例的“邮件域正确性”检查（其他项目可跳过）

如果你的项目不是邮件客户端，这段当作“领域逻辑要先写下来再实现”的例子：

| 点 | 做法 | 验证 |
| --- | --- | --- |
| IMAP 读取不改变未读 | 设置 `peek=true` | 同步后 GreenMail `\Seen` 仍为 false；打开详情才置已读 |
| UIDVALIDITY | 每次同步记录文件夹 epoch；操作前校验 | 集成测试传错 epoch 抛 stale 且 flag 不变；模拟器 DB 有 `folder_states`/`uid_validity` |
| Sent 保存 | SMTP 后按 Message-ID 查 Sent，无则 APPEND；失败不算发送失败但本地标记 | GreenMail 创建 Sent 后发送，Sent 恰有 1 封；复用已有副本的测试断言仍为 1 封 |
| 防止删除复活 | 无 UID 删除写 tombstone；清理服务器副本 | 删除后 APPEND 同 Message-ID 再同步，本地不再出现 |
| Bcc 隐私 | SMTP envelope 保留 Bcc，消息头剥离 | 收件人与 Bcc 收件人处都无 Bcc 头 |
| 回复/转发 | Reply-To 优先；转发 To 为空；回复带 `In-Reply-To`/`References` | 集成测试 + 模拟器预填 UI |
| MIME 解析 | 带文件名的文本、`message/rfc822` 附件都应是文件；CSS/HTML 不执行；链接确认 | 9 个解析测试 + 手工检查 |
| 后台同步 | WorkManager KEEP + generation 防退出回写 | 模拟器两次 Worker 成功、通知和深链实际触发 |
| 中文 | 系统语言切换 + `values-zh-rCN`；时间格式用系统 skeleton | 英文/中文各 7–9 张截图 |

如果这些点在其他项目里没有对应物，仍然保留同类问题：**状态机、唯一键、删除、并发、权限、隐私、可撤销性**。先把正确性写进架构/测试，再美化 UI。

---

## 6. 不要照搬 Mailssenger 的地方

- 它选择 **Java + XML**、不用 Compose/Kotlin；这是因为旧代码就是 Java/XML，不是因为技术更先进。其他项目如原本是 Kotlin/Java，就沿用原有栈。
- 它选择**单账号**、不做 OAuth、不做草稿/文件夹/推送；这是本次范围决定，不是通用最佳实践。新项目若必须要 OAuth/多账号，应在基线阶段就纳入设计，不要最后假装“已完成”。
- 它保留**珊瑚色 ActionBar**（生成器素材 `ab_solid_mailssenger`）、旧头像和 9-patch；这是原产品身份。别的项目应先找到自己的“身份资产”，不是照抄配色。
- 它使用**本地 GreenMail** 和 `10.0.2.2` 的明文 `None` 连接，仅用于本地测试；真实服务必须 SSL/TLS/STARTTLS 并校验证书与主机名。
- 它的旧代码/历史包含真实凭据；本手册不提供任何旧密码、key 或 token，不要把旧 stash 当作代码来源。
- 它的 AVD 名称、端口、账号、截图路径都是本机/本项目约定；换项目前换成自己的包名、数据库名、端口和测试账号。

---

## 7. 相关文档

- [README.md](../README.md)：当前产品、构建、运行、限制
- [docs/LEGACY_ANALYSIS.md](LEGACY_ANALYSIS.md)：旧版第一性原理与最终 DoD 对照
- [docs/ARCHITECTURE.md](ARCHITECTURE.md)：数据模型、同步、并发和取舍
- [docs/VERIFICATION.md](VERIFICATION.md)：真实构建/测试/模拟器证据与未验证项
- [docs/SECURITY.md](SECURITY.md)：凭据、权限、缓存与历史泄漏处理
- [docs/ROADMAP.md](ROADMAP.md)：延后项和下一步
- [MusicPlayer-master agent.md](/Users/Han/Hanx/Code/AIResearch/MusicPlayer-master/agent.md)：本机环境、真机调试限制（环境参考，不是架构模板）
