@echo off
rem ============================================================================
rem  FSSC 环境变量模板：复制本文件为 env.local.bat 后填写真实取值
rem  env.local.bat 不随包分发，第一次运行时由启动脚本自动复制
rem ============================================================================

rem ---- 1) JDK（后端 jar 需要 JDK 26）----
set "JAVA_HOME=D:\Java\jdk-26.0.1"
set "PATH=%JAVA_HOME%\bin;%PATH%"

rem ---- 2) dev profile 数据库口令（本机 MySQL，库名 fssc / fssc_image）----
rem  不填则回落 application-dev.yml 里的内置默认值，按实际环境填写
rem set "FSSC_DB_PASSWORD="

rem ---- 3) 可选：租户管理员初始口令（平台端「租户审核通过」时给新租户建管理员用的初始口令）----
rem  代码里不留任何固定口令：此项留空＝fail-closed，审核开通直接被拦截并给出提示，宁可不开通。
rem  需要开通新租户时由运维临时注入一次性口令，开通完即从环境里撤掉（本模板只留空值，不写任何真实口令）
rem set "FSSC_TENANT_INIT_ADMIN_PWD="

rem ---- 4) 可选：端口与 JVM 内存（取值由 start-fssc.bat／start-fssc-standalone.bat／check-fssc.bat 读取）----
rem set "FSSC_SERVER_PORT=8089"
rem set "FSSC_WEB_PORT=8080"
rem set "FSSC_JAVA_OPTS=-Xms2g -Xmx2g"

rem ---- 5) 可选：切 prod profile（此时下面几项必须全部注入，否则 fail-closed 起不来）----
rem  详见包内 部署说明；口令复用上面第 2 项的 FSSC_DB_PASSWORD（master 与 image 两库同账号）
rem set "SPRING_PROFILES_ACTIVE=prod"
rem set "FSSC_DB_MASTER_JDBC_URL=jdbc:mysql://127.0.0.1:3306/fssc?useUnicode=true&characterEncoding=UTF-8&connectionCollation=utf8mb4_general_ci&serverTimezone=Asia/Shanghai&nullCatalogMeansCurrent=true&allowPublicKeyRetrieval=true&useSSL=false"
rem set "FSSC_DB_IMAGE_JDBC_URL=jdbc:mysql://127.0.0.1:3306/fssc_image?useUnicode=true&characterEncoding=UTF-8&connectionCollation=utf8mb4_general_ci&serverTimezone=Asia/Shanghai&nullCatalogMeansCurrent=true&allowPublicKeyRetrieval=true&useSSL=false"
rem set "FSSC_DB_USERNAME=root"
rem set "FSSC_JWT_SECRET="
rem set "FSSC_LINKU_CALLBACK_SECRET="

rem ---- 6) 局域网/域名访问白名单（CSRF 防护）----
rem  后端对 POST/PUT/DELETE/PATCH 校验 Origin（无则用 Referer）的 host：
rem  同源、localhost、127.* 自动放行；用 IP 或域名从别的机器访问时，必须在此登记 host。
rem  格式＝host，不带 http:// 与端口，多个用逗号分隔（例：your-host.example.com,fs.fssc.local）
set "FSSC_SECURITY_ALLOWED_ORIGINS=your-host.example.com"
