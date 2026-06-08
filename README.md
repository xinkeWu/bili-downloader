# bili-downloader

哔哩哔哩视频下载工具（Spring Boot），支持**扫码登录**、**解析视频分P列表**、**勾选分P下载**、**断点续传**与**网页进度条**（后端控制台也保留进度条输出）。

## 功能特性
- **网页端操作**：输入链接/BV → 解析分P → 勾选需要的分P → 开始下载
- **扫码登录**：网页右上角“扫码登录”，登录态保存到 `cookie.txt`
- **DASH 下载**：拉取音视频 m4s 并使用 ffmpeg 合并为 mp4（`-c copy`，不重编码）
- **断点续传**：下载使用 `Range` 续传，临时文件为 `*.tmp`
- **进度展示**：
  - **前端**：每个分P一条进度条（通过 SSE 推送）
  - **后端**：控制台进度条日志仍保留

## 运行环境
- **Java**：JDK 8+
- **Maven**：3.6+
- **ffmpeg**：需要在系统 PATH 中配置环境变量，可直接执行 `ffmpeg`

## 快速开始
### 1）启动服务
在项目根目录执行：

```bash
mvn -DskipTests spring-boot:run
```

默认端口 `60001`。

### 2）打开网页
浏览器访问：
- `http://localhost:60001/bili/`（`server.servlet.context-path` 为 `/bili`）

### 3）登录（可选但推荐）
- 右上角点击 **“扫码登录”**
- 使用 B 站 App 扫码并确认
- 登录成功后右上角会显示头像/昵称；点击可展开菜单 **“退出”**

登录信息会写入项目运行目录下的 `cookie.txt`。

### 4）解析并下载
- 粘贴 B 站视频链接或 BV 号，点击 **“解析”**
- 勾选需要下载的分P
- 点击 **“开始下载”**

下载完成后会在下载目录生成 mp4 文件。

## 配置说明（`src/main/resources/application.yml`）
- **download.path**：下载输出目录（默认 `D:/data`）
- **页面内修改**：首页右上角 **⚙** 可修改下载目录；保存后写入运行目录下的 `download-path.properties`，优先级高于 `application.yml`，重启后仍生效。
- **threads.num**：下载并发线程数（用于实际下载/合并）
- **threads.series**：外层“视频集任务”线程数（避免父子任务同线程池导致停滞）
- **request.user-agent / request.referer**：请求头伪装
- **video.prefix**：是否给分P文件名加 `P{index}.` 前缀

## 输出文件结构
下载会按“视频标题”创建目录，并在其中生成 mp4：

- `<download.path>/<视频标题>/<分P标题>.mp4`
- 临时资源目录：`<download.path>/<视频标题>/.download-resource/`
  - `*_video.m4s(.tmp)` / `*_audio.m4s(.tmp)`

## 接口一览
### 页面
- `GET /`：静态页面（`src/main/resources/static/index.html`）

### 解析/下载
- `GET /bili/parseSeries?input=...`：解析标题与分P列表（不触发下载）
- `POST /bili/downloadSelected`：下载勾选分P（返回 `taskId`）
- `GET /bili/progress/{taskId}`：SSE 推送进度（`text/event-stream`）
- `GET /bili/downloadSeries?input=...`：下载全集（旧接口，仍保留）

### 设置
- `GET /bili/settings/download-path`：当前下载目录
- `POST /bili/settings/download-path`：保存下载目录（JSON：`{"path":"D:/data"}`）

### 登录
- `GET /bili/auth/me`：当前登录信息（是否登录、昵称、头像）
- `POST /bili/auth/login/start`：获取二维码（返回 `key` + `qrDataUrl`）
- `GET /bili/auth/login/poll?key=...`：轮询登录状态
- `POST /bili/auth/logout`：退出登录（删除 `cookie.txt`）

## 常见问题
### 1）下载一开始快，随后卡住/停滞？
已将“外层任务”和“实际下载任务”拆分到两个线程池（`threads.series` 与 `threads.num`），避免线程池饥饿导致的停滞。若仍慢，通常是网络/风控导致限速，可适当降低并发。

### 2）进度条不动但控制台还在跑？
网页进度依赖 SSE 推送；浏览器网络波动可能短暂断开（会自动重连）。后端控制台日志可作为真实下载状态参考。

### 3）ffmpeg 找不到？
请确认命令行执行 `ffmpeg -version` 正常，并将 ffmpeg 添加到 PATH。

## Windows 安装 ffmpeg（推荐方式）
下面给两种常见方式，任选其一。安装完成后务必执行 `ffmpeg -version` 验证。

