# AGENTS.md

本文件是给 Codex/协作代理使用的项目说明。修改本项目代码前先阅读这里；每次完成值得记录的代码更新后，也要把新的约定、坑点或架构变化补充到本文末尾的“维护记录”。

## 回复与协作习惯

- 除非用户明确要求翻译或使用其他语言，回复尽量使用中文；技术名词、类名、命令和 API 名称可保留英文。
- 先读现有代码再改动，保持当前架构和代码风格，不做无关重构。
- 当前项目面向 Windows 本地运行，命令示例优先使用 PowerShell/Windows 路径。
- 工作区可能存在用户未提交改动；不要回滚或格式化无关文件。
- **禁止在项目中随意创建新的 `.md` 文件**（如 CHANGELOG.md、CONTRIBUTING.md、TODO.md 等）。项目的所有协作文档、约定、维护记录统一写在 `AGENTS.md` 中；面向用户的功能说明统一写在 `README.md` 中；开发踩坑记录统一写在 `memory.md` 中。除非用户明确要求创建新文档，否则一律复用这三个已有文件。
- **每次开发或修改代码前，必须先读取 `memory.md`，了解历史踩坑记录，避免重复犯错。**
- 修改代码后，如果产生了新的约定、限制、运行方式、数据库字段、重要设计取舍或已知坑点，顺手更新本文件的"维护记录"；如果涉及用户可见功能或需求语义，必须同步更新 `README.md` 的"功能约定与需求变更记录"。

## 项目概览

VideoDown 是一个本地运行的 Java 网页版视频下载与转换工具：

- 后端：Spring Boot 2.7.x，Java 8，Maven 构建。
- 前端：`src/main/resources/static` 下的原生 HTML/CSS/JavaScript，无前端构建链。
- 数据库：默认 H2 文件库 `data/videodown.mv.db`，另有 MySQL 5.6 profile。
- 外部工具：通过进程调用 `yt-dlp`、`ffmpeg`、`ffprobe`，并配置 Node runtime 给 yt-dlp 解析部分页面。
- 默认服务：`http://127.0.0.1:18080`。

主要能力：

- 粘贴视频链接并用 yt-dlp 解析视频信息、平台、标题、清晰度、字幕等。
- 创建下载任务，按平台目录保存，支持队列、暂停/继续（断点续传）、重试、删除、批量删除。
- 通过 SSE 推送下载和转换任务进度。
- 下载完成后记录视频库信息。
- 本地视频转换，支持选择文件/文件夹、批量队列、缩略图和输出到 `downloads/converted`。
- 本地目录浏览、打开文件位置和媒体预览。

## 目录结构

- `pom.xml`：Spring Boot/Maven 配置，Java 版本为 1.8。
- `src/main/java/com/videodown/VideoDownApplication.java`：应用入口。
- `src/main/java/com/videodown/controller`：REST API 控制器与统一异常处理。
- `src/main/java/com/videodown/service`：核心业务逻辑、任务调度、外部命令调用、文件系统操作。
- `src/main/java/com/videodown/repo/AppRepository.java`：JdbcTemplate 数据访问、建表、轻量迁移和 row mapper。
- `src/main/java/com/videodown/model`：普通 Java Bean/DTO，使用 getter/setter，不使用 Lombok。
- `src/main/resources/static/index.html`：单页静态 UI。
- `src/main/resources/static/app.js`：前端状态、事件绑定、API 调用、渲染逻辑。
- `src/main/resources/static/styles.css`：完整 UI 样式和响应式布局。
- `src/main/resources/application.yml`：默认 H2 配置和外部命令路径。
- `src/main/resources/application-mysql.yml`：MySQL profile 配置。
- `sql/mysql-init.sql`：MySQL 初始化脚本。
- `start.bat`、`start-mysql.bat`：Windows 启动脚本。
- `downloads/`、`data/`、`target/`、`*.log`：本地运行产物，通常不要纳入代码改动。

## 后端架构约定

