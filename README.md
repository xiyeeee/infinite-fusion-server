# infinite-fusion-server

## 本地 MySQL（OrbStack）

项目使用与 FormaSpace 相同的 MySQL 8.4、JPA 和 Flyway 组合。首次启动复制本地配置并启动数据库容器：

```bash
open -a OrbStack
docker context use orbstack
cp .env.example .env
docker compose up -d --wait
```

`docker-compose.yml` 将 MySQL 绑定到 `127.0.0.1:3307`，数据保存在 Compose volume `mysql-data` 中。`.env` 已加入 Git 忽略列表。停止数据库但保留数据：

```bash
docker compose down
```

确认数据库 healthy 后，从项目目录启动 Java。Spring Boot 会自动导入项目根目录的 `.env`，IDEA 运行配置的 Working directory 也应指向 `infinite-fusion-server`：

```bash
./mvnw spring-boot:run
```

本地默认用户名/密码与 `.env.example` 一致；如果修改了 `.env` 中的数据库凭据，请保持 Compose 与 Spring 两端的用户名和密码一致。

如果启用了 Python 实时推理，在本机 `.env` 中填写与 AI 项目相同的 `INFERENCE_API_TOKEN`；也可以在加载 `.env` 后再加载本机保存的推理环境文件。不要把真实 token 提交到仓库。

## 邮箱登录与用户隔离

- `POST /api/auth/email`：JSON `{ "email": "...", "password": "..." }`。邮箱不存在时自动注册并登录；已存在时校验密码。用户名默认为邮箱前缀，不做邮箱验证码。
- `GET /api/auth/me`：返回当前用户。
- 除登录和健康检查外，所有接口都需要 `Authorization: Bearer <token>`。
- 每个用户只能访问自己的生成任务、概念图和模型。

## 实时点云生成桥接

Java 服务不持有 AI 服务令牌。浏览器将 PNG/JPEG Data URL（可以是文生图结果）提交给 Java，Java 校验并转换为 Python 推理服务所需的 multipart 请求；实时进度与点云预览通过 Java WebSocket 中继回浏览器。

| 功能 | 接口 |
|---|---|
| 文生图概念图 | `POST /api/generation/images`，JSON `{ "prompt": "..." }` |
| 创建推理任务 | `POST /api/generation/tasks`，JSON `{ "prompt": "...", "generatedImageDataUrl": "data:image/png;base64,..." }` |
| 融合创作 | `POST /api/generation/fusions`，JSON `{ "taskIds": ["<id>", "<id>"] }`，接收 2~3 个已完成模型 |
| 模型记录 | `GET /api/generation/tasks` |
| 概念图 | `GET /api/generation/tasks/{taskId}/concept` |
| 查询任务快照 | `GET /api/generation/tasks/{taskId}` |
| 恢复点云版本 | `GET /api/generation/tasks/{taskId}/previews/{version}` |
| 下载最终模型 | `GET /api/generation/tasks/{taskId}/result`（GLB） |
| 动效方案 | `GET /api/generation/tasks/{taskId}/animation`，按任务描述由 Python 动效 Agent 返回 2~4 个效果 |
| 实时任务事件 | `ws://<java-host>/ws/generation/tasks/{taskId}/events` |

浏览器只接收概念图、事件和点云，不接触 Python Token 或图像服务 API Key。`preview_ready` 事件携带 Python 推理过程中真实解码的中间点云；前端会将点云逐步呈现在三维融合场景中。断线后浏览器重新订阅，Python 会先发送任务快照，前端据此恢复最新点云。

融合接口会先校验所选模型都属于当前用户，再交给 Python 融合 Agent 生成一条新提示词，随后自动调用文生图并创建图生 3D 任务；返回结构与普通创建任务一致，另外带上融合后的 `prompt`。前端复用同一 WebSocket 事件流展示融合模型的进度。

## 配置

- `INFERENCE_API_BASE_URL`：Python 推理服务地址，默认 `http://127.0.0.1:8001`。
- `INFERENCE_API_TOKEN`：Python 推理服务 Bearer Token，必须通过环境变量提供，不提交到仓库。
- `INFERENCE_MAX_IMAGE_BYTES`：生成图片大小上限，默认 10 MiB。
- `AUTH_JWT_SECRET`：JWT 签名密钥，必须通过 `.env` 或环境变量提供，不提交仓库。
- `FILE_STORAGE_ROOT`：概念图和 GLB 的本地存储目录，默认 `~/.infinite-fusion/storage`。
- Python AI `.env` 中的 `ZHIPU_API_KEY`：CogView-3-Flash 文生图密钥；不能放入前端或 Java 配置。
- Python AI `.env` 中的 `OPENAI_API_KEY` / `OPENAI_BASE_URL` / `OPENAI_AGENT_MODEL`：OpenCode Go 套餐的融合提示词与动效模型，默认 `https://opencode.ai/inference/go/openai/v1` + `deepseek-v4.1-flash`。
- `INFINITE_FUSION_WEB_ORIGIN` / `INFINITE_FUSION_WEB_ORIGIN_ALT`：允许的前端来源，默认为 Vite 本地地址。

前端 Vite 开发服务器会将 `/api` 和 `/ws` 代理到 `127.0.0.1:8080`。部署时需要在 Web 反向代理中配置同样的 HTTP/WebSocket 转发。数据库使用 MySQL 8.4。
