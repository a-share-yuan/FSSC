@echo off
rem ============================================================================
rem  FSSC 联调模式启动：后端 :8089 ＋ 前端 :8080（一条命令起齐，先后端后前端）
rem
rem  联动模式与独立模式的区别＝需要共享密钥：
rem    ..\.env\fssc-bcp-shared-secret.bat 必须存在并被 call 引入。该件同时供
rem    FSSC_LINKU_CALLBACK_SECRET（本侧验签用）与 BCP_CALLBACK_SECRET（对侧）。
rem    留空时本系统对联动回调一律拒收（application.yml:152 的 fail-fast），
rem    现象＝BCP 侧显示已推送、FSSC 侧单据不落库，界面不报错。
rem
rem  目录层级不能拍平（）：本脚本 cd /d "%~dp0" 后
rem    jar      ＝ %~dp0fssc-server\fssc-start\target\fssc-server.jar
rem    附件目录＝ %~dp0data\files      （fssc.file.local-root 的相对默认值）
rem    流程仓库＝ %~dp0bpmn-repo        （fssc.wf.bpmn-repo-dir 的相对默认值）
rem    密钥件  ＝ %~dp0..\.env\         （必须与 FSSC 目录同级，不能塞进 FSSC 里）
rem  => 换用别的方式启动（例如直接 java -jar 且工作目录不同）会把附件写到别处，
rem    表现为「上传成功但下载 404」。
rem
rem  写法规则：if ( … ) 块内 set 的变量，出块后才能用
rem    !VAR! 取；块内 %VAR% 是解析期展开，永远为空。子程序里的 exit /b 只退子程序，
rem    全局拦停必须靠置标志位、回主流程统一判。
rem
rem  编码：UTF-8＋LF。
rem ============================================================================
setlocal EnableDelayedExpansion
cd /d "%~dp0"
chcp 65001 >nul
set "RUNDIR=%~dp0"
set "JAR=fssc-server\fssc-start\target\fssc-server.jar"
set "KILL_DECLINED=0"

echo ============================================
echo   FSSC 启动（联调模式：带 BCP 联动密钥）
echo ============================================

if not exist "env.local.bat" (
  if exist "env.local.example.bat" (
    copy /y "env.local.example.bat" "env.local.bat" >nul
    echo [INFO] 已由 env.local.example.bat 生成 env.local.bat（要改 JAVA_HOME 或数据库口令请编辑它）
  ) else (
    echo [ERROR] 缺 env.local.bat，且同目录没有 env.local.example.bat
    pause
    exit /b 1
  )
)
call .\env.local.bat

if not defined FSSC_SERVER_PORT set "FSSC_SERVER_PORT=8089"
if not defined FSSC_WEB_PORT    set "FSSC_WEB_PORT=8080"
if not defined FSSC_API_TARGET  set "FSSC_API_TARGET=http://127.0.0.1:%FSSC_SERVER_PORT%"

if not exist "%RUNDIR%%JAR%" (
  echo [ERROR] 后端 jar 不在预期位置：%RUNDIR%%JAR%
  echo         说明这个安装目录不完整，请确认安装目录完整。
  pause
  exit /b 1
)

set "SECRET_BAT=%RUNDIR%..\.env\fssc-bcp-shared-secret.bat"
if not exist "%SECRET_BAT%" (
  echo [ERROR] 缺 BCP 联动密钥件：%SECRET_BAT%
  echo         只要单系统演示，请改用 start-fssc-standalone.bat（不需要该件）。
  echo         确要联调：把 ..\.env\fssc-bcp-shared-secret.example.bat
  echo         复制为 fssc-bcp-shared-secret.bat 并填入与 BCP 侧、ERP 侧同值的密钥
  echo         两侧须使用同一密钥；单侧改值会导致回调验签失败。
  pause
  exit /b 1
)
call "%SECRET_BAT%"
echo [OK  ] 联动密钥件已载入（值不回显）