- Controller 尽量保持薄层，只做 HTTP 映射、参数接收和调用 service。
- Service 承担业务编排，包括校验、队列、并发控制、进程生命周期、日志、SSE 推送和文件系统操作。
- Repository 集中处理 SQL、建表、轻量 schema 迁移、数据映射和设置持久化。
- Model 类保持简单 POJO，字段私有，显式 getter/setter。
- 使用构造器注入依赖；配置值使用 `@Value`。
- 异常主要抛 `IllegalArgumentException`，由 `ApiExceptionHandler` 转成 JSON 错误响应。
- 下载任务状态主要包括 `queued`、`running`、`paused`、`completed`、`failed`、`canceled`；转换任务沿用同一套状态语义。`paused` 状态表示用户主动暂停，保留 `.part` 进度文件，支持断点续传恢复。
- SSE 使用 `SseEmitter`，事件名为 `task`，任务完成/失败/取消后前端会关闭订阅并刷新列表。

## 数据库与迁移约定

- 当前项目没有 Flyway/Liquibase，schema 在 `AppRepository.init()` 中通过 `CREATE TABLE IF NOT EXISTS` 和 `ensureColumn()` 维护。
- 新增持久化字段时，需要同步：
  - 建表 SQL。
  - `ensureColumn()` 轻量迁移。
  - insert/update SQL。
  - RowMapper。
  - 对应 model getter/setter。
  - 前端展示或请求 payload。
- 默认设置写入 `settings` 表，缺省值由 `insertSettingIfMissing()` 维护。
- H2 与 MySQL 都要考虑，SQL 尽量使用两者兼容的简单写法。

## 外部命令约定

- `yt-dlp`、`ffmpeg`、`ffprobe` 都通过 `ProcessBuilder` 调用，不走 shell 字符串拼接。
- 命令参数使用 `List<String>` 构建，避免手写转义问题。
- 读取外部命令输出时使用 UTF-8。
- 运行中的进程必须放入 `processes` map，暂停、取消、失败和应用关闭时要清理/销毁。`stopProcess()` 使用 `destroyForcibly()` 确保进程被彻底终止，并从 `processes` map 中移除。
- 长时间探测命令需要设置超时，避免 UI 卡在等待状态。
- 输出日志会保存在任务字段里，并限制长度到约 40000 字符。
- 外部工具默认路径集中在 `E:/WorkSoft/yt-dlp/` 目录，`application.yml` 中配置绝对路径。
- yt-dlp 的 `--js-runtimes` 参数由 `SystemService.resolveJsRuntimeArg()` 统一管理：Deno 优先，Node.js 兜底。不要在其他地方硬编码 runtime 参数。
- `start.bat` 启动时会自动将工具目录加入 PATH，并从系统 PATH 迁移缺失的二进制文件到集中目录。
- `SystemService.syncToolBinary()` 在依赖更新成功后自动同步最新二进制到集中目录，确保工具版本一致。

## 前端约定

- 前端是原生单页应用，不引入构建工具时不要新增 npm 依赖。
- 全局状态集中在 `state` 对象；API 调用统一走 `api()`。
- UI 渲染主要通过 `innerHTML` 拼接模板，插入用户/外部数据前必须使用 `escapeHtml()` 或 `escapeAttr()`。
- 新增按钮、弹窗、列表项时，事件绑定放在对应 render 或 `bindEvents()` 附近，保持现有结构。
- 下载和转换进度通过 EventSource 订阅后更新内存状态并重新渲染。
- CSS 使用全局变量、普通 class、响应式 media query；保持轻量的蓝白工作台风格。
- 修改中文 UI 文案时注意文件编码，避免把现有中文保存成乱码。

## 代码风格

- Java 保持 Java 8 兼容：不要使用 `var`、record、switch expression、Stream.toList() 等较新语法。
- 集合实例化沿用显式泛型写法，如 `new ArrayList<String>()`。
- 命名直接表达业务含义，如 `DownloadService`、`ConversionTask`、`selectedResolution`。
- 私有 helper 放在同一类内，优先小函数拆分复杂流程。
- 注释保持克制，只解释不明显的兼容、迁移、安全或外部工具行为。
- 保持 Windows 路径兼容，同时尽量使用 `File`/`Path` API 处理路径。
- 删除本地文件前必须校验路径和任务状态，避免误删目录或运行中的任务产物。

