# JIANSHAN UDP 视频播放器

基于 UDP 协议控制的安卓视频播放器，支持视频/图片混播、屏保、屏幕信号控制，适用于展厅、广告机、工业显示等场景。

## 功能特性

- **UDP 控制**：通过发送 UDP 数据控制播放，成功/结束/停止均有回传数据
- **视频/图片混播**：支持 mp4/mkv/avi 等视频格式，以及 jpg/png/webp/bmp 图片格式
- **最多 99 路**：媒体文件命名 001-099，放在同一目录下
- **三种播放模式**：
  - `PLAY 编号` — 单次播放，结束后显示屏保
  - `LOOP 编号` — 循环播放
  - `HOLD 编号` — 单次播放，结束后保持最后一帧
- **屏保画面**：停止播放或单次播放结束后，自动显示目录下的 `999.jpg` 作为屏保（无则黑屏）
- **屏幕信号控制**：发送 `1` 亮屏，发送 `2` 息屏（无视频信号）
- **自定义配置**：启动时可设置远端 IP、回传端口、监听端口、视频目录
- **5 秒自动进入**：设置页 5 秒无操作自动进入播放，用户操作暂停计时
- **调试信息开关**：左上角可显示 IP/端口/播放状态（仅调试使用）
- **默认黑屏**：播放页默认纯黑，无播放时不显示任何内容

## 系统要求

- Android 11 (API 30) 及以上
- 设备需与控制端在同一局域网

## 快速开始

### 1. 准备媒体文件

在 U 盘或本地存储创建目录（如 `01`），放入媒体文件：

```
01/
├── 001.mp4      # 第1路视频
├── 002.jpg      # 第2路图片
├── 003.png      # 第3路图片
├── ...
├── 099.mp4      # 第99路
└── 999.jpg      # 屏保图片（可选）
```

### 2. 安装并配置

1. 安装 `UDP视频播放器-v1.0.apk`
2. 打开软件，在设置页配置：
   - 远端 IP 地址：控制端（电脑）的 IP
   - 远端回传端口：控制端接收回传数据的端口（如 9000）
   - 本地监听端口：播放器接收命令的端口（如 8888）
   - 视频根目录：点击"选择"按钮，选择媒体文件所在目录（如 U 盘的 01 文件夹）
3. 点击"确认并启动"，或等待 5 秒自动进入

### 3. 发送 UDP 命令控制播放

使用网络调试助手或脚本，向播放器 IP 的监听端口（如 8888）发送 UDP 数据：

| 命令 | 说明 | 回传数据 |
|------|------|----------|
| `PLAY 001` | 单次播放第1路 | `PLAY_OK 001` / `PLAY_END 001` |
| `LOOP 002` | 循环播放第2路 | `PLAY_OK 002` |
| `HOLD 003` | 播放第3路，结束保持最后一帧 | `PLAY_OK 003` / `PLAY_END 003` |
| `STOP` | 停止播放，显示屏保 | `PLAY_STOP video 001` |
| `PING` | 心跳测试 | `PONG` |
| `1` | 亮屏（有视频信号） | `SIGNAL_ON` |
| `2` | 息屏（无视频信号） | `SIGNAL_OFF` |

## 回传数据说明

所有回传数据发送到"远端 IP:远端回传端口"：

| 回传数据 | 说明 |
|----------|------|
| `PLAY_OK <名称>` | 播放成功（视频开始播放/图片显示成功） |
| `PLAY_END <名称>` | 播放结束（单次模式播完，或留帧模式播完） |
| `PLAY_STOP <类型> <名称>` | 收到 STOP 命令，已停止播放 |
| `PLAY_ERR <名称> <原因>` | 播放失败（文件不存在/解码失败等） |
| `PONG` | 对 PING 的回应 |
| `SIGNAL_ON` | 屏幕信号已开启（亮屏） |
| `SIGNAL_OFF` | 屏幕信号已关闭（息屏） |
| `CMD_UNKNOWN <原始命令>` | 收到无法识别的命令 |

## 项目结构

```
app/src/main/
├── AndroidManifest.xml              # 应用清单
├── java/com/example/udpvideo/
│   ├── SetupActivity.java           # 设置页（IP/端口/目录/倒计时）
│   ├── PlayerActivity.java          # 播放页（视频/图片/屏保/UDP命令）
│   ├── UdpCommandServer.java        # UDP服务线程
│   └── Prefs.java                   # 配置持久化
└── res/
    ├── layout/
    │   ├── activity_setup.xml       # 设置页布局
    │   └── activity_player.xml      # 播放页布局
    └── values/
        └── themes.xml               # 主题样式
```

## 编译

### 环境要求
- JDK 17+
- Android SDK (compileSdk 34, minSdk 30)
- Gradle 8.2+

### 编译命令

```bash
# Windows
gradlew.bat assembleRelease

# Linux/Mac
./gradlew assembleRelease
```

编译产物：`app/build/outputs/apk/release/app-release.apk`

## 技术栈

- **语言**：Java
- **最低 SDK**：Android 11 (API 30)
- **目标 SDK**：Android 14 (API 34)
- **视频播放**：MediaPlayer + SurfaceView
- **图片显示**：ImageView + BitmapFactory
- **网络通信**：DatagramSocket (UDP)
- **存储访问**：Storage Access Framework (SAF)，支持 U 盘等外部存储
- **构建工具**：Gradle 8.2

## 许可证

本项目仅供学习和商业使用。
