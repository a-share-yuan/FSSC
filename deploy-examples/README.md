# FSSC 启动配置参考

本目录收录一套 Windows 部署机上使用的启动配置样例，供部署方参考。文件按原部署目录的层级组织，复制到目标机后保持相对位置不变。

## 文件清单

| 文件 | 用途 |
|---|---|
| `start-fssc.bat` | 联动模式：启动后端与前端，并装载对端回调密钥 |
| `start-fssc-standalone.bat` | 独立模式：不接对端回调，单系统演示用 |
| `check-fssc.bat` | 只读自检：检查安装目录、运行环境、端口与连通性 |
| `env.local.example.bat` | 环境变量模板，复制为 `env.local.bat` 后填写实际值 |
| `config/application-dev.yml` | 放在启动目录的 `config/` 下，覆盖 jar 内的数据库地址 |
| `web-static.cjs` | 用 Node 18+ 托管 `web/dist`，并把 `/api` 转发到后端 |

## 目录结构

脚本按相对路径定位文件，不要拍平：

```
部署目录/
├── start-fssc.bat
├── start-fssc-standalone.bat
├── check-fssc.bat
├── env.local.bat          ← 由模板复制并填写
├── web-static.cjs
├── config/application-dev.yml
├── fssc-server/fssc-start/target/fssc-server.jar
├── web/dist/index.html
├── data/files             附件存储
├── bpmn-repo              流程模型仓库
└── sql/fssc-server        增量脚本
```

工作目录必须是部署目录本身。换用其他方式启动且工作目录不同，会把附件写到别处，出现上传成功但下载失败的现象。

## 使用前必须替换的值

| 位置 | 样例值 | 说明 |
|---|---|---|
| `env.local.example.bat` | `D:\Java\jdk-26.0.1` | 改成本机 JDK 路径 |
| `config/application-dev.yml` | `127.0.0.1:3306` | 数据库不在本机时改成实际地址 |
| `config/application-dev.yml` | `请改为实际口令` | 两处数据库口令都要改 |
| `env.local.example.bat` | `FSSC_SECURITY_ALLOWED_ORIGINS` | 改成实际访问来源的主机或域名 |
| 两个启动脚本 | `FSSC_SERVER_PORT` / `FSSC_WEB_PORT` | 默认 8089 / 8080，按实际改 |
| 联动模式 | 共享密钥文件 | 不随仓库发布，由部署方自行准备 |

## 两种模式

- **独立模式**（`start-fssc-standalone.bat`）：只启动 FSSC。本系统自身的单据、审批、凭证与归档不受影响，只是不接收对端推送的事件。
- **联动模式**（`start-fssc.bat`）：额外装载共享密钥。缺少密钥文件时脚本拒绝启动，避免出现对端显示已推送而本地没有单据的现象。两侧须使用同一密钥。

## 自检

运行 `check-fssc.bat` 只读取现状，不写库、不启停进程。它检查安装文件是否齐全、Java 与 Node 是否可用、数据库端口是否监听、后端健康与前端静态服务是否响应。硬缺失记为 FAIL，可绕行项记为 WARN。