## 常用命令

```powershell
# 构建
mvn clean package

# 运行默认 H2 配置
java -jar target\videodown-0.1.0.jar

# 运行 MySQL profile
java -jar target\videodown-0.1.0.jar --spring.profiles.active=mysql

# 也可以使用启动脚本
.\start.bat
.\start-mysql.bat
```

## 验证建议

- 只改文档时无需构建；说明最终没有运行构建即可。
- 改 Java 后至少运行 `mvn test` 或 `mvn clean package`。当前项目未看到独立测试目录时，`mvn clean package` 是主要回归检查。
- 改下载/解析逻辑时，手动验证一次：
  - `/api/system/status` 能识别 yt-dlp/ffmpeg。
  - 单链接解析。
  - 创建下载任务。
  - SSE 进度更新。
  - 取消/重试/删除路径。
- 改转换逻辑时，手动验证文件选择、队列启动、进度、输出路径和删除转换文件。
- 改前端 UI 时，打开 `http://127.0.0.1:18080` 做桌面和窄屏检查，确认按钮、弹窗、列表、详情栏没有文字溢出或遮挡。

## 已知注意事项

- `application.yml` 中 `app.js-runtime` 配置了 Node.js 回退路径（`E:/WorkSoft/nvm/nodejs/node.exe`）。JS runtime 策略为 Deno 优先、Node.js 兜底，由 `SystemService` 在启动时自动检测并缓存。工具路径集中在 `E:/WorkSoft/yt-dlp/` 目录。
- 默认数据库和下载目录是本地状态，不要把 `data/`、`downloads/`、`target/` 或日志文件作为功能改动提交。
- 部分命令输出、日志或 UI 文案含中文，编辑时必须保持 UTF-8；如果发现乱码，先确认实际文件编码和显示环境，不要顺手大范围改文案。
- MySQL profile 中可能包含本机账号密码示例，避免在说明、提交或日志中扩大暴露。

## 维护记录

