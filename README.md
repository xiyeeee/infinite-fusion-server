# infinite-fusion-server

## 实时点云生成桥接

Java 服务不持有 AI 服务令牌。浏览器将 PNG/JPEG Data URL（可以是文生图结果）提交给 Java，Java 校验并转换为 Python 推理服务所需的 multipart 请求；实时进度与点云预览通过 Java WebSocket 中继回浏览器。

| 功能 | 接口 |
|---|---|
| 创建推理任务 | `POST /api/generation/tasks`，JSON `{ "generatedImageDataUrl": "data:image/png;base64,..." }` |
| 查询任务快照 | `GET /api/generation/tasks/{taskId}` |
| 恢复点云版本 | `GET /api/generation/tasks/{taskId}/previews/{version}` |
| 实时任务事件 | `ws://<java-host>/ws/generation/tasks/{taskId}/events` |

浏览器只接收事件和点云，不接触 Python Token。`preview_ready` 事件携带 Python 推理过程中真实解码的中间点云；前端会将点云逐步呈现在三维融合场景中。断线后浏览器重新订阅，Python 会先发送任务快照，前端据此恢复最新点云。

## 配置

- `INFERENCE_API_BASE_URL`：Python 推理服务地址，默认 `http://127.0.0.1:8001`。
- `INFERENCE_API_TOKEN`：Python 推理服务 Bearer Token，必须通过环境变量提供，不提交到仓库。
- `INFERENCE_MAX_IMAGE_BYTES`：生成图片大小上限，默认 10 MiB。
- `INFINITE_FUSION_WEB_ORIGIN` / `INFINITE_FUSION_WEB_ORIGIN_ALT`：允许的前端来源，默认为 Vite 本地地址。

前端 Vite 开发服务器会将 `/api` 和 `/ws` 代理到 `127.0.0.1:8080`。部署时需要在 Web 反向代理中配置同样的 HTTP/WebSocket 转发。Spring 服务还需按项目数据库配置提供 PostgreSQL。
