@echo off
REM VoyagerX 构建脚本（Windows）
REM 前置：JDK 17、Android SDK Platform 35 + Build-Tools 35
setlocal

if not defined ANDROID_HOME (
  echo [错误] 未设置 ANDROID_HOME，请先配置 Android SDK 路径
  exit /b 1
)

where java >nul 2>nul
if errorlevel 1 (
  echo [错误] 未找到 java，请安装 JDK 17 并加入 PATH
  exit /b 1
)

cd /d "%~dp0"

if not exist gradlew.bat (
  echo [提示] 首次构建，正在生成 gradle wrapper ...
  gradle wrapper --gradle-version 8.9 || exit /b 1
)

call gradlew.bat clean assembleDebug || exit /b 1

echo.
echo [完成] APK 位置：
echo    %CD%\app\build\outputs\apk\debug\app-debug.apk
echo.
echo  安装后在 LSPosed 里启用本模块，作用域勾选 Gemini，然后强制停止并重开 Gemini。
endlocal
