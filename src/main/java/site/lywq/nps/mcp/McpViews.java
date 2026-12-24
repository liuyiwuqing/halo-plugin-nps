package site.lywq.nps.mcp;

import site.lywq.nps.NpsConfig;
import site.lywq.nps.NpsResults;
import site.lywq.nps.NpsUser;

import java.util.LinkedHashMap;
import java.util.Map;

/** MCP 输出的视图构造；NpsUser 的密码字段永不输出。 */
final class McpViews {
    private McpViews() {}

    static Map<String, Object> user(NpsUser user, String fallbackName) {
        String userName = user == null || user.getUserName() == null || user.getUserName().isBlank()
                ? fallbackName : user.getUserName();
        String password = user == null ? null : user.getUserPassword();
        boolean hasPassword = password != null && !password.isEmpty();
        return values("userName", userName == null ? "" : userName,
                "hasPassword", hasPassword,
                "registered", hasPassword,
                "registrationCode", user == null || user.getRegistrationCode() == null
                        ? "" : user.getRegistrationCode(),
                "registrationCodeUrl", user == null || user.getRegistrationCodeUrl() == null
                        ? "" : user.getRegistrationCodeUrl());
    }

    static Map<String, Object> config(NpsConfig config) {
        return values("enable", config != null && config.isEnable(),
                "npsUserRegisterUrl", text(config == null ? null : config.getNpsUserRegisterUrl()),
                "npsUserLoginUrl", text(config == null ? null : config.getNpsUserLoginUrl()),
                "registrationCodeUrl", text(config == null ? null : config.getRegistrationCodeUrl()));
    }

    /** NpsResults 的 data 按 JSON 对象/数组输出；非结构化值（如字符串）原样保留。 */
    static Map<String, Object> results(NpsResults results) {
        return values("status", results.getStatus(),
                "success", results.getStatus() == 0,
                "msg", results.getMsg() == null ? "" : results.getMsg(),
                "data", results.getData());
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    static Map<String, Object> values(Object... pairs) {
        var map = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) {
            if (pairs[i + 1] != null) map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }
}
