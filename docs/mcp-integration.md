# MCP 接入

通过 `site.lywq.nps.mcp` 包向 Halo MCP Server 暴露 NPS 用户状态、配置查看与注册/登录工具。

## 依赖与注册

- `build.gradle`：
  - 新增 `ext { mcpServerApiVersion = '1.5.0' }`，`compileOnly` 引入 `run.halo.mcpserver:api` 与 `org.springframework:spring-test`（仅用于读取 `ServerResponse` 响应体，测试会一并带入）；`testImplementation` 引入 `run.halo.app:api`、`run.halo.mcpserver:api`、`spring-boot-starter-test` 与 `junit-platform-launcher`。
  - 为使原工程在本机 JDK 21 下可编译：`platform('run.halo.tools.platform:plugin:...)` 由 `2.20.11` 升为 `2.28.0`、`io.freefair.lombok` 由 `8.0.1` 升为 `9.2.0`、`sourceCompatibility` 由 17 改为 21（均不改变对外契约）。
  - `CustomEndpointsBuilder` 适配 SpringDoc 3.x：`SpringdocRouteBuilder#nest` 仅保留两参数重载，移除了第三个 operation 配置 lambda（原代码无引用，仅修复编译）。
- `plugin.yaml`：`spec.pluginDependencies` 追加可选依赖 `"mcp-server?": ">=1.5.0 & <2.0.0"`。
- `NpsMcpConfiguration`：`@ConditionalOnClass(name = "run.halo.mcpserver.api.McpToolProvider")` 条件注册 `McpToolSupport` 与 `NpsMcpToolProvider`（依赖 `ReactiveExtensionClient`、`site.lywq.nps.ReactiveSettingFetcher`、`NpsService`）。

## 工具清单（4 个，只读 2）

| 工具 | 说明 |
| --- | --- |
| `get_nps_user` | 按 Halo 用户名查询 `NpsUser` 扩展；返回 `userName`、`hasPassword`、`registered`（= 密码非空）、`registrationCode`、`registrationCodeUrl`，**永不输出明文密码**；不存在时返回 `hasPassword:false, registered:false` |
| `get_nps_config` | 读取 `NpsConfig`（ConfigMap `plugin-nps-config`，分组 `NpsConfig.GROUP`），输出 `enable`、`npsUserRegisterUrl`、`npsUserLoginUrl`、`registrationCodeUrl` |
| `register_nps_user`（写） | 输入 `userName`、`userPassword`、`registrationCode`，调用 `NpsService#userRegister`；NPS 服务校验注册码、POST 注册并创建 `NpsUser` 扩展，返回 `{status, success, msg, data}` |
| `login_nps_user`（写） | 输入 `userName`、`userPassword`，调用 `NpsService#userLogin`，返回 `{status, success, msg, data}` |

## 约定

- `register_nps_user` / `login_nps_user` 具有外部副作用（访问 NPS 服务、写扩展），标注为写操作（`readOnlyHint=false, idempotentHint=false`）；NPS 业务失败（`status != 0`）不视为工具错误，原样返回 `status/msg/data`。
- NPS 服务返回 `ServerResponse`：优先识别 `EntityResponse.entity()` 为 `NpsResults`；否则通过 `MockServerWebExchange` + 默认 JSON 编解码器物化响应体后解析为 `NpsResults`；空响应 → `INTERNAL`。
- 密码仅作为输入传递，业务成功时不会回显在输出中。
- 错误码：参数非法 → `INVALID_ARGUMENT`，资源不存在 → `NOT_FOUND`，冲突 → `CONFLICT`，授权失败 → `FORBIDDEN`，内部 4.5 秒超时 → `TOOL_TIMEOUT`，其余异常 → `INTERNAL` 且不泄漏异常正文；权限由 MCP Server 统一控制。

## 验证

```bash
# 本插件 Gradle wrapper 为 8.0，JDK 21 下无法解析 class；使用本机 Gradle 9.4 与 JDK 21
JAVA_HOME=$(/usr/libexec/java_home -v 21) gradle test --tests 'site.lywq.nps.*' -x buildFrontend -x processResources
```
