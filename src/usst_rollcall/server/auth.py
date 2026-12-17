from __future__ import annotations

import hashlib
import hmac
import json
import os
import secrets
import threading
import time
from pathlib import Path

SCRYPT_N = 2**14
SCRYPT_R = 8
SCRYPT_P = 1
SCRYPT_DKLEN = 32
MIN_PASSWORD_LENGTH = 8


def _derive(password: str, salt: bytes, n: int, r: int, p: int) -> bytes:
    return hashlib.scrypt(
        password.encode("utf-8"),
        salt=salt,
        n=n,
        r=r,
        p=p,
        dklen=SCRYPT_DKLEN,
    )


class AuthStore:
    """Stores the single admin password as a scrypt hash."""

    def __init__(self, path: Path) -> None:
        self.path = path

    def exists(self) -> bool:
        return self.path.exists()

    def set_password(self, password: str) -> None:
        if len(password) < MIN_PASSWORD_LENGTH:
            raise ValueError(f"管理员口令至少需要 {MIN_PASSWORD_LENGTH} 位")
        salt = secrets.token_bytes(16)
        digest = _derive(password, salt, SCRYPT_N, SCRYPT_R, SCRYPT_P)
        data = {
            "algorithm": "scrypt",
            "n": SCRYPT_N,
            "r": SCRYPT_R,
            "p": SCRYPT_P,
            "salt": salt.hex(),
            "hash": digest.hex(),
        }
        self.path.parent.mkdir(parents=True, exist_ok=True)
        tmp_path = self.path.with_name(self.path.name + ".tmp")
        tmp_path.write_text(json.dumps(data, indent=2), encoding="utf-8")
        os.chmod(tmp_path, 0o600)
        os.replace(tmp_path, self.path)

    def verify(self, password: str) -> bool:
        if not self.path.exists():
            return False
        try:
            data = json.loads(self.path.read_text(encoding="utf-8"))
            salt = bytes.fromhex(data["salt"])
            expected = bytes.fromhex(data["hash"])
            n = int(data.get("n", SCRYPT_N))
            r = int(data.get("r", SCRYPT_R))
            p = int(data.get("p", SCRYPT_P))
        except (OSError, ValueError, KeyError, TypeError):
            return False
        actual = _derive(password, salt, n, r, p)
        return hmac.compare_digest(expected, actual)


class SessionManager:
    """In-memory admin sessions; restarting the server invalidates them."""

    def __init__(self, ttl_seconds: float = 7 * 24 * 3600) -> None:
        self.ttl_seconds = ttl_seconds
        self._sessions: dict[str, float] = {}
        self._lock = threading.Lock()

    def create(self) -> str:
        token = secrets.token_urlsafe(32)
        with self._lock:
            self._purge_locked()
            self._sessions[token] = time.time() + self.ttl_seconds
        return token

    def valid(self, token: str | None) -> bool:
        if not token:
            return False
        with self._lock:
            expiry = self._sessions.get(token)
            if expiry is None:
                return False
            if expiry < time.time():
                self._sessions.pop(token, None)
                return False
            return True

    def revoke(self, token: str | None) -> None:
        if not token:
            return
        with self._lock:
            self._sessions.pop(token, None)

    def _purge_locked(self) -> None:
        now = time.time()
        expired = [token for token, expiry in self._sessions.items() if expiry < now]
        for token in expired:
            self._sessions.pop(token, None)
