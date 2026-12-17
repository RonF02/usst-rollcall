from __future__ import annotations

import sys
from pathlib import Path
from typing import Annotated

import typer
import uvicorn

from ..config import default_config_dir, default_config_path
from .app import create_app
from .auth import AuthStore
from .runtime import ServerRuntime

cli = typer.Typer(help="USST Rollcall server layer.")


def _auth_store() -> AuthStore:
    return AuthStore(default_config_dir() / "server-auth.json")


@cli.command("set-password")
def set_password(
    stdin: Annotated[bool, typer.Option("--stdin", help="从标准输入读取一行口令。")] = False,
) -> None:
    if stdin:
        password = sys.stdin.readline().rstrip("\r\n")
    else:
        password = typer.prompt("设置管理员口令", hide_input=True, confirmation_prompt=True)
    store = _auth_store()
    try:
        store.set_password(password)
    except ValueError as exc:
        typer.echo(str(exc), err=True)
        raise typer.Exit(1) from exc
    typer.echo(f"管理员口令已保存：{store.path}")


@cli.command("serve")
def serve(
    host: Annotated[str, typer.Option(help="监听地址。")] = "100.87.67.76",
    port: Annotated[int, typer.Option(help="监听端口。")] = 8787,
    config_path: Annotated[Path | None, typer.Option("--config", "-c", help="配置文件路径。")] = None,
) -> None:
    resolved_config = config_path or default_config_path()
    runtime = ServerRuntime(resolved_config)
    runtime.ensure_permissions()
    app = create_app(runtime, _auth_store())
    runtime.start()
    try:
        uvicorn.run(app, host=host, port=port, log_level="info")
    finally:
        runtime.stop()


def main() -> None:
    cli()


if __name__ == "__main__":
    main()
