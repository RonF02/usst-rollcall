# 虚拟组网（Tailscale）配置教程

服务端默认只监听 Tailscale 地址（`100.x.x.x`），不直接暴露公网。手机和服务端只要加入同一个 Tailscale 账号下的虚拟局域网，就能互相访问，链路由 Tailscale 加密。

## 为什么需要虚拟组网

- 服务端通常跑在家里的电脑、树莓派或 VPS 上，没有公网 IP
- 手机和服务器不在同一个 Wi-Fi 时，无法通过局域网 IP 直接连接
- Tailscale 让两台设备像在同一局域网里一样通信，且不需要端口映射或公网暴露

## 第一步：注册 Tailscale 账号

1. 打开 <https://tailscale.com>，用 GitHub、Google 或邮箱注册
2. 手机和服务端需要登录**同一个账号**（免费个人版足够）

## 第二步：服务端安装并登录 Tailscale

### Linux（树莓派 / VPS）

```bash
curl -fsSL https://tailscale.com/install.sh | sh
sudo tailscale up
sudo tailscale ip -4
```

`tailscale ip -4` 输出的地址就是手机的连接目标，例如 `100.87.67.76`。

### Windows

1. 从 <https://tailscale.com/download/windows> 下载并安装
2. 打开右下角托盘图标，登录同一个账号
3. 连接成功后，在命令行执行 `tailscale ip -4`，或在托盘菜单里查看本机 IP
4. 懒人版 exe 启动时会自动检测 Tailscale IP 并打印在窗口里

## 第三步：手机安装并打开 Tailscale

1. iOS：App Store 搜索 Tailscale；Android：Google Play 或官网 APK
2. 打开 App，登录同一个账号
3. 打开顶部开关，显示 Connected（已连接）

## 第四步：在管理端填写地址

打开 APK，在登录页填写：

- 服务器 IP：服务端的 Tailscale IP，例如 `100.87.67.76`
- 端口：`8787`
- 管理员密码：服务端首次启动时打印的密码

## 第五步：验证连接

手机浏览器访问 `http://<服务器Tailscale IP>:8787/api/health`，返回 `{"status":"ok"}` 即表示网络通畅。

## 常见问题

### 手机提示连接超时 / 登录失败

- 确认手机和服务端登录的是同一个 Tailscale 账号
- 确认手机 Tailscale 处于 Connected 状态
- 服务端检查：`tailscale status` 应显示在线设备；`ss -ltn | grep 8787` 应看到监听地址是 `100.x.x.x`
- 服务端防火墙：只允许 Tailscale 接口访问即可，例如 `sudo ufw allow in on tailscale0 to any port 8787 proto tcp`

### 服务端没装 Tailscale，想在同一 Wi-Fi 下使用

- Windows：exe 未检测到 Tailscale 时会监听 `0.0.0.0`，并在窗口打印局域网 IP，手机填这个 IP 即可
- Linux：`USST_ROLLCALL_HOST=0.0.0.0 ./run`，然后填服务器的局域网 IP
- 不建议把 `8787` 端口直接映射到公网

### Tailscale IP 会变吗

同一账号下的设备 IP 通常是固定的；如更换账号或重新注册设备，以 `tailscale ip -4` 或 exe 窗口打印的地址为准。
