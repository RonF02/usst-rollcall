# usst-rollcall

> 上海理工大学一网畅学课程签到提醒、自动签到与服务端 + Android 管理端

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](./LICENSE)
[![Python](https://img.shields.io/badge/Python-%3E%3D3.12-blue.svg)](https://www.python.org/)
[![Android](https://img.shields.io/badge/Android-8.0%2B-green.svg)](#android-管理端)
[![Based on](https://img.shields.io/badge/based%20on-Nitmi%2Fusst--rollcall-lightgrey.svg)](https://github.com/Nitmi/usst-rollcall)

## 来源与声明

本项目基于 [Nitmi/usst-rollcall](https://github.com/Nitmi/usst-rollcall)（commit `93a4c3e`）修改而来。

- 原项目作者：**Nitmi**，采用 **MIT License**，原始版权声明见 [LICENSE](./LICENSE)（`Copyright (c) 2026 Nitmi`）。
- 本仓库在保留原项目全部功能与 MIT 协议的基础上，新增了服务端层、Android 管理端、按课程配置雷达签到位置以及管理端内置地图选点等功能。
- 本仓库由 **RonF02** 维护，同样以 **MIT License** 开源；修改部分与原项目一样不提供任何担保。
- 原项目地址：<https://github.com/Nitmi/usst-rollcall>

## 功能特性

### 签到引擎（原项目功能）

- 定时检查课程签到，发现新签到时通过 Bark、Gotify、邮件或控制台推送通知
- 支持多账号，每个账号可单独配置登录、自动签到和通知方式
- 自动登录并在会话失效（401）时自动重新登录
- 自动提交数字签到；自动提交雷达签到（可配置经纬度）
- 默认仅在 `07:30-20:30` 活跃时间段检查，默认间隔 60 秒
- 使用 SQLite 记录签到事件与签到结果，不依赖校园网即可在公网运行
- 二维码签到暂不支持自动提交

### 服务端层（新增）

- 新增 `usst_rollcall.server` 与独立命令 `usst-rollcall-server`
- 服务端是唯一常驻运行时：定时轮询、自动登录、自动签到、通知和手动操作统一由它完成
- 单管理员模式：口令使用 `scrypt` 加盐哈希保存在 `server-auth.json`，不下发、不落客户端
- 登录成功后签发随机会话令牌，通过 `HttpOnly` + `SameSite=Strict` Cookie 下发
- 提供账号增删改查、立即登录、立即签到、签到记录查询等 HTTP API
- API 响应永不返回学生账号密码、会话令牌或通知密钥
- 建议只监听 Tailscale 地址，不直接暴露公网

### Android 管理端（新增）

- 原生 Kotlin + Jetpack Compose（Material 3）应用，源码位于 [`android/`](./android)
- 登录页支持“记住口令”和“自动登录”两个独立选项：
  - 只勾选“记住口令”：下次打开回到登录页并回填口令，不自动登录
  - 两者都勾选：下次打开直接进入用户列表
- 账号卡片列表：展示学号、启用/登录状态、自动签到开关、最近检查时间、当前有无签到及签到结果，前台每 5 秒自动刷新并支持下拉刷新
- 账号详情页分为“基本信息”和“签到配置”两部分：基本信息可编辑名称、学号、密码（只写不回显）；“保存”“立即登录”“立即签到”三个按钮位于两分区之间，只作用于基本信息；“签到配置”中的启用账号、自动签到、数字签到、雷达签到开关，以及默认位置/按课程位置的地图选点，在选择完成后自动保存，无需再点“保存”；支持下拉刷新和删除账号
- 内置地图选点：随 APK 打包 Leaflet 与地图页面，使用高德瓦片，拖动或点击大头针取点，并在内部完成 GCJ-02 与 WGS-84 转换
- 支持按课程分别配置雷达签到模拟位置（按 `course_id` 关联），未单独配置的课程回退到默认位置
- 支持系统返回键逐级返回：地图选点 → 账号详情 → 账号列表 → 桌面
- 手机端不执行任何 SSH 或 CLI 命令，所有操作仅通过服务端 HTTP API 间接完成

## 项目结构

```text
.
├── src/usst_rollcall/
│   ├── cli.py            # 原 CLI 入口
│   ├── client.py         # 一网畅学 API 客户端
│   ├── config.py         # 配置模型与读写
│   ├── login.py          # 自动登录
│   ├── models.py         # 数据模型
│   ├── notify.py         # 通知通道
│   ├── session.py        # 会话缓存
│   ├── signer.py         # 数字/雷达签到（含按课程雷达位置解析）
│   ├── state.py          # SQLite 状态存储
│   ├── watcher.py        # 轮询与监控逻辑
│   └── server/           # 新增服务端层
│       ├── app.py        # HTTP API（FastAPI）
│       ├── auth.py       # 管理员口令哈希与会话
│       ├── runtime.py    # 唯一常驻运行时：调度、账号 CRUD、手动操作
│       └── cli.py        # usst-rollcall-server 命令
├── android/              # 新增 Android 管理端（Kotlin + Compose）
│   └── app/src/main/
│       ├── assets/map.html
│       └── java/com/usst/rollcall/manager/
├── docs/adr/             # 架构决策记录
├── GLOSSARY.md           # 领域术语表
├── examples/config.yaml  # 配置示例
└── pyproject.toml
```

## 快速开始

### 环境要求

- Python `>= 3.12`（推荐使用 `uv` 或 `pip` 安装依赖）
- 构建 Android 管理端需要 JDK 17+、Android SDK（compileSdk 34、minSdk 26），项目自带 Gradle Wrapper（8.7）

### 1. 安装与基础配置

```bash
git clone https://github.com/RonF02/usst-rollcall.git
cd usst-rollcall

# 推荐使用 uv；也可以用 python -m venv 后 pip install -e .
uv venv
uv pip install -e .
```

写入学生账号密码：

```bash
usst-rollcall set-account
# 或手动编辑配置文件：usst-rollcall where
```

测试登录与查询：

```bash
usst-rollcall login
usst-rollcall login-status
usst-rollcall poll-once
```

常用命令：

| 命令 | 说明 |
| --- | --- |
| `usst-rollcall where` | 查看配置文件位置 |
| `usst-rollcall accounts` | 查看账号列表 |
| `usst-rollcall login` | 使用配置的账号密码重新登录并刷新 session |
| `usst-rollcall login-status` | 查看登录配置与缓存会话状态 |
| `usst-rollcall poll-once` | 立即检查一次签到 |
| `usst-rollcall poll-once --sign` | 检查一次并自动签到 |
| `usst-rollcall watch --all --sign` | 持续监控所有启用账号并自动签到 |
| `usst-rollcall notify-test` | 测试通知通道 |

### 2. 配置文件

配置文件默认位于：

- Linux / VPS：`~/.config/usst-rollcall/config.yaml`
- Windows：`%LOCALAPPDATA%\usst-rollcall\config.yaml`

也可通过环境变量 `USST_ROLLCALL_CONFIG_DIR` 指定配置目录。配置和会话文件建议权限收紧为 `600`。

示例（节选）：

```yaml
state_file: state.sqlite3
watch:
  interval_seconds: 60
  active_start: "07:30"
  active_end: "20:30"
  timezone: Asia/Shanghai

accounts:
  - id: main
    name: Main
    enabled: true
    session_file: sessions/main.json
    login:
      enabled: true
      username: "2023000001"
      password: "你的密码"
    sign:
      enabled: true
      number_enabled: true
      radar_enabled: true
      # 默认雷达位置（未单独配置的课程使用）
      radar_location:
        latitude: 31.292300
        longitude: 121.556500
        accuracy: 35.0
      # 按课程配置的雷达位置，键为课程的 course_id
      course_radar_locations:
        "152672":
          latitude: 31.292500
          longitude: 121.557500
          accuracy: 35.0
    notify:
      console:
        enabled: true
      # bark / gotify / email 可按需开启
```

### 3. 启动服务端

首次部署先设置管理员口令（至少 8 位，服务端只保存 scrypt 哈希）：

```bash
usst-rollcall-server set-password
```

启动服务端（默认监听 Tailscale 地址 `100.87.67.76:8787`，本机调试可指定 `--host 127.0.0.1`）：

```bash
usst-rollcall-server serve --host 100.87.67.76 --port 8787
```

systemd 用户服务示例（`~/.config/systemd/user/usst-rollcall.service`）：

```ini
[Unit]
Description=USST Rollcall Server

[Service]
Type=simple
WorkingDirectory=/home/ronf02/usst-rollcall
ExecStart=/home/ronf02/usst-rollcall/.venv/bin/usst-rollcall-server serve --host 100.87.67.76 --port 8787
Restart=on-failure
RestartSec=30

[Install]
WantedBy=default.target
```

```bash
systemctl --user daemon-reload
systemctl --user enable --now usst-rollcall.service
```

服务端数据文件（默认位于 `~/.config/usst-rollcall/`）：

| 文件 | 说明 |
| --- | --- |
| `config.yaml` | 学生账号、签到、通知配置（权限 600） |
| `server-auth.json` | 管理员口令 scrypt 哈希（权限 600） |
| `state.sqlite3` | 签到事件与签到结果 |
| `sessions/*.json` | 各学生账号的登录会话缓存 |

主要 API：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/health` | 健康检查 |
| `POST` | `/api/login` | 管理员口令登录，下发会话 Cookie |
| `POST` | `/api/logout` | 退出登录 |
| `GET` | `/api/accounts` | 账号列表与实时状态 |
| `POST` | `/api/accounts` | 新建学生账号 |
| `GET` | `/api/accounts/{id}` | 账号详情与最近签到记录 |
| `PUT` / `PATCH` | `/api/accounts/{id}` | 更新账号、雷达位置等配置 |
| `DELETE` | `/api/accounts/{id}` | 删除学生账号 |
| `POST` | `/api/accounts/{id}/login` | 立即登录该学生账号 |
| `POST` | `/api/accounts/{id}/sign` | 对当前签到任务立即签到 |

### Android 管理端

构建 APK：

```bash
cd android
# 指向本机 Android SDK（如已配置 ANDROID_HOME 可省略）
# echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleDebug
```

产物位于 `android/app/build/outputs/apk/debug/app-debug.apk`。若依赖已在本机 Gradle 缓存中，可加 `--offline` 做离线增量构建。

使用说明：

1. 手机与服务器需处于同一 Tailscale 网络（配置见 [docs/TAILSCALE.md](./docs/TAILSCALE.md)），登录页默认服务器地址为 `http://100.87.67.76:8787`，可手动修改。
2. 使用管理员口令登录；登录时可按需勾选“记住口令”和“自动登录”。
3. 账号列表每 5 秒自动刷新，也可下拉刷新；点击账号卡片进入详情。
4. 详情页的“雷达签到位置”支持“默认位置”和按课程分别通过地图选点；地图瓦片需要手机可访问互联网。

## 使用示例

```bash
# 1. 初始化学员账号并测试登录
usst-rollcall set-account --account main
usst-rollcall login --account main
usst-rollcall poll-once --account main

# 2. 发送测试通知
usst-rollcall notify-test --account main

# 3. 启动服务端（设置管理员口令后）
usst-rollcall-server set-password
usst-rollcall-server serve --host 100.87.67.76 --port 8787
```

```bash
# 服务端 API 调用示例
curl -c cookies.txt -H "Content-Type: application/json" \
  -d '{"password":"你的管理员口令"}' \
  http://100.87.67.76:8787/api/login

curl -b cookies.txt http://100.87.67.76:8787/api/accounts

curl -b cookies.txt -X POST http://100.87.67.76:8787/api/accounts/main/login
```

## 开发与文档

- [docs/TUTORIAL.md](./docs/TUTORIAL.md)：懒人版三步上手教程（Windows 双击 exe / Linux `./run` + 手机端）
- [docs/TAILSCALE.md](./docs/TAILSCALE.md)：虚拟组网（Tailscale）配置教程
- [GLOSSARY.md](./GLOSSARY.md)：领域术语约定（管理员、学生账号、签到任务、课程雷达位置等）
- [docs/adr/](./docs/adr)：架构决策记录（服务端唯一运行时、原生 APK、认证方式、数据兼容与地图选点）
- Android 地图页面使用随 APK 打包的 Leaflet 1.9.4（BSD-2-Clause），瓦片来自高德地图；页面内置 WGS-84 ↔ GCJ-02 转换，保存坐标统一为 WGS-84

## 贡献

欢迎提交 Issue 和 Pull Request：

1. Fork 本仓库并基于 `main` 创建分支
2. 保持改动聚焦，确保原 CLI、服务端和 Android 端相关功能不受影响
3. 在 PR 描述中说明改动内容与验证方式

## 许可证与来源声明

本项目采用 [MIT License](./LICENSE)。

```text
MIT License

Copyright (c) 2026 Nitmi

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

- 原始项目：[Nitmi/usst-rollcall](https://github.com/Nitmi/usst-rollcall)，基于 commit `93a4c3e` 修改
- 原项目作者与版权人：Nitmi
- 本仓库修改与维护：RonF02
- 本仓库保留原项目的 MIT 许可证与版权声明，新增代码同样以 MIT 许可证发布

## 致谢

- 感谢 [Nitmi](https://github.com/Nitmi) 开源的 [usst-rollcall](https://github.com/Nitmi/usst-rollcall)
- 感谢 [Leaflet](https://leafletjs.com/) 提供开源地图库
- 感谢高德地图提供地图瓦片服务

## 联系方式

- 仓库地址：<https://github.com/RonF02/usst-rollcall>
- 原项目作者联系邮箱：`a.oxidizing172@aleeas.com`
- 问题反馈：<https://github.com/RonF02/usst-rollcall/issues>
