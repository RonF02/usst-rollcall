# 懒人版三步上手教程

面向不想敲命令、不想改配置的用户。服务端解压即用，手机端装 APK 后点几下即可。

## 第一步：在服务端解压并运行，获取管理员密码

### Windows

1. 下载 `usst-rollcall-server-v0.2.3-windows.zip` 并解压
2. 双击 `usst-rollcall-server.exe`
3. 黑色窗口里会显示管理员密码，**请立即保存**；保持窗口打开，关闭窗口即停止服务
4. 如果 exe 无法启动（如被杀毒软件拦截），双击同目录的 `run.bat` 作为备选（需要本机已安装 Python 3.12+）

### Linux（树莓派 / VPS）

```bash
tar -xzf usst-rollcall-server-v0.2.3-linux.tar.gz
cd usst-rollcall-server-v0.2.3-linux
./run
```

`run` 会自动创建虚拟环境、离线安装依赖、初始化配置、生成并打印管理员密码，并写入并启动 systemd 用户服务 `usst-rollcall.service`。

常用命令：

```bash
systemctl --user status usst-rollcall.service      # 查看状态
journalctl --user -u usst-rollcall.service -n 50   # 查看日志
```

## 第二步：手机端安装 APK，填写 IP 和端口，填写管理员密码进入系统

1. 手机和服务端先加入同一个 [Tailscale 虚拟网络](./TAILSCALE.md)（同一 Wi-Fi 下可跳过，改用服务端打印的局域网 IP）
2. 安装 `usst-rollcall-manager-v0.2.3.apk`
3. 打开 App，填写：
   - 服务器 IP / 地址：服务端窗口或 `tailscale ip -4` 显示的地址
   - 端口：`8787`
   - 管理员密码：第一步保存的密码
4. 点击“登录”；按需勾选“记住口令”和“自动登录”

## 第三步：点击加号，新建用户，记得保存，保存以后完成

1. 登录后进入账号卡片列表
2. 点击右下角“＋”
3. 填写学生账号的名称（可选）、学号和密码
4. 按需开启自动签到 / 雷达签到
5. 点击“创建”，完成后返回列表即可看到该账号

## 之后可以做什么

- 点账号卡片可查看实时签到状态、最近签到记录
- 在详情页可修改账号信息、立即登录、立即签到、删除账号
- 详情页中签到相关的开关（启用账号、自动签到、数字签到、雷达签到）和雷达签到位置的地图选点在选好后会自动保存，无需再点“保存”；只有名称、学号、新密码需要点“保存”
- 雷达签到位置可在详情页用内置地图选点，按课程分别设置
- 账号列表与详情页前台每 5 秒自动刷新，也支持下拉刷新

## 常见问题

- **连不上服务端**：先确认手机 Tailscale 已连接、双方账号一致，再检查服务端 IP 和端口是否填对；详见 [TAILSCALE.md](./TAILSCALE.md)
- **忘记管理员密码**：Windows 可运行 `usst-rollcall-server.exe --reset-password`；Linux 删除 `~/.config/usst-rollcall/server-auth.json` 后重新执行 `./run`
- **首页显示“当前无签到”**：仅在 `07:30-20:30` 活跃时间段自动轮询，其他时间属正常现象
- **地图白屏**：地图瓦片来自高德，需要手机能访问互联网