echo.
echo [1/3] 端口体检
set "BUSY89="
for /f "tokens=5" %%a in ('netstat -ano ^| findstr /C:":%FSSC_SERVER_PORT% " ^| findstr LISTENING') do set "BUSY89=%%a"
if defined BUSY89 call :FREEPORT %FSSC_SERVER_PORT% !BUSY89! 后端
if "%KILL_DECLINED%"=="1" goto DECLINED
set "BUSY80="
for /f "tokens=5" %%a in ('netstat -ano ^| findstr /C:":%FSSC_WEB_PORT% " ^| findstr LISTENING') do set "BUSY80=%%a"
if defined BUSY80 call :FREEPORT %FSSC_WEB_PORT% !BUSY80! 前端
if "%KILL_DECLINED%"=="1" goto DECLINED
if not defined BUSY89 if not defined BUSY80 echo [OK  ] %FSSC_SERVER_PORT%／%FSSC_WEB_PORT% 均空闲

echo.
echo [2/3] 启动后端 :%FSSC_SERVER_PORT%
start "FSSC-Server" cmd /k "chcp 65001 >nul && cd /d "%RUNDIR%" && java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 %FSSC_JAVA_OPTS% -jar %JAR% --server.port=%FSSC_SERVER_PORT%"
set "WAITED=0"
:WAITBE
netstat -ano | findstr /C:":%FSSC_SERVER_PORT% " | findstr /C:"LISTENING" >nul
if not errorlevel 1 goto UPE
if !WAITED! GEQ 180 (
  echo [ERROR] %FSSC_SERVER_PORT% 在 180 秒内没有监听：请看 FSSC-Server 窗口的报错。
  echo         常见＝数据库连不上（口令／服务／库名 fssc 或 fssc_image 不存在）
  echo         ／JAVA_HOME 不对／prod 档缺 FSSC_JWT_SECRET。
  pause
  exit /b 1
)
timeout /t 3 /nobreak >nul
set /a WAITED+=3
goto WAITBE
:UPE
echo [OK  ] 后端已监听（等待 !WAITED! 秒）：http://localhost:%FSSC_SERVER_PORT%/swagger-ui.html

echo.
echo [3/3] 启动前端 :%FSSC_WEB_PORT%
if not exist "web-static.cjs" (
  echo [WARN] 无 web-static.cjs，跳过前端；可用 nginx 或 npm run preview 托管 web\dist
  goto DONE
)
if not exist "web\dist\index.html" (
  echo [WARN] 无 web\dist\index.html，跳过前端
  goto DONE
)
start "FSSC-Web" cmd /k "chcp 65001 >nul && cd /d "%RUNDIR%" && node web-static.cjs web\dist %FSSC_WEB_PORT% %FSSC_API_TARGET%"
set "WWEB=0"
:WAITWE
netstat -ano | findstr /C:":%FSSC_WEB_PORT% " | findstr /C:"LISTENING" >nul
if not errorlevel 1 goto WEPE
if !WWEB! GEQ 30 (
  echo [ERROR] %FSSC_WEB_PORT% 30 秒内没监听：请看 FSSC-Web 窗口（多半是没装 node）
  pause
  exit /b 1
)
timeout /t 2 /nobreak >nul
set /a WWEB+=2
goto WAITWE
:WEPE
echo [OK  ] 前端已监听（等待 !WWEB! 秒）

:DONE
echo.
echo ==================== 已就绪 ====================
echo 界面：http://localhost:%FSSC_WEB_PORT%     接口文档：http://localhost:%FSSC_SERVER_PORT%/swagger-ui.html
echo 健康：curl.exe -s http://127.0.0.1:%FSSC_SERVER_PORT%/actuator/health
echo 两个新窗口别关；要停就关窗口，或跑 check-fssc.bat 先看现状。
pause
exit /b 0

:DECLINED
echo.
echo 已按你的选择结束：没有结束占用进程，也没有启动新实例（原有服务保持现状）。
pause
exit /b 1

:FREEPORT
rem %~1 端口  %~2 PID  %~3 角色名
echo [INFO] 端口 %~1 已被 PID %~2 占用（%~3）：
powershell -NoProfile -Command "(Get-CimInstance Win32_Process -Filter 'ProcessId=%~2').CommandLine" 2>nul
choice /C YN /N /M "结束该进程后再启动吗（Y=结束／N=放弃启动）："
if errorlevel 2 (
  set "KILL_DECLINED=1"
  exit /b 0
)
taskkill /F /PID %~2 >nul 2>&1
timeout /t 2 /nobreak >nul
echo [OK  ] %~1 已释放
exit /b 0
