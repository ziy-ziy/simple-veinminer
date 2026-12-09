package zy.sv.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Mod Menu 集成。
 *
 * <p>安装 Mod Menu 后，模组列表中的本模组条目会出现“配置”按钮，
 * 点击即可打开 {@link VeinMinerConfigScreen}。</p>
 *
 * <p>本类只会在 Mod Menu 存在时由它通过 entrypoint 加载，
 * 因此没有安装 Mod Menu 时完全不受影响。</p>
 */
public class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> new VeinMinerConfigScreen(parent);
	}
}
