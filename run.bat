@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"
set "PYTHONPATH=%~dp0src"

set "PY=python"
where py >nul 2>nul && set "PY=py -3"

if not exist ".venv\Scripts\python.exe" (
  echo [1/3] 正在创建 Python 虚拟环境 ...
  %PY% -m venv .venv
  if errorlevel 1 goto :err
)

set "VPY=.venv\Scripts\python.exe"
"%VPY%" -c "import fastapi, uvicorn, httpx, pydantic, yaml, rich, typer" >nul 2>nul
if errorlevel 1 (
  echo [2/3] 正在安装依赖 ...
  if exist "wheels" (
    "%VPY%" -m pip install --no-index --find-links wheels --quiet fastapi uvicorn httpx pydantic pydantic-settings pyyaml rich typer tzdata
  ) else (
    "%VPY%" -m pip install --quiet -i https://pypi.tuna.tsinghua.edu.cn/simple fastapi uvicorn httpx pydantic pydantic-settings pyyaml rich typer tzdata
  )
  if errorlevel 1 goto :err
)

echo [3/3] 正在启动服务端（与 exe 版功能一致）...
"%VPY%" -m usst_rollcall.server.windows_entry %*
if errorlevel 1 goto :err
exit /b 0

:err
echo.
echo 启动失败，请检查上方错误信息。
pause
exit /b 1
