package zy.sv.client;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import zy.sv.VeinMinerConfig;

/**
 * 绘制在准星正下方的 HUD 文字。
 *
 * <p>按住连锁采集键并瞄准方块时，显示当前挖掘模式和“可挖掘 x 个方块”。</p>
 */
public final class VeinMineHud implements HudElement {
	private static final int TEXT_COLOR = 0xFFFFD54F; // 琥珀色

	/** 实时预览数量；0 表示当前没有可显示的预览。 */
	private static int previewCount;

	/** 更新瞄准矿脉时显示的预览数量。 */
	public static void setPreview(int count) {
		previewCount = Math.max(count, 0);
	}

	/** 隐藏预览（松开按键、没有瞄准方块等）。 */
	public static void clearPreview() {
		previewCount = 0;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor extractor, DeltaTracker deltaTracker) {
		if (previewCount <= 0) {
			return;
		}

		Minecraft client = Minecraft.getInstance();
		int centerX = extractor.guiWidth() / 2;
		int y = extractor.guiHeight() / 2 + 18; // 正好在准星下方

		extractor.centeredText(client.font,
				Component.translatable("message.simple-veinminer.preview", modeName(), previewCount),
				centerX, y, TEXT_COLOR);
	}

	/**
	 * 当前挖掘模式的显示名称；区域模式的边长和 1xN 中的 N
	 * 都跟随配置界面里的设置变化。
	 */
	private static Component modeName() {
		return switch (SimpleVeinminerClient.getMineMode()) {
			case DEFAULT -> Component.translatable("message.simple-veinminer.mode.default");
			case AREA -> Component.literal(VeinMinerConfig.getAreaSize() + "x" + VeinMinerConfig.getAreaSize());
			case TUNNEL -> Component.translatable("message.simple-veinminer.mode.tunnel",
					VeinMinerConfig.getMaxBlocks());
		};
	}
}
