from __future__ import annotations

import json
import logging
import os
import re
import threading
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from ..client import TronClassClient, TronClassError
from ..config import (
    AccountConfig,
    AppConfig,
    load_config,
    load_raw_config,
    resolve_data_path,
    write_config_data,
)
from ..login import LoginError
from ..login import login as login_with_form
from ..models import LoginResult, Rollcall, SignResult
from ..notify import Notifier
from ..session import SessionStore
from ..signer import attempt_sign, should_skip_rollcall
from ..state import StateStore
from ..watcher import (
    build_rollcall_message,
    build_sign_message,
    is_within_active_window,
    notify_error_once,
    now_in_timezone,
    parse_clock,
)

logger = logging.getLogger("usst_rollcall.server")


class AccountNotFound(KeyError):
    pass


class AccountExists(ValueError):
    pass


def _now_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def _safe_notify(notifier: Notifier, message: Any) -> None:
    try:
        notifier.send(message)
    except Exception as exc:  # 通知失败不应中断轮询
        logger.warning("notification failed: %s", exc)


class ServerRuntime:
    """Owns polling, auto sign and account configuration for all student accounts."""

    def __init__(self, config_path: Path) -> None:
        self.config_path = Path(config_path).expanduser()
        self._status: dict[str, dict[str, Any]] = {}
        self._status_lock = threading.Lock()
        self._config_lock = threading.RLock()
        self._db_lock = threading.RLock()
        self._stop_event = threading.Event()
        self._thread: threading.Thread | None = None

    # ---------- lifecycle ----------

    def start(self) -> None:
        if self._thread and self._thread.is_alive():
            return
        self._stop_event.clear()
        self._thread = threading.Thread(target=self._run, name="rollcall-scheduler", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._stop_event.set()
        if self._thread:
            self._thread.join(timeout=10)
            self._thread = None

    def ensure_permissions(self) -> None:
        if self.config_path.exists():
            os.chmod(self.config_path, 0o600)
        sessions_dir = self.config_path.parent / "sessions"
        if sessions_dir.is_dir():
            os.chmod(sessions_dir, 0o700)
            for item in sessions_dir.iterdir():
                if item.is_file():
                    os.chmod(item, 0o600)

    def _run(self) -> None:
        while not self._stop_event.is_set():
            try:
                self._tick()
            except Exception as exc:  # 调度线程不能因单次异常退出
                logger.exception("scheduler tick failed: %s", exc)
            try:
                interval = self._load_runtime_config().watch.interval_seconds
            except Exception:
                interval = 60.0
            self._stop_event.wait(max(interval, 1.0))

    def _load_runtime_config(self) -> tuple[AppConfig, Path]:
        return load_config(self.config_path)

    # ---------- scheduling ----------

    def _tick(self) -> None:
        config, _resolved = self._load_runtime_config()
        active = self._is_active(config)
        with self._status_lock:
            for account_id, status in self._status.items():
                status["active_window"] = active
        if not active:
            return
        for account in config.enabled_accounts():
            if self._stop_event.is_set():
                return
            self._poll_account(config, account)

    def _is_active(self, config: AppConfig) -> bool:
        now = now_in_timezone(config.watch.timezone)
        start = parse_clock(config.watch.active_start)
        end = parse_clock(config.watch.active_end)
        return is_within_active_window(now, start, end)

    def _status_for(self, account_id: str) -> dict[str, Any]:
        with self._status_lock:
            status = self._status.setdefault(
                account_id,
                {
                    "last_poll_at": None,
                    "last_error": None,
                    "rollcalls": [],
                    "active_window": False,
                },
            )
            return dict(status)

    def _set_status(self, account_id: str, **updates: Any) -> None:
        with self._status_lock:
            status = self._status.setdefault(
                account_id,
                {
                    "last_poll_at": None,
                    "last_error": None,
                    "rollcalls": [],
                    "active_window": False,
                },
            )
            status.update(updates)

    def _login_force(self, config: AppConfig, account: AccountConfig, session_store: SessionStore) -> LoginResult:
        login_config = account.login.model_copy(update={"enabled": True})
        try:
            return login_with_form(config.http, login_config, session_store)
        except LoginError as exc:
            return LoginResult(success=False, message=str(exc))

    def _ensure_session(self, config: AppConfig, account: AccountConfig, session_store: SessionStore) -> None:
        if not session_store.load().is_empty():
            return
        if not account.login.enabled:
            raise RuntimeError("当前没有可用登录状态，请先配置账号密码")
        result = self._login_force(config, account, session_store)
        if not result.success:
            raise RuntimeError(f"自动登录失败：{result.message}")

    def _fetch_rollcalls(
        self,
        config: AppConfig,
        account: AccountConfig,
        session_store: SessionStore,
        client: TronClassClient,
    ):
        try:
            return client.get_rollcalls()
        except TronClassError as exc:
            if exc.status_code != 401:
                raise
            result = self._login_force(config, account, session_store)
            if not result.success:
                raise TronClassError(f"重新登录失败：{result.message}", status_code=401) from exc
            client.reload_session()
            return client.get_rollcalls()

    def _poll_account(self, config: AppConfig, account: AccountConfig) -> None:
        session_store = SessionStore(resolve_data_path(self.config_path, account.session_file))
        try:
            self._ensure_session(config, account, session_store)
            with TronClassClient(config.http, session_store) as client:
                response = self._fetch_rollcalls(config, account, session_store, client)
                summaries = self._process_rollcalls(config, account, client, response.rollcalls)
            self._set_status(
                account.id,
                last_poll_at=_now_iso(),
                last_error=None,
                rollcalls=summaries,
                active_window=True,
            )
        except Exception as exc:
            self._set_status(account.id, last_poll_at=_now_iso(), last_error=str(exc))
            if isinstance(exc, TronClassError):
                self._notify_error(config, account, exc)

    def _notify_error(self, config: AppConfig, account: AccountConfig, error: TronClassError) -> None:
        try:
            with self._db_lock, StateStore(self._state_path(config)) as store:
                notify_error_once(
                    account.id,
                    account.name,
                    store,
                    Notifier(account.notify),
                    error,
                    config.watch.alert_cooldown_seconds,
                )
        except Exception as exc:
            logger.warning("error notification failed: %s", exc)

    def _state_path(self, config: AppConfig) -> Path:
        return resolve_data_path(self.config_path, config.state_file)

    def _process_rollcalls(
        self,
        config: AppConfig,
        account: AccountConfig,
        client: TronClassClient,
        rollcalls: list[Rollcall],
    ) -> list[dict[str, Any]]:
        notifier = Notifier(account.notify)
        summaries: list[dict[str, Any]] = []
        with self._db_lock, StateStore(self._state_path(config)) as store:
            for rollcall in rollcalls:
                is_new = store.upsert_seen(account.id, rollcall)
                if is_new:
                    _safe_notify(notifier, build_rollcall_message(account.name, rollcall))
                    store.mark_notified(account.id, rollcall.key)
                if account.sign.enabled and not store.has_sign_result(account.id, rollcall.key):
                    try:
                        result = attempt_sign(client, rollcall, account.sign)
                    except TronClassError as error:
                        result = SignResult(
                            attempted=True,
                            success=False,
                            method=rollcall.type_label,
                            message=str(error),
                            rollcall_id=rollcall.key,
                        )
                    store.mark_sign_result(account.id, rollcall.key, result)
                    if account.sign.notify_result:
                        _safe_notify(notifier, build_sign_message(account.name, rollcall, result))
                summaries.append(self._rollcall_summary(store, account.id, rollcall))
        return summaries

    def _rollcall_summary(self, store: StateStore, account_id: str, rollcall: Rollcall) -> dict[str, Any]:
        row = store.conn.execute(
            """
            SELECT sign_status, sign_message, first_seen_at, last_seen_at
            FROM rollcall_events
            WHERE account_id = ? AND rollcall_key = ?
            """,
            (account_id, rollcall.key),
        ).fetchone()
        return {
            "key": rollcall.key,
            "course_id": str(rollcall.course_id) if rollcall.course_id is not None else None,
            "course_title": rollcall.display_title,
            "type": rollcall.type_label,
            "type_label": self._type_label(rollcall),
            "status": rollcall.status or rollcall.rollcall_status,
            "is_expired": bool(rollcall.is_expired),
            "actionable": should_skip_rollcall(rollcall) is None,
            "sign_status": row["sign_status"] if row else None,
            "sign_message": row["sign_message"] if row else None,
            "first_seen_at": row["first_seen_at"] if row else None,
            "last_seen_at": row["last_seen_at"] if row else None,
        }

    @staticmethod
    def _type_label(rollcall: Rollcall) -> str:
        if rollcall.is_radar:
            return "雷达签到"
        if rollcall.is_number:
            return "数字签到"
        return "未知类型"

    @staticmethod
    def _type_label_from_db(value: str | None) -> str:
        mapping = {"number": "数字签到", "radar": "雷达签到", "unknown": "未知类型"}
        if not value:
            return "未知类型"
        return mapping.get(value, value)

    # ---------- manual actions ----------

    def manual_login(self, account_id: str) -> dict[str, Any]:
        config, _resolved = self._load_runtime_config()
        try:
            account = config.get_account(account_id)
        except KeyError as exc:
            raise AccountNotFound(account_id) from exc
        session_store = SessionStore(resolve_data_path(self.config_path, account.session_file))
        result = self._login_force(config, account, session_store)
        if result.success:
            self._set_status(account_id, last_error=None)
        return {
            "success": result.success,
            "message": result.message,
            "profile_id": result.profile_id,
            "profile_name": result.profile_name,
        }

    def manual_sign(self, account_id: str) -> dict[str, Any]:
        config, _resolved = self._load_runtime_config()
        try:
            account = config.get_account(account_id)
        except KeyError as exc:
            raise AccountNotFound(account_id) from exc
        session_store = SessionStore(resolve_data_path(self.config_path, account.session_file))
        self._ensure_session(config, account, session_store)
        with TronClassClient(config.http, session_store) as client:
            response = self._fetch_rollcalls(config, account, session_store, client)
            results: list[dict[str, Any]] = []
            summaries: list[dict[str, Any]] = []
            with self._db_lock, StateStore(self._state_path(config)) as store:
                for rollcall in response.rollcalls:
                    store.upsert_seen(account_id, rollcall)
                    try:
                        result = attempt_sign(client, rollcall, account.sign)
                    except TronClassError as error:
                        result = SignResult(
                            attempted=True,
                            success=False,
                            method=rollcall.type_label,
                            message=str(error),
                            rollcall_id=rollcall.key,
                        )
                    store.mark_sign_result(account_id, rollcall.key, result)
                    results.append(
                        {
                            "key": rollcall.key,
                            "course_title": rollcall.display_title,
                            "type_label": self._type_label(rollcall),
                            "attempted": result.attempted,
                            "success": result.success,
                            "message": result.message,
                        }
                    )
                    summaries.append(self._rollcall_summary(store, account_id, rollcall))
            self._set_status(account_id, last_poll_at=_now_iso(), last_error=None, rollcalls=summaries)
        message = "当前没有签到任务" if not results else None
        return {"results": results, "message": message}

    def recent_events(self, account_id: str, limit: int = 30) -> list[dict[str, Any]]:
        config, _resolved = self._load_runtime_config()
        with self._db_lock, StateStore(self._state_path(config)) as store:
            rows = store.conn.execute(
                """
                SELECT rollcall_key, course_title, type_label, status, first_seen_at, last_seen_at,
                       sign_status, sign_message, raw_json
                FROM rollcall_events
                WHERE account_id = ?
                ORDER BY last_seen_at DESC
                LIMIT ?
                """,
                (account_id, max(1, min(limit, 100))),
            ).fetchall()
        events: list[dict[str, Any]] = []
        for row in rows:
            course_id = None
            try:
                raw = json.loads(row["raw_json"]) if row["raw_json"] else {}
                if isinstance(raw, dict) and raw.get("course_id") is not None:
                    course_id = str(raw["course_id"])
            except (ValueError, TypeError):
                course_id = None
            events.append(
                {
                    "key": row["rollcall_key"],
                    "course_id": course_id,
                    "course_title": row["course_title"],
                    "type_label": self._type_label_from_db(row["type_label"]),
                    "status": row["status"],
                    "first_seen_at": row["first_seen_at"],
                    "last_seen_at": row["last_seen_at"],
                    "sign_status": row["sign_status"],
                    "sign_message": row["sign_message"],
                }
            )
        return events

    # ---------- accounts ----------

    def list_accounts(self) -> list[dict[str, Any]]:
        config, _resolved = self._load_runtime_config()
        return [self._account_summary(config, account) for account in config.accounts]

    def get_account(self, account_id: str) -> dict[str, Any]:
        config, _resolved = self._load_runtime_config()
        try:
            account = config.get_account(account_id)
        except KeyError as exc:
            raise AccountNotFound(account_id) from exc
        summary = self._account_summary(config, account)
        summary["events"] = self.recent_events(account_id)
        return summary

    def _account_summary(self, config: AppConfig, account: AccountConfig) -> dict[str, Any]:
        session_store = SessionStore(resolve_data_path(self.config_path, account.session_file))
        tokens = session_store.load()
        status = self._status_for(account.id)
        location = account.sign.radar_location
        return {
            "id": account.id,
            "name": account.name,
            "username": account.login.username,
            "enabled": account.enabled,
            "login_enabled": account.login.enabled,
            "has_password": bool(account.login.password or account.login.password_env),
            "has_session": not tokens.is_empty(),
            "session_updated_at": tokens.updated_at.isoformat() if tokens.updated_at else None,
            "sign": {
                "enabled": account.sign.enabled,
                "number_enabled": account.sign.number_enabled,
                "radar_enabled": account.sign.radar_enabled,
                "latitude": location.latitude,
                "longitude": location.longitude,
                "accuracy": location.accuracy,
                "radar_locations": {
                    key: {
                        "latitude": loc.latitude,
                        "longitude": loc.longitude,
                        "accuracy": loc.accuracy,
                    }
                    for key, loc in account.sign.course_radar_locations.items()
                },
            },
            "active_window": self._is_active(config),
            "last_poll_at": status.get("last_poll_at"),
            "last_error": status.get("last_error"),
            "rollcalls": status.get("rollcalls", []),
        }

    def _read_raw(self) -> dict[str, Any]:
        raw, _path = load_raw_config(self.config_path)
        if not isinstance(raw, dict):
            raw = {}
        accounts = raw.get("accounts")
        if not isinstance(accounts, list):
            accounts = []
        raw["accounts"] = accounts
        return raw

    def _write_raw(self, raw: dict[str, Any]) -> None:
        with self._config_lock:
            write_config_data(self.config_path, raw)
            os.chmod(self.config_path, 0o600)

    @staticmethod
    def _normalize_account_id(value: str | None, username: str, name: str) -> str:
        base = (value or "").strip() or username.strip() or name.strip()
        slug = re.sub(r"[^A-Za-z0-9_-]+", "-", base).strip("-")
        return slug[:40] or "account"

    def create_account(self, data: dict[str, Any]) -> dict[str, Any]:
        username = str(data.get("username") or "").strip()
        password = str(data.get("password") or "")
        name = str(data.get("name") or "").strip()
        if not username:
            raise ValueError("学号不能为空")
        if not password:
            raise ValueError("密码不能为空")
        with self._config_lock:
            raw = self._read_raw()
            accounts: list[dict[str, Any]] = raw["accounts"]
            existing_ids = {str(a.get("id")) for a in accounts if isinstance(a, dict)}
            account_id = self._normalize_account_id(data.get("id"), username, name)
            if account_id in existing_ids:
                if data.get("id"):
                    raise AccountExists(account_id)
                suffix = 2
                while f"{account_id}-{suffix}" in existing_ids:
                    suffix += 1
                account_id = f"{account_id}-{suffix}"
            account = {
                "id": account_id,
                "name": name or account_id,
                "enabled": bool(data.get("enabled", True)),
                "session_file": f"sessions/{account_id}.json",
                "login": {
                    "enabled": True,
                    "username": username,
                    "password": password,
                    "password_env": None,
                },
                "sign": {
                    "enabled": bool(data.get("sign_enabled", True)),
                    "number_enabled": bool(data.get("number_enabled", True)),
                    "radar_enabled": bool(data.get("radar_enabled", False)),
                    "notify_result": True,
                    "radar_location": {
                        "latitude": data.get("latitude"),
                        "longitude": data.get("longitude"),
                        "accuracy": data.get("accuracy") if data.get("accuracy") is not None else 35.0,
                    },
                },
            }
            accounts.append(account)
            self._write_raw(raw)
        config, _resolved = self._load_runtime_config()
        return self._account_summary(config, config.get_account(account_id))

    def update_account(self, account_id: str, fields: dict[str, Any]) -> dict[str, Any]:
        with self._config_lock:
            raw = self._read_raw()
            account = next(
                (a for a in raw["accounts"] if isinstance(a, dict) and str(a.get("id")) == account_id),
                None,
            )
            if account is None:
                raise AccountNotFound(account_id)
            if "name" in fields and fields["name"] is not None:
                account["name"] = str(fields["name"]).strip() or account_id
            if "enabled" in fields and fields["enabled"] is not None:
                account["enabled"] = bool(fields["enabled"])
            login = account.setdefault("login", {})
            if "username" in fields and fields["username"]:
                login["username"] = str(fields["username"]).strip()
            if fields.get("password"):
                login["password"] = str(fields["password"])
                login["password_env"] = None
            if "username" in fields or "password" in fields:
                login["enabled"] = True
            sign = account.setdefault("sign", {})
            for raw_key, field_key in (
                ("enabled", "sign_enabled"),
                ("number_enabled", "number_enabled"),
                ("radar_enabled", "radar_enabled"),
            ):
                if field_key in fields and fields[field_key] is not None:
                    sign[raw_key] = bool(fields[field_key])
            location_keys = ("latitude", "longitude", "accuracy")
            if any(key in fields for key in location_keys):
                location = sign.setdefault("radar_location", {})
                for key in location_keys:
                    if key in fields and fields[key] is not None:
                        location[key] = float(fields[key])
                    elif key in fields and fields[key] is None and key != "accuracy":
                        location[key] = None
                location.setdefault("accuracy", 35.0)
            if "radar_locations" in fields and fields["radar_locations"] is not None:
                course_locations: dict[str, Any] = {}
                for course_key, loc in fields["radar_locations"].items():
                    if not isinstance(loc, dict):
                        continue
                    lat = loc.get("latitude")
                    lon = loc.get("longitude")
                    if lat is None or lon is None:
                        continue
                    course_locations[str(course_key)] = {
                        "latitude": float(lat),
                        "longitude": float(lon),
                        "accuracy": float(loc.get("accuracy") or 35.0),
                    }
                sign["course_radar_locations"] = course_locations
            self._write_raw(raw)
        config, _resolved = self._load_runtime_config()
        return self._account_summary(config, config.get_account(account_id))

    def delete_account(self, account_id: str) -> None:
        config, _resolved = self._load_runtime_config()
        try:
            account = config.get_account(account_id)
        except KeyError as exc:
            raise AccountNotFound(account_id) from exc
        with self._config_lock:
            raw = self._read_raw()
            account_ids = {str(a.get("id")) for a in raw["accounts"] if isinstance(a, dict)}
            if account_id not in account_ids:
                raise AccountNotFound(account_id)
            raw["accounts"] = [
                a
                for a in raw["accounts"]
                if not (isinstance(a, dict) and str(a.get("id")) == account_id)
            ]
            self._write_raw(raw)
        session_path = resolve_data_path(self.config_path, account.session_file)
        if session_path.exists():
            session_path.unlink()
        with self._status_lock:
            self._status.pop(account_id, None)
        with self._db_lock, StateStore(self._state_path(config)) as store:
            store.conn.execute("DELETE FROM rollcall_events WHERE account_id = ?", (account_id,))
            store.conn.execute("DELETE FROM alert_events WHERE account_id = ?", (account_id,))
            store.conn.commit()
