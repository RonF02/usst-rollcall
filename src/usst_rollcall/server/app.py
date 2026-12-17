from __future__ import annotations

from typing import Any

from fastapi import Depends, FastAPI, HTTPException, Request, Response, status
from pydantic import BaseModel

from ..client import TronClassError
from .auth import AuthStore, SessionManager
from .runtime import AccountExists, AccountNotFound, ServerRuntime

COOKIE_NAME = "usst_session"


class LoginBody(BaseModel):
    password: str


class AccountCreateBody(BaseModel):
    id: str | None = None
    name: str | None = None
    username: str
    password: str
    enabled: bool = True
    sign_enabled: bool = True
    number_enabled: bool = True
    radar_enabled: bool = False
    latitude: float | None = None
    longitude: float | None = None
    accuracy: float | None = None


class RadarLocationBody(BaseModel):
    latitude: float
    longitude: float
    accuracy: float | None = None


class AccountUpdateBody(BaseModel):
    name: str | None = None
    username: str | None = None
    password: str | None = None
    enabled: bool | None = None
    sign_enabled: bool | None = None
    number_enabled: bool | None = None
    radar_enabled: bool | None = None
    latitude: float | None = None
    longitude: float | None = None
    accuracy: float | None = None
    radar_locations: dict[str, RadarLocationBody] | None = None


def create_app(runtime: ServerRuntime, auth_store: AuthStore) -> FastAPI:
    sessions = SessionManager()
    app = FastAPI(title="USST Rollcall Server", docs_url=None, redoc_url=None, openapi_url=None)

    def require_session(request: Request) -> str:
        token = request.cookies.get(COOKIE_NAME)
        if not sessions.valid(token):
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="未登录或会话已过期")
        assert token is not None
        return token

    @app.get("/api/health")
    def health() -> dict[str, str]:
        return {"status": "ok"}

    @app.post("/api/login")
    def login(body: LoginBody, response: Response) -> dict[str, Any]:
        if not auth_store.exists():
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="管理员口令尚未设置",
            )
        if not auth_store.verify(body.password):
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="口令错误")
        token = sessions.create()
        response.set_cookie(
            COOKIE_NAME,
            token,
            max_age=int(sessions.ttl_seconds),
            httponly=True,
            samesite="strict",
            path="/",
        )
        return {"ok": True}

    @app.post("/api/logout")
    def logout(request: Request, response: Response, token: str = Depends(require_session)) -> dict[str, bool]:
        sessions.revoke(token)
        response.delete_cookie(COOKIE_NAME, path="/")
        return {"ok": True}

    @app.get("/api/accounts")
    def list_accounts(_token: str = Depends(require_session)) -> dict[str, Any]:
        return {"accounts": runtime.list_accounts()}

    @app.post("/api/accounts", status_code=status.HTTP_201_CREATED)
    def create_account(body: AccountCreateBody, _token: str = Depends(require_session)) -> dict[str, Any]:
        try:
            return runtime.create_account(body.model_dump())
        except AccountExists as exc:
            raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail=f"账号 ID 已存在：{exc}") from exc
        except ValueError as exc:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc

    @app.get("/api/accounts/{account_id}")
    def get_account(account_id: str, _token: str = Depends(require_session)) -> dict[str, Any]:
        try:
            return runtime.get_account(account_id)
        except AccountNotFound as exc:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="账号不存在") from exc

    @app.patch("/api/accounts/{account_id}")
    @app.put("/api/accounts/{account_id}")
    def update_account(
        account_id: str,
        body: AccountUpdateBody,
        _token: str = Depends(require_session),
    ) -> dict[str, Any]:
        try:
            return runtime.update_account(account_id, body.model_dump(exclude_unset=True))
        except AccountNotFound as exc:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="账号不存在") from exc
        except ValueError as exc:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc

    @app.delete("/api/accounts/{account_id}", status_code=status.HTTP_204_NO_CONTENT)
    def delete_account(account_id: str, _token: str = Depends(require_session)) -> Response:
        try:
            runtime.delete_account(account_id)
        except AccountNotFound as exc:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="账号不存在") from exc
        return Response(status_code=status.HTTP_204_NO_CONTENT)

    @app.post("/api/accounts/{account_id}/login")
    def account_login(account_id: str, _token: str = Depends(require_session)) -> dict[str, Any]:
        try:
            return runtime.manual_login(account_id)
        except AccountNotFound as exc:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="账号不存在") from exc

    @app.post("/api/accounts/{account_id}/sign")
    def account_sign(account_id: str, _token: str = Depends(require_session)) -> dict[str, Any]:
        try:
            return runtime.manual_sign(account_id)
        except AccountNotFound as exc:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="账号不存在") from exc
        except TronClassError as exc:
            raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)) from exc
        except RuntimeError as exc:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc

    return app