### 方式 A：手动下载（通用）
1. 下载 Windows 版 ffmpeg（建议从 [ffmpeg 官网](https://ffmpeg.org/download.html) 进入，选择 Windows builds）。
2. 解压到一个固定目录，例如：
   - `C:\Tools\ffmpeg\`
3. 确认 `bin` 目录存在：
   - `C:\Tools\ffmpeg\bin\ffmpeg.exe`
4. 把 `C:\Tools\ffmpeg\bin` 加到系统 PATH：
   - 开始菜单搜索 **“环境变量”** → 打开 **“编辑系统环境变量”**
   - 点击 **“环境变量(N)…”**
   - 在“系统变量”里找到 `Path` → **编辑**
   - **新建**：`C:\Tools\ffmpeg\bin`
   - 一路确定保存
5. 重新打开一个命令行窗口（很关键），验证：

```powershell
ffmpeg -version
```

### 方式 B：用包管理器（更省事）
#### B1）使用 winget（Windows 10/11 常见）

```powershell
winget install --id Gyan.FFmpeg -e
ffmpeg -version
```

#### B2）使用 Chocolatey（已安装 choco 的情况下）

```powershell
choco install ffmpeg -y
ffmpeg -version
```

#### B3）使用 Scoop（已安装 scoop 的情况下）

```powershell
scoop install ffmpeg
ffmpeg -version
```

### 常见坑
- **装好了但仍提示找不到**：通常是 PATH 没生效；请关闭并重新打开终端，或重启 IDE/系统。
- **多个 ffmpeg 冲突**：用 `where ffmpeg`（Windows）确认实际使用的路径，确保是你期望的那一个。

## 创建安装包

### Windows

**环境要求：** Maven、JDK 26+、WiX Toolset 3.11+

在项目根目录 PowerShell 执行（默认打 **MSI**，推荐分发）：

```powershell
.\build-windows.ps1 -Name BiliDownloader -Version 1.0.0 -JdkHome "C:\Program Files\Java\jdk-26"
```
```powershell
.\build-windows.ps1 -Type exe -Name BiliDownloader -Version 1.0.0 -JdkHome "C:\Program Files\Java\jdk-26"
```

产物在 `dist\` 目录。

**打包时报「无法解锁 BiliDownloader.exe」：**

说明 `%TEMP%\jdk.jpackage*\` 下的 exe 被占用。先关闭正在运行的 BiliDownloader 和本项目的 `mvn`/`java` 进程，再重新执行打包脚本（脚本会自动结束相关进程并重试）。仍失败时可重启电脑，或暂时关闭杀毒软件对 `%TEMP%` 的实时扫描。

**桌面版提示「Port 60001 is already in use」：**

关闭窗口后应用会缩到**系统托盘**继续运行，仍占用后端端口。再次双击会启动第二个进程，若端口被占用就会报错。托盘右键 **Exit** 完全退出，或再次双击时新版本会自动唤起已有窗口。重新打包安装最新版可修复。

**安装后双击闪退：**

1. 查看日志：`%LOCALAPPDATA%\bili-downloader\desktop-crash.log`
2. 或在 PowerShell 从安装目录启动查看报错：
   ```powershell
   & "C:\Program Files\BiliDownloader\BiliDownloader.exe"
   ```
3. 先卸载旧版再装新版 MSI；若仍失败，把上述日志内容发出来排查

| 类型 | 命令 | 说明 |
|------|------|------|
| **msi**（默认） | `.\build-windows.ps1` | 推荐。卸载信息由 Windows Installer 正确缓存，控制面板可正常卸载。 |
| **exe** | `.\build-windows.ps1 -Type exe` | 安装时会把 `main.msi` 解压到 `%TEMP%`；若临时目录被清理，过段时间在控制面板卸载会提示找不到 `main.msi`。分发时请提醒用户保留原始安装包，或改用 MSI。 |
| **app-image** | `.\build-windows.ps1 -Type app-image` | 绿色目录，无需安装/卸载，直接删除文件夹即可。 |

**EXE 卸载失败 / MSI 安装时报错「network resource unavailable」：**

安装 MSI 时若状态显示 `Removing applications`，说明系统检测到**旧版已安装**（通常是之前用 EXE 装的），要先卸旧版才能装新版。EXE 安装时把 `main.msi` 记在 `%TEMP%` 里，临时目录被清理后，卸旧版会失败，新 MSI 也就装不上。

处理步骤（按顺序尝试）：

1. **取消**当前安装对话框
2. 若还留着当初的 **EXE 安装包**，在 PowerShell 执行：
   ```powershell
   & "D:\path\to\BiliDownloader-1.0.0.exe" uninstall
   ```
3. 若 EXE 已丢失：
   - 关闭正在运行的 BiliDownloader
   - 手动删除安装目录（默认 `C:\Program Files\BiliDownloader`）
   - 运行 [微软安装/卸载疑难解答](https://support.microsoft.com/help/17588)，选择卸载残留的 BiliDownloader
4. 清理完成后，**重新双击 MSI** 安装

也可用 PowerShell 确认是否还有残留注册：

```powershell
Get-ItemProperty HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*,
  HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\* -ErrorAction SilentlyContinue |
  Where-Object { $_.DisplayName -like '*Bili*' } |
  Select-Object DisplayName, InstallLocation, UninstallString
```

## 免责声明
本项目仅供学习与个人研究使用，请遵守相关法律法规与平台规则。下载内容的版权归原作者/平台所有。
