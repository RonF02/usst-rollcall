# 单管理员口令登录与 HttpOnly 会话 Cookie

服务端只服务一个**管理员**。**管理员口令**由服务器端命令 `usst-rollcall-server set-password` 设置，服务端仅保存 scrypt 哈希（`server-auth.json`，权限 600）；管理端提交口令后，服务端签发随机会话令牌并通过 `HttpOnly` + `SameSite=Strict` Cookie 下发，带有效期。除登录接口外所有 API 都校验会话。

考虑过单一静态 Bearer Token，但它需要长期保存且对称泄露风险更高；口令 + 服务端哈希 + HttpOnly Cookie 更符合“凭据不落客户端可读存储”的偏好。
