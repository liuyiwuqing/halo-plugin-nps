package site.lywq.nps.mcp;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.mcpserver.api.McpToolDefinition;
import run.halo.mcpserver.api.McpToolInvocation;
import run.halo.mcpserver.api.McpToolResult;
import site.lywq.nps.NpsConfig;
import site.lywq.nps.NpsResults;
import site.lywq.nps.NpsService;
import site.lywq.nps.NpsUser;
import site.lywq.nps.ReactiveSettingFetcher;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NpsMcpToolProviderTest {
    private ReactiveExtensionClient client;
    private ReactiveSettingFetcher settingFetcher;
    private NpsService npsService;
    private Map<String, McpToolDefinition> tools;

    @BeforeEach
    void setUp() {
        client = Mockito.mock(ReactiveExtensionClient.class);
        settingFetcher = Mockito.mock(ReactiveSettingFetcher.class);
        npsService = Mockito.mock(NpsService.class);
        Mockito.when(settingFetcher.fetch(ArgumentMatchers.eq(NpsConfig.CONFIG_MAP_NAME),
                        ArgumentMatchers.eq(NpsConfig.GROUP), ArgumentMatchers.eq(NpsConfig.class)))
                .thenReturn(Mono.just(new NpsConfig().setEnable(true)
                        .setNpsUserRegisterUrl("https://nps.example.com/register")
                        .setNpsUserLoginUrl("https://nps.example.com/login")
                        .setRegistrationCodeUrl("https://example.com/qr.png")));
        var provider = new NpsMcpToolProvider(new McpToolSupport(), client, settingFetcher, npsService);
        tools = provider.tools().collectList().block().stream()
                .collect(Collectors.toMap(McpToolDefinition::name, tool -> tool));
    }

    private McpToolResult invoke(String name, Map<String, Object> args) {
        return tools.get(name).handler().execute(new McpToolInvocation(name, args)).block();
    }

    private static void assertError(McpToolResult result, String code) {
        assertTrue(result.error());
        assertEquals(code, ((Map<?, ?>) result.structuredContent().get("error")).get("code"));
    }

    @Test
    void registersFourToolsWithTwoReadOnly() {
        assertEquals(Set.of("get_nps_user", "get_nps_config", "register_nps_user", "login_nps_user"), tools.keySet());
        assertTrue(tools.get("get_nps_user").annotations().readOnlyHint());
        assertTrue(tools.get("get_nps_config").annotations().readOnlyHint());
        assertFalse(tools.get("register_nps_user").annotations().readOnlyHint());
        assertFalse(tools.get("login_nps_user").annotations().readOnlyHint());
    }

    @Test
    void getUserHidesPasswordAndReportsRegistrationStatus() {
        var user = new NpsUser().setUserName("alice").setUserPassword("secret-pass")
                .setRegistrationCode("CODE-1").setRegistrationCodeUrl("https://example.com/qr.png");
        Mockito.when(client.fetch(NpsUser.class, "alice")).thenReturn(Mono.just(user));
        var result = invoke("get_nps_user", Map.of("userName", "alice"));
        assertFalse(result.error());
        var content = result.structuredContent();
        assertEquals("alice", content.get("userName"));
        assertEquals(true, content.get("hasPassword"));
        assertEquals(true, content.get("registered"));
        assertEquals("CODE-1", content.get("registrationCode"));
        assertEquals("https://example.com/qr.png", content.get("registrationCodeUrl"));
        assertFalse(content.toString().contains("secret-pass"));
        assertFalse(content.containsKey("userPassword"));
    }

    @Test
    void getUserReturnsUnregisteredWhenMissing() {
        Mockito.when(client.fetch(NpsUser.class, "bob")).thenReturn(Mono.empty());
        var content = invoke("get_nps_user", Map.of("userName", "bob")).structuredContent();
        assertEquals("bob", content.get("userName"));
        assertEquals(false, content.get("hasPassword"));
        assertEquals(false, content.get("registered"));
        assertEquals("", content.get("registrationCode"));
    }

    @Test
    void getUserTreatsBlankPasswordAsUnregistered() {
        Mockito.when(client.fetch(NpsUser.class, "carol")).thenReturn(Mono.just(new NpsUser().setUserName("carol")));
        var content = invoke("get_nps_user", Map.of("userName", "carol")).structuredContent();
        assertEquals(false, content.get("hasPassword"));
        assertEquals(false, content.get("registered"));
    }

    @Test
    void getConfigReturnsUrlsWithoutSensitiveFields() {
        var result = invoke("get_nps_config", Map.of());
        assertFalse(result.error());
        var content = result.structuredContent();
        assertEquals(true, content.get("enable"));
        assertEquals("https://nps.example.com/register", content.get("npsUserRegisterUrl"));
        assertEquals("https://nps.example.com/login", content.get("npsUserLoginUrl"));
        assertEquals("https://example.com/qr.png", content.get("registrationCodeUrl"));
        assertEquals(4, content.size());
    }

    @Test
    void registerCallsNpsServiceAndPassesThroughResult() {
        Mockito.when(npsService.userRegister(ArgumentMatchers.any(NpsUser.class)))
                .thenReturn(ServerResponse.ok().bodyValue(new NpsResults().setStatus(0)
                        .setMsg("success").setData(Map.of("userName", "alice"))));
        var result = invoke("register_nps_user", Map.of("userName", "alice", "userPassword", "p@ss",
                "registrationCode", "CODE-1"));
        assertFalse(result.error());
        var content = result.structuredContent();
        assertEquals(0, ((Number) content.get("status")).intValue());
        assertEquals(true, content.get("success"));
        assertEquals("success", content.get("msg"));
        assertEquals("alice", ((Map<?, ?>) content.get("data")).get("userName"));
        var captor = org.mockito.ArgumentCaptor.forClass(NpsUser.class);
        Mockito.verify(npsService).userRegister(captor.capture());
        assertEquals("alice", captor.getValue().getUserName());
        assertEquals("p@ss", captor.getValue().getUserPassword());
        assertEquals("CODE-1", captor.getValue().getRegistrationCode());
    }

    @Test
    void loginPassesThroughFailureStatus() {
        Mockito.when(npsService.userLogin(ArgumentMatchers.any(NpsUser.class)))
                .thenReturn(ServerResponse.ok().bodyValue(new NpsResults().setStatus(1).setMsg("用户密码错误")));
        var content = invoke("login_nps_user", Map.of("userName", "alice", "userPassword", "bad"))
                .structuredContent();
        assertEquals(1, ((Number) content.get("status")).intValue());
        assertEquals(false, content.get("success"));
        assertEquals("用户密码错误", content.get("msg"));
    }

    @Test
    void emptyServiceResponseMapsToInternal() {
        Mockito.when(npsService.userLogin(ArgumentMatchers.any(NpsUser.class)))
                .thenReturn(Mono.empty());
        var content = invoke("login_nps_user", Map.of("userName", "alice", "userPassword", "p")).structuredContent();
        assertEquals("INTERNAL", ((Map<?, ?>) content.get("error")).get("code"));
    }

    @Test
    void validatesArguments() {
        assertError(invoke("get_nps_user", Map.of()), "INVALID_ARGUMENT");
        assertError(invoke("register_nps_user", Map.of("userName", "a", "userPassword", "p")), "INVALID_ARGUMENT");
        assertError(invoke("login_nps_user", Map.of("userName", "a", "userPassword", "p", "extra", 1)),
                "INVALID_ARGUMENT");
    }

    @Test
    void serviceFailureMapsToInternalWithoutLeakingDetails() {
        Mockito.when(npsService.userLogin(ArgumentMatchers.any(NpsUser.class)))
                .thenReturn(Mono.error(new IllegalStateException("secret-detail")));
        var result = invoke("login_nps_user", Map.of("userName", "alice", "userPassword", "p"));
        assertError(result, "INTERNAL");
        assertFalse(result.structuredContent().get("error").toString().contains("secret-detail"));
    }
}