- 2026-06-25：新增本文件，记录当前 Spring Boot + 原生静态前端 + H2/MySQL + yt-dlp/ffmpeg 的项目结构、代码风格和后续维护规则。
- 2026-06-26：依赖更新命令输出改为优先 UTF-8、失败回退系统编码，并过滤 winget 进度噪声；播放列表、封面下载改为单次下载任务参数并持久化，封面勾选时与视频同目录保存；设置页并发数改为按设备推荐并受 `app.max-concurrency-limit` 控制的下拉选项。
- 2026-06-26：显式配置 Maven compiler 使用 UTF-8，并新增 `.editorconfig` 固定源码编码，避免 Windows/IDEA 环境按系统编码编译中文字符串导致运行日志或 API 文案乱码。
- 2026-06-26：新增 `download_tasks.no_playlist` 轻量迁移会把旧任务空值补为 TRUE，避免重试旧任务时误按播放列表下载。
- 2026-06-26：下载接口改为返回任务列表；未勾选“只下载当前视频”时会先用 yt-dlp flat playlist 展开为多个单视频任务。封面现在始终写入平台目录的 `cover` 子目录并作为预览来源，勾选独立文件夹选项时视频会保存到按标题命名的子目录，同时复制一份封面到该目录；输出文件名会在标题后追加三位后缀以避免同名覆盖。
- 2026-06-29：转换模块下拉按钮组 UI 优化（圆角统一、弹出动画、点击外部关闭）；下载命令显式添加 `--no-overwrites` 参数；一键更新依赖增加 GitHub 限流时通过 winget 降级更新 yt-dlp 的策略，ffmpeg 已是最新版时不再报错。
- 2026-06-29：JS runtime 升级为 Deno 优先、Node.js 兜底策略。`SystemService` 启动时检测 Deno 环境并缓存结果，`resolveJsRuntimeArg()` 返回 `--js-runtimes` 参数值（有 Deno 时传 `deno`，否则回退 `node:<path>`）。外部工具路径统一到 `E:/WorkSoft/yt-dlp/` 目录（yt-dlp.exe、ffmpeg.exe、ffprobe.exe），`application.yml` 和 `application-mysql.yml` 已同步更新。`start.bat` 新增工具目录 PATH 注入和 Deno 环境检测/自动安装逻辑（通过 winget）。`SystemStatus` 新增 `deno` 和 `jsRuntime` 字段用于状态接口返回当前运行时信息。
- 2026-06-29：`start.bat` 新增工具二进制文件自动迁移逻辑：启动时检测 `E:/WorkSoft/yt-dlp/` 目录是否存在（不存在则自动创建），缺少 yt-dlp.exe/ffmpeg.exe/ffprobe.exe 时自动从系统 PATH 中定位并复制到集中目录。`SystemService.syncToolBinary()` 在依赖更新成功后自动将最新版二进制文件同步到集中管理目录（通过 `where` 命令查找 PATH 中不在集中目录的实例并复制），确保 yt-dlp `-U` 自更新或 winget 更新后工具路径始终集中管理。
- 2026-06-29：在"回复与协作习惯"中新增约束：禁止在项目中随意创建新的 `.md` 文件，所有协作文档统一写在 `AGENTS.md`，面向用户的功能说明统一写在 `README.md`，除非用户明确要求否则一律复用这两个已有文件。
- 2026-06-29：修复大量下载队列下的交互卡顿：前端只为 running 任务建立 SSE，queued 任务靠列表轮询刷新；批量选择只操作当前分页可见任务，分页大小扩展到 20/50/100/200/500 且后端上限为 500；queued/running 任务删除会先取消再删除，queued 任务可立即取消/删除，应用重启不再自动恢复旧 queued 任务而是标记为 canceled。粘贴链接弹窗解析完成后保留链接文本域，开始下载、取消、删除、一键更新依赖按钮增加 loading 状态。Deno 统一改为 `E:/WorkSoft/yt-dlp/deno.exe` 优先，启动和一键更新会尝试从旧目录或 PATH 迁移/同步，缺失时回退 `E:/WorkSoft/nvm/nodejs/node.exe`；yt-dlp/ffmpeg 的 winget upgrade 若发现未安装包，会继续尝试 winget install 后再同步到集中目录。
- 2026-06-30：下载任务分页列表改为按 `created_at ASC` 正序展示，批量任务中最早入队/最先开始的任务显示在最上方。取消或删除 running 任务时，后端会等待 yt-dlp 进程退出后清理任务产物：独立视频文件夹在平台目录内整体删除，普通平台目录只删除当前输出名相关的文件、`.part` 和 `.ytdl` 临时文件。解析出具体 formats 后，前端清晰度下拉仍保留 `best` 作为默认项，确保播放列表展开下载默认使用最高画质。
- 2026-07-01：分辨率前缀 `resolutionPrefix` 和清晰度标签 `formatLabel` 重构为基于像素面积（width × height）分类，解决竖屏视频（如 1080×1920）被错误标为 "2K" 的问题。面积阈值取标准横屏分辨率面积的一半，横屏竖屏均可正确归类。`FormatOption` 新增 `width` 字段；`VideoProbeService` 解析时提取 width 并传入 FormatOption；`DownloadService` 新增 `detectedWidths` 缓存，yt-dlp 命令增加 `--print after_move:WIDTH:%(width)s` 输出，下载完成后同时读取宽高进行分类。
- 2026-07-22：修复后台进程未释放导致队列阻塞的问题：`stopProcess()` 改为直接 `destroyForcibly()` 并从 `processes` map 移除；`delete()` 增加对 `processes.containsKey(id)` 的检查，确保进程一定被终止。将“取消”功能重构为“暂停/继续”：新增 `paused` 状态，暂停时杀死进程但保留 `.part` 进度文件，继续时重新调度利用 yt-dlp 默认断点续传能力。后端新增 `pause()`/`resume()` 方法，前端按钮从“取消”改为“暂停”和“继续”。`AppRepository` 的 `in_progress` 状态分组和启动迁移均已同步支持 `paused`。引入 `memory.md` 作为踩坑记录文件，并将其加入 `.md` 文件白名单和强制阅读规则。
