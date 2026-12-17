# 服务端成为唯一常驻运行时

原先由 systemd 运行 `usst-rollcall watch --all --sign` 负责定时检查与自动签到。现在新增的服务端（`usst_rollcall.server`）内置调度器，接管所有**学生账号**的轮询、自动登录、自动签到和通知；systemd 只启动服务端，不再单独运行 `watch`。这样手机上的手动操作和后台轮询在同一进程内串行执行，避免两个进程同时写 `config.yaml`、`state.sqlite3` 和 `sessions/*.json`。

管理端只访问服务端 HTTP API，不运行任何 SSH 或 CLI 命令。
