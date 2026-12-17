# 沿用现有数据文件并只监听 Tailscale 地址

服务端继续以 `~/.config/usst-rollcall/config.yaml`、`state.sqlite3`、`sessions/*.json` 为唯一数据源，不迁移数据库，保持与原 CLI 的格式兼容；仅把配置与会话文件权限收紧到 600。API 响应永不返回学生账号密码、会话令牌或通知密钥。

服务端只监听 Tailscale 地址 `100.87.67.76:8787`，不做公网暴露；链路加密由 Tailscale 提供，认证仍然强制启用。部署机无法访问 PyPI，新增的 Python 依赖由本机离线下载后上传安装。
