package site.lywq.nps.mcp;

import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import run.halo.app.extension.ReactiveExtensionClient;
import site.lywq.nps.NpsService;
import site.lywq.nps.ReactiveSettingFetcher;

/** MCP API 由 mcp-server 插件类加载器提供，Provider 不参与组件扫描。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "run.halo.mcpserver.api.McpToolProvider")
public class NpsMcpConfiguration {
    @Bean
    McpToolSupport npsMcpToolSupport() {
        return new McpToolSupport();
    }

    @Bean
    NpsMcpToolProvider npsMcpToolProvider(McpToolSupport support,
                                          ReactiveExtensionClient client,
                                          ReactiveSettingFetcher settingFetcher,
                                          NpsService npsService) {
        return new NpsMcpToolProvider(support, client, settingFetcher, npsService);
    }
}
