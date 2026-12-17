from __future__ import annotations

import argparse
import os
import secrets
import shutil
import socket
import subprocess
import sys
from pathlib import Path

import uvicorn

from usst_rollcall.config import default_config_dir, default_config_path, write_config_data
from usst_rollcall.server.app import create_app
from usst_rollcall.server.auth import AuthStore
from usst_rollcall.server.runtime import ServerRuntime

PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"


def _tailscale_ips() -> list[str]:
    exe = shutil.which("tailscale")
    if not exe:
        for candidate in (
            r"C:\Program Files\Tailscale\tailscale.exe",
            r"C:\Program Files (x86)\Tailscale\tailscale.exe",
        ):
            if os.path.exists(candidate):
                exe = candidate
                break
    if not exe:
        return []
    try:
        result = subprocess.run(
            [exe, "ip", "-4"],
            capture_output=True,
            text=True,
            timeout=3,
            check=False,
        )
    except Exception:
        return []
    ips: list[str] = []
    for line in result.stdout.splitlines():
        value = line.strip()
        if value and "." in value and value not in ips:
            ips.append(value)
    return ips


def _lan_ipv4_addresses() -> list[str]:
    ips: list[str] = []

    def add(value: str) -> None:
        if value and not value.startswith("127.") and value not in ips:
            ips.append(value)

    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.settimeout(1.0)
        sock.connect(("8.8.8.8", 80))
        add(sock.getsockname()[0])
        sock.close()
    except Exception:
        pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            add(str(info[4][0]))
    except Exception:
        pass
    return ips


def _generate_password(length: int = 18) -> str:
    return "".join(secrets.choice(PASSWORD_ALPHABET) for _ in range(length))


def _ensure_config() -> tuple[Path, Path]:
    config_dir = default_config_dir()
    config_dir.mkdir(parents=True, exist_ok=True)
    (config_dir / "sessions").mkdir(parents=True, exist_ok=True)
    config_path = default_config_path()
    if not config_path.exists():
        write_config_data(
            config_path,
            {
                "watch": {
                    "interval_seconds": 60.0,
                    "alert_cooldown_seconds": 1800.0,
                    "active_start": "07:30",
                    "active_end": "20:30",
                    "timezone": "Asia/Shanghai",
                },
                "accounts": [],
                "state_file": "state.sqlite3",
            },
        )
        try:
            os.chmod(config_path, 0o600)
        except OSError:
            pass
    return config_dir, config_path


def _pause_on_error(message: str) -> None:
    print(f"\n错误：{message}", flush=True)
    try:
        input("按回车键退出...")
    except EOFError:
        pass


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description="USST Rollcall Server (Windows 一键版)")
    parser.add_argument("--host", default=None, help="监听地址（默认自动检测 Tailscale IP，否则 0.0.0.0）")
    parser.add_argument("--port", type=int, default=None, help="监听端口（默认 8787）")
    parser.add_argument("--reset-password", action="store_true", help="重新生成并打印管理员密码")
    args = parser.parse_args(argv)

    try:
        if os.name == "nt":
            try:
                import ctypes

                ctypes.windll.kernel32.SetConsoleTitleW("USST 签到服务端")
            except Exception:
                pass

        config_dir, config_path = _ensure_config()
        auth_store = AuthStore(config_dir / "server-auth.json")

        new_password: str | None = None
        if args.reset_password or not auth_store.exists():
            new_password = _generate_password()
            auth_store.set_password(new_password)

        tailscale_ips = _tailscale_ips()
        lan_ips = _lan_ipv4_addresses()
        if args.host:
            host = args.host
        elif os.environ.get("USST_ROLLCALL_HOST"):
            host = os.environ["USST_ROLLCALL_HOST"]
        elif tailscale_ips:
            host = tailscale_ips[0]
        else:
            host = "0.0.0.0"
        port = args.port or int(os.environ.get("USST_ROLLCALL_PORT", "8787"))

        runtime = ServerRuntime(config_path)
        runtime.ensure_permissions()
        app = create_app(runtime, auth_store)
        runtime.start()

        print("============================================================", flush=True)
        print("USST 签到服务端（Windows 版）已启动", flush=True)
        if host == "0.0.0.0":
            shown = lan_ips or ["127.0.0.1"]
            for ip in shown:
                print(f"手机填写服务器 IP：{ip}    端口：{port}", flush=True)
        else:
            print(f"手机填写服务器 IP：{host}    端口：{port}", flush=True)
        print(f"本机地址：http://127.0.0.1:{port}", flush=True)
        print(f"配置文件：{config_path}", flush=True)
        if new_password:
            print(f"管理员密码（请立即保存）：{new_password}", flush=True)
        else:
            print(
                "管理员密码：沿用已有口令（如忘记，可加参数 --reset-password 重新生成）",
                flush=True,
            )
        print("保持本窗口打开；关闭窗口即停止服务。", flush=True)
        print("============================================================", flush=True)

        try:
            uvicorn.run(app, host=host, port=port, log_level="info")
        finally:
            runtime.stop()
    except KeyboardInterrupt:
        pass
    except Exception as exc:
        _pause_on_error(str(exc))
        sys.exit(1)


if __name__ == "__main__":
    main()
