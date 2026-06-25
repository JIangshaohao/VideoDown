# VideoDown

本地运行的 Java 网页版视频下载与转换工具。

## 环境要求

- Windows
- JDK 8+
- Maven 3.x
- yt-dlp
- ffmpeg
- Node.js，用于 yt-dlp 解析部分 YouTube 页面

当前默认配置：

- 服务地址: `http://127.0.0.1:18080`
- 默认下载目录: `downloads`
- yt-dlp: 从系统 PATH 调用
- ffmpeg: 从系统 PATH 调用
- Node runtime: `E:\WorkSoft\nvm\nodejs\node.exe`

如 Node 路径变化，修改 `src/main/resources/application.yml` 中的 `app.js-runtime`。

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
