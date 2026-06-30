# VideoDown

本地运行的 Java 网页版视频下载与转换工具。

## 环境要求

- Windows
- JDK 8+
- Maven 3.x
- yt-dlp
- ffmpeg
- Deno，优先作为 yt-dlp 的 JavaScript runtime
- Node.js，Deno 不可用时作为 yt-dlp 的 JavaScript runtime 兜底

当前默认配置：

- 默认 H2 服务地址: `http://127.0.0.1:18081`
- MySQL profile 服务地址: `http://127.0.0.1:18080`
- 默认下载目录: `downloads`
- yt-dlp: `E:\WorkSoft\yt-dlp\yt-dlp.exe`
- ffmpeg: `E:\WorkSoft\yt-dlp\ffmpeg.exe`
- ffprobe: `E:\WorkSoft\yt-dlp\ffprobe.exe`
- Deno: `E:\WorkSoft\yt-dlp\deno.exe`
- Node runtime 兜底: `E:\WorkSoft\nvm\nodejs\node.exe`

如工具路径变化，修改 `src/main/resources/application.yml` 和 `src/main/resources/application-mysql.yml` 中的 `app.yt-dlp-command`、`app.ffmpeg-command`、`app.ffprobe-command`、`app.deno-command`、`app.js-runtime`。

## 依赖安装与统一管理

推荐把项目依赖统一放到 `E:\WorkSoft\yt-dlp`，便于开源使用者复制、备份和排查问题。`start.bat` 会自动把该目录加入当前进程 PATH，并尝试把 PATH 或旧目录中的 `yt-dlp.exe`、`ffmpeg.exe`、`ffprobe.exe`、`deno.exe` 复制到该目录。

推荐使用 winget 安装基础依赖：

```powershell
winget install -e --id yt-dlp.yt-dlp
winget install -e --id Gyan.FFmpeg
winget install -e --id DenoLand.Deno
```

如果 winget 安装后文件不在 `E:\WorkSoft\yt-dlp`，可以手动复制：

```powershell
New-Item -ItemType Directory -Force E:\WorkSoft\yt-dlp
where yt-dlp
where ffmpeg
where ffprobe
where deno
Copy-Item "<上面 where 输出的 yt-dlp.exe 路径>" E:\WorkSoft\yt-dlp\yt-dlp.exe -Force
Copy-Item "<上面 where 输出的 ffmpeg.exe 路径>" E:\WorkSoft\yt-dlp\ffmpeg.exe -Force
Copy-Item "<上面 where 输出的 ffprobe.exe 路径>" E:\WorkSoft\yt-dlp\ffprobe.exe -Force
Copy-Item "<上面 where 输出的 deno.exe 路径>" E:\WorkSoft\yt-dlp\deno.exe -Force
```

Deno 也可以按官方 PowerShell 方式安装：

```powershell
irm https://deno.land/install.ps1 | iex
```

安装后仍建议把 `deno.exe` 复制到 `E:\WorkSoft\yt-dlp\deno.exe`。如果没有 Deno，系统会自动回退到 `E:\WorkSoft\nvm\nodejs\node.exe`。设置页的“一键更新依赖”会尝试更新 `yt-dlp`、`ffmpeg` 和 `Deno`，并把 PATH 中的新版本同步回集中目录。

## 构建

```powershell
cd /d <VideoDown 项目目录>
mvn clean package
```

## 启动

```powershell
cd /d <VideoDown 项目目录>
java -jar target\videodown-0.1.0.jar
```

也可以双击 `start.bat`。

## 功能

- 粘贴链接并解析视频信息
- 自动识别平台并创建平台文件夹
- 默认下载最高画质
- 支持选择分辨率
- 调用 ffmpeg 合并音频和视频
- 实时进度条、速度、ETA
- 下载队列、取消、失败重试
- 本地视频转换：支持添加单个文件或文件夹批量转换
- 转换结果默认写入 `downloads\converted`
- 本地目录浏览器
- H2 本地数据库保存设置和历史
- 成功视频库：下载完成后记录 URL、平台、标题、上传者、分辨率、文件路径、文件大小、完成时间

## 功能约定与需求变更记录

这些约定是用户已经确认过的产品行为。以后修改下载、列表、详情卡片或封面逻辑时，必须先对照本节，避免把历史需求改回未实现状态。

- 上传者信息必须尽量保存主页链接；右侧任务详情中有上传者 URL 时显示为可点击外链，缺失 URL 时才显示纯文本。
- 下载详情右侧不使用浏览器内置视频播放器；视频任务只展示封面或占位图，并通过“系统播放器”按钮调用本机默认播放器打开本地视频文件。
- 下载任务封面只从 `保存目录\平台\cover` 文件夹读取；`cover` 中没有对应封面时，不展示封面，也不根据视频文件路径推导同目录 `.jpg`。
- 封面默认下载到平台 `cover` 文件夹；“为视频创建独立文件夹，并额外放入一份封面”只控制视频是否保存到独立文件夹，以及是否额外复制一份封面到该文件夹。
- 播放列表开关语义固定为：勾选“只下载当前视频，不自动下载播放列表”时只下载当前视频；不勾选时允许展开并下载播放列表中的视频。
- 播放列表展开下载时默认沿用“最高画质”；只有用户手动选择具体清晰度时，展开出的单视频任务才使用该清晰度。
- 下载任务列表按创建/入队时间正序展示，批量下载时最早加入队列、最先开始的任务显示在最上方。
- 取消或删除运行中的下载任务时，后端必须先终止 yt-dlp 进程并清理该任务已产生的本地临时文件；独立视频文件夹会整体删除，普通平台目录下只删除当前任务输出名相关的 `.part` 等临时文件。
- 任务列表的“全部”筛选必须返回所有状态的任务；进行中、完成、失败标签只做分组过滤。
- 每次需求更改、功能语义调整或修复历史需求回归后，都要同步更新本节。

## 数据库

默认使用内置 H2，数据库文件位于 `data\videodown.mv.db`。

项目也提供 MySQL 5.6 profile。使用前先在 MySQL 中创建数据库：

```sql
CREATE DATABASE videodown DEFAULT CHARACTER SET utf8 COLLATE utf8_general_ci;
```

然后按你的 MySQL 账号修改 `src/main/resources/application-mysql.yml`：

```yaml
spring:
  datasource:
    url: jdbc:mysql://127.0.0.1:3306/videodown?useUnicode=true&characterEncoding=utf8&useSSL=false
    username: root
    password:
```

使用 MySQL 启动：

```powershell
java -jar target\videodown-0.1.0.jar --spring.profiles.active=mysql
```

如果 `mysql.exe` 没有加入 PATH，可以使用当前机器上的完整路径：

```powershell
& "C:\Program Files\MySQL\MySQL Server 5.6\bin\mysql.exe" -uroot -p < sql\mysql-init.sql
```

也可以双击 `start-mysql.bat` 使用 MySQL profile 启动。启动前必须先把 `application-mysql.yml` 中的账号密码改成你的 MySQL 配置。
