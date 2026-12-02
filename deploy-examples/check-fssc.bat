@echo off
rem ============================================================================
rem  FSSC 安装目录自检（只读探针：件面 ＋ 运行环境 ＋ 端口 ＋ 串通性）
rem  不写库、不启进程、不结束任何进程；FAIL＝硬性缺失，WARN＝可绕行告警。
rem
rem  写法规则：if ( … ) 块内 set 的变量绝不能在同一个块里
rem  用 %VAR% 回显——那是解析期展开，永远为空；一律块外用 !VAR!。
rem  for /f 的命令形必须用单引号：usebackq 的反引号形会把路径里的 \f 当转义吃掉。
rem  编码：UTF-8＋LF。
rem ============================================================================
setlocal EnableDelayedExpansion
cd /d "%~dp0"
chcp 65001 >nul
set "RUNDIR=%~dp0"
set "JAR=fssc-server\fssc-start\target\fssc-server.jar"
set "FAIL=0"
set "WARN=0"

if exist "env.local.bat" call .\env.local.bat
if not defined FSSC_SERVER_PORT set "FSSC_SERVER_PORT=8089"
if not defined FSSC_WEB_PORT    set "FSSC_WEB_PORT=8080"

echo ============ 一、件面（安装目录是否完整） ============

set "JARSIZE=0"
if exist "%JAR%" for %%f in ("%JAR%") do set "JARSIZE=%%~zf"
if "%JARSIZE%"=="0" (
  call :FAIL "%JAR% 缺失或为 0 字节"
) else (
  echo [OK  ] 后端 jar：!JARSIZE! 字节
)

if exist "web\dist\index.html" (
  call :COUNT "web\dist" "前端产物 dist"
) else (
  call :FAIL "web\dist\index.html 缺失（前端没产物，界面起不来）"
)

if exist "bpmn-repo\models" (
  call :COUNT "bpmn-repo" "流程模型仓库 bpmn-repo"
) else (
  call :WARN "bpmn-repo\models 缺失（运行真值在 DB，缺此只影响设计器留痕）"
)

if exist "data\files" (
  call :COUNT "data\files" "附件存储 data\files"
) else (
  echo [INFO] data\files 不在：首次上传附件时会随工作目录自动建（见 README 第 6 节）
)

if exist "sql\fssc-server" (
  call :COUNT "sql\fssc-server" "建库脚本 sql\fssc-server"
) else (
  call :WARN "sql\fssc-server 缺失：包内没有建库脚本，新机无法按 README 第 3 节建库"
)
if exist "sql\fssc" (
  call :COUNT "sql\fssc" "建库脚本 sql\fssc 旧轨一"
) else (
  echo [INFO] 旧轨一 sql\fssc 不在：2026-10-25 起源树 fssc\sql 已移出交付树，建库只需 sql\fssc-server 这一轨（见 README 第 1 节表行、第 3 节）
)

rem  MANIFEST.txt 在包根＝本脚本目录的上一级（FSSC 与 .env、MANIFEST 同级），不能只查 cwd
if exist "%RUNDIR%..\MANIFEST.txt" (
  echo [OK  ] MANIFEST.txt 在位（.. 一级，还原脚本据此做逐件 SHA-256 复验）
) else (
  call :WARN "包根无 ..\MANIFEST.txt，件面未经完整性复验"
)

if exist "db-dump\fssc.sql" (
  echo [OK  ] db-dump 在位（还原脚本 -ImportDb 可直接导库）
) else (
  echo [INFO] 包内无 db-dump：需在新机手工建库（README 第 3 节三选一）
)

echo.
echo ============ 二、运行环境 ============

if exist "env.local.bat" (
  echo [OK  ] env.local.bat 已配置
) else (
  call :FAIL "env.local.bat 不存在，请复制 env.local.example.bat 并填写"
)

if exist "web-static.cjs" (
  echo [OK  ] web-static.cjs 在位
) else (
  call :FAIL "web-static.cjs 缺失，前端托管件没进包"
)

java -version 2> "%TEMP%\fssc-jv.txt"
if errorlevel 1 (
  call :FAIL "java 不可用，核对 env.local.bat 的 JAVA_HOME（本版本线需 JDK 26）"
) else (
  set "JV="
  for /f "tokens=1 delims=" %%v in ('findstr /c:"version" "%TEMP%\fssc-jv.txt"') do if not defined JV set "JV=%%v"
  if defined JV echo [INFO] java 版本：!JV!
)
del "%TEMP%\fssc-jv.txt" >nul 2>&1

