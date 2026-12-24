package site.lywq.nps.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.web.reactive.function.server.EntityResponse;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.mcpserver.api.McpToolDefinition;
import run.halo.mcpserver.api.McpToolException;
import run.halo.mcpserver.api.McpToolProvider;
import site.lywq.nps.NpsConfig;
import site.lywq.nps.NpsResults;
import site.lywq.nps.NpsService;
import site.lywq.nps.NpsUser;
import site.lywq.nps.ReactiveSettingFetcher;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static site.lywq.nps.mcp.McpSchemas.fields;
import static site.lywq.nps.mcp.McpSchemas.object;
import static site.lywq.nps.mcp.McpSchemas.text;

/** NPS 插件 MCP 工具：用户状态、配置查看与注册/登录（通过现有 NpsService 调用 NPS 服务）。 */
public final class NpsMcpToolProvider implements McpToolProvider {
    private final McpToolSupport support;
    private final ReactiveExtensionClient client;
    private final ReactiveSettingFetcher settingFetcher;
    private final NpsService npsService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    NpsMcpToolProvider(McpToolSupport support, ReactiveExtensionClient client,
                       ReactiveSettingFetcher settingFetcher, NpsService npsService) {
        this.support = support;
        this.client = client;
        this.settingFetcher = settingFetcher;
        this.npsService = npsService;
    }

    @Override
    public Flux<McpToolDefinition> tools() {
        return Flux.just(
                support.tool("get_nps_user", "查看 NPS 用户", "Get the NPS user record for a Halo username. Returns userName, hasPassword, registered, registrationCode and registrationCodeUrl; the plaintext password is never returned. Read-only.",
                        true, true, object(fields("userName", text(253)), "userName"), userOutput(),
                        args -> getUser((String) args.get("userName"))),
                support.tool("get_nps_config", "查看 NPS 配置", "Get NPS plugin settings: enable flag, register/login URLs and registrationCodeUrl. Read-only.",
                        true, true, object(fields()), configOutput(),
                        args -> settingFetcher.fetch(NpsConfig.CONFIG_MAP_NAME, NpsConfig.GROUP, NpsConfig.class)
                                .defaultIfEmpty(new NpsConfig())
                                .map(McpViews::config)),
                support.tool("register_nps_user", "注册 NPS 用户", "Register an NPS account through the configured NPS service (validates the registration code, POSTs to the NPS register URL and creates the NpsUser extension). Password is not echoed.",
                        false, false, object(fields("userName", text(253), "userPassword", text(128),
                                "registrationCode", text(128)), "userName", "userPassword", "registrationCode"),
                        resultsOutput(),
                        args -> register((String) args.get("userName"), (String) args.get("userPassword"),
                                (String) args.get("registrationCode"))),
                support.tool("login_nps_user", "登录 NPS 用户", "Login to the NPS service with userName and userPassword by calling the plugin's NpsService#userLogin. Returns NPS status, msg and data.",
                        false, false, object(fields("userName", text(253), "userPassword", text(128)),
                                "userName", "userPassword"), resultsOutput(),
                        args -> login((String) args.get("userName"), (String) args.get("userPassword"))));
    }

    private Mono<java.util.Map<String, Object>> getUser(String userName) {
        return client.fetch(NpsUser.class, userName)
                .map(user -> McpViews.user(user, userName))
                .defaultIfEmpty(McpViews.user(null, userName));
    }

    private Mono<java.util.Map<String, Object>> register(String userName, String userPassword, String registrationCode) {
        var npsUser = new NpsUser().setUserName(userName).setUserPassword(userPassword)
                .setRegistrationCode(registrationCode);
        return callService(() -> npsService.userRegister(npsUser));
    }

    private Mono<java.util.Map<String, Object>> login(String userName, String userPassword) {
        var npsUser = new NpsUser().setUserName(userName).setUserPassword(userPassword);
        return callService(() -> npsService.userLogin(npsUser));
    }

    /** NpsService 返回 ServerResponse（实际为 EntityResponse<NpsResults> 或 JSON 体），统一读取后透传。 */
    private Mono<java.util.Map<String, Object>> callService(Supplier<Mono<ServerResponse>> call) {
        return call.get()
                .switchIfEmpty(Mono.error(new McpToolException("INTERNAL", "NPS 服务未返回结果")))
                .<NpsResults>flatMap(this::extractResults)
                .map(McpViews::results);
    }

    @SuppressWarnings("unchecked")
    private Mono<NpsResults> extractResults(ServerResponse response) {
        if (response instanceof EntityResponse<?> entity) {
            if (entity.entity() instanceof NpsResults results) {
                return Mono.just(results);
            }
            if (entity.entity() != null) {
                return Mono.just(objectMapper.convertValue(entity.entity(), NpsResults.class));
            }
        }
        // 非 EntityResponse：用 Mock 响应物化 JSON 体（NpsService 契约固定返回 NpsResults JSON）
        var exchange = org.springframework.mock.web.server.MockServerWebExchange.from(
                org.springframework.mock.http.server.reactive.MockServerHttpRequest.get("/").build());
        var codecs = new org.springframework.http.codec.support.DefaultServerCodecConfigurer();
        var context = new org.springframework.web.reactive.function.server.ServerResponse.Context() {
            @Override
            public java.util.List<org.springframework.http.codec.HttpMessageWriter<?>> messageWriters() {
                return codecs.getWriters();
            }

            @Override
            public java.util.List<org.springframework.web.reactive.result.view.ViewResolver> viewResolvers() {
                return java.util.List.of();
            }
        };
        return response.writeTo(exchange, context)
                .then(Mono.defer(() -> {
                    try {
                        return Mono.just(objectMapper.readValue(exchange.getResponse().getBodyAsString().block(),
                                NpsResults.class));
                    } catch (Exception e) {
                        return Mono.error(new McpToolException("INTERNAL", "NPS 服务返回了非预期结果"));
                    }
                }));
    }

    private static java.util.Map<String, Object> userOutput() {
        var properties = new LinkedHashMap<String, Object>();
        properties.put("userName", java.util.Map.of("type", "string"));
        properties.put("hasPassword", java.util.Map.of("type", "boolean"));
        properties.put("registered", java.util.Map.of("type", "boolean"));
        properties.put("registrationCode", java.util.Map.of("type", "string"));
        properties.put("registrationCodeUrl", java.util.Map.of("type", "string"));
        return McpSchemas.object(properties, "userName", "hasPassword", "registered",
                "registrationCode", "registrationCodeUrl");
    }

    private static java.util.Map<String, Object> configOutput() {
        var properties = new LinkedHashMap<String, Object>();
        properties.put("enable", java.util.Map.of("type", "boolean"));
        properties.put("npsUserRegisterUrl", java.util.Map.of("type", "string"));
        properties.put("npsUserLoginUrl", java.util.Map.of("type", "string"));
        properties.put("registrationCodeUrl", java.util.Map.of("type", "string"));
        return McpSchemas.object(properties, "enable", "npsUserRegisterUrl", "npsUserLoginUrl",
                "registrationCodeUrl");
    }

    private static java.util.Map<String, Object> resultsOutput() {
        var properties = new LinkedHashMap<String, Object>();
        properties.put("status", java.util.Map.of("type", "integer"));
        properties.put("success", java.util.Map.of("type", "boolean"));
        properties.put("msg", java.util.Map.of("type", "string"));
        properties.put("data", java.util.Map.of("type", "object", "additionalProperties", true));
        return McpSchemas.object(properties, "status", "success", "msg", "data");
    }
}
