package site.lywq.nps;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import run.halo.app.extension.Scheme;
import run.halo.app.extension.SchemeManager;
import run.halo.app.plugin.BasePlugin;
import run.halo.app.plugin.PluginContext;


/**
 * Nps用户注册插件
 *
 * @author lywq
 */
@Component
public class NpsPlugin extends BasePlugin {

    @Autowired
    private SchemeManager schemeManager;

    public NpsPlugin(PluginContext pluginContext) {
        super(pluginContext);
    }

    @Override
    public void start() {
        schemeManager.register(NpsUser.class);
    }

    @Override
    public void stop() {
        schemeManager.unregister(Scheme.buildFromType(NpsUser.class));
    }
}