node -v >nul 2>&1
if errorlevel 1 (
  call :WARN "node 不可用，托管 web\dist 需 Node 18+（或改用 nginx 托管）"
) else (
  for /f "tokens=1" %%n in ('node -v') do echo [OK  ] node %%n 可用
)

echo.
echo ============ 三、跨系统联动件（只在用 BCP 时才必须） ============

set "SECBAT=%RUNDIR%..\.env\fssc-bcp-shared-secret.bat"
set "SECDEMO=%RUNDIR%..\.env\fssc-bcp-shared-secret.example.bat"
if exist "%SECBAT%" (
  echo [OK  ] 联动密钥件在位：..\.env\fssc-bcp-shared-secret.bat
) else (
  if exist "%SECDEMO%" (
    call :WARN "..\.env 只有 example 件：start-fssc.bat（联调）会拒绝启动，standalone 不受影响"
  ) else (
    call :WARN "..\.env 整目录不存在：联调模式起不来（本系统功能不受影响）"
  )
)

echo.
echo ============ 四、端口与依赖服务 ============

netstat -ano | findstr /C:":3306 " | findstr /C:"LISTENING" >nul
if errorlevel 1 (
  call :FAIL "MySQL 3306 未监听：装 MySQL 8 并启动服务，再建库 fssc 与 fssc_image"
) else (
  echo [OK  ] MySQL 127.0.0.1:3306 在监听
)

call :PORTINFO %FSSC_SERVER_PORT% 后端
call :PORTINFO %FSSC_WEB_PORT% 前端

echo.
echo ============ 五、串通性（仅当服务已在跑） ============

curl.exe -s -o nul -w "%%{http_code}" --max-time 3 http://127.0.0.1:%FSSC_SERVER_PORT%/actuator/health > "%TEMP%\fssc-be.txt" 2>&1
set "BE="
if exist "%TEMP%\fssc-be.txt" for /f "usebackq tokens=1" %%c in ("%TEMP%\fssc-be.txt") do set "BE=%%c"
del "%TEMP%\fssc-be.txt" >nul 2>&1
if "%BE%"=="200" (
  echo [OK  ] 后端在跑：/actuator/health 返回 200
) else (
  echo [INFO] 后端未响应（http＝%BE%）：尚未启动属正常
)

curl.exe -s -o nul -w "%%{http_code}" --max-time 3 http://127.0.0.1:%FSSC_WEB_PORT%/__web_static_health > "%TEMP%\fssc-fe.txt" 2>&1
set "FE="
if exist "%TEMP%\fssc-fe.txt" for /f "usebackq tokens=1" %%c in ("%TEMP%\fssc-fe.txt") do set "FE=%%c"
del "%TEMP%\fssc-fe.txt" >nul 2>&1
if "%FE%"=="200" (
  echo [OK  ] 前端在跑，且 /api 反代可达
) else (
  echo [INFO] 前端未响应（http＝%FE%）：顺序＝先 start-fssc*.bat 再起前端
)

echo.
echo ================== 汇总 ==================
echo 硬性缺失 FAIL＝!FAIL!   可绕行告警 WARN＝!WARN!
if !FAIL! GTR 0 (
  echo 请先处理上面的 FAIL 项，再进入启动步骤。
  pause
  exit /b 1
)
echo 可以启动：start-fssc-standalone.bat（单系统）或 start-fssc.bat（连 BCP）
pause
exit /b 0

:FAIL
echo [FAIL] %~1
set /a FAIL+=1
exit /b 0

:WARN
echo [WARN] %~1
set /a WARN+=1
exit /b 0

:COUNT
set "N=0"
for /r "%~1" %%i in (*) do if not exist "%%i\" set /a N+=1
echo [OK  ] %~2 文件数＝!N!
exit /b 0

:PORTINFO
set "PIDS="
for /f "tokens=5" %%a in ('netstat -ano ^| findstr /C:":%1 " ^| findstr LISTENING') do set "PIDS=%%a"
if defined PIDS (
  echo [INFO] 端口 %1 已被 PID !PIDS! 监听（启动脚本会先问你是否结束它）
) else (
  echo [OK  ] 端口 %1 空闲，可在此启动
)
exit /b 0
